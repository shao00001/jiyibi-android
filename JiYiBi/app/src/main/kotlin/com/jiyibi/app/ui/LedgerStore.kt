package com.jiyibi.app.ui

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ============================================================================
// 纯 JVM 可测部分：加解密、sha256 校验、快照选择、迁移决策 / 读回校验
// （不依赖 android.*，方便 JDK17 + JUnitCore 直接跑）
// ============================================================================

/** 快照加解密接口：设备上用 Android Keystore 的 AES-256-GCM，单测用普通 SecretKeySpec 注入。 */
interface SnapshotCipher {
  fun encrypt(plain: ByteArray): ByteArray

  /** 解密失败直接抛异常，由调用方按「快照损坏」跳过。 */
  fun decrypt(blob: ByteArray): ByteArray

  /** Keystore 密钥失效时丢弃旧密钥，下次加密会自动重新生成。 */
  fun resetKey() {}
}

/** AES-256-GCM 工具：payload 格式固定为 12 字节随机 IV || 密文（含 16 字节 GCM tag）。 */
object LedgerCrypto {
  const val IV_LEN = 12
  const val TAG_BITS = 128
  private const val TRANSFORMATION = "AES/GCM/NoPadding"
  private val HEX = "0123456789abcdef".toCharArray()

  fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val out = CharArray(digest.size * 2)
    for (i in digest.indices) {
      val v = digest[i].toInt() and 0xFF
      out[i * 2] = HEX[v ushr 4]
      out[i * 2 + 1] = HEX[v and 0x0F]
    }
    return String(out)
  }

  fun encrypt(key: SecretKey, plain: ByteArray, iv: ByteArray? = null): ByteArray {
    val ivBytes = iv ?: ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
    require(ivBytes.size == IV_LEN) { "IV must be 12 bytes" }
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, ivBytes))
    val ct = cipher.doFinal(plain)
    val out = ByteArray(IV_LEN + ct.size)
    System.arraycopy(ivBytes, 0, out, 0, IV_LEN)
    System.arraycopy(ct, 0, out, IV_LEN, ct.size)
    return out
  }

  fun decrypt(key: SecretKey, blob: ByteArray): ByteArray {
    require(blob.size > IV_LEN) { "payload too short" }
    val iv = blob.copyOfRange(0, IV_LEN)
    val ct = blob.copyOfRange(IV_LEN, blob.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
    return cipher.doFinal(ct)
  }

  /**
   * 校验并解密一份快照：先解密（失败即损坏），再对明文算 sha256 与记录值比对（忽略大小写），
   * 全通过才按 UTF-8 返回 JSON 文本；任何一步失败返回 null，由调用方跳过该快照尝试上一份。
   */
  fun verifyAndDecrypt(
    payload: ByteArray,
    expectedSha256: String,
    decrypt: (ByteArray) -> ByteArray,
  ): String? {
    if (payload.isEmpty()) return null
    val plain = try {
      decrypt(payload)
    } catch (_: Throwable) {
      return null
    }
    if (plain.isEmpty()) return null
    val actual = sha256Hex(plain)
    if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) return null
    return try {
      String(plain, Charsets.UTF_8)
    } catch (_: Throwable) {
      null
    }
  }
}

/** 用注入的 SecretKey 做 AES-256-GCM 的快照加解密（单测可直接构造 SecretKeySpec 走这条路径）。 */
class AesGcmSnapshotCipher(
  private val keyProvider: () -> SecretKey,
  private val ivFactory: () -> ByteArray = {
    ByteArray(LedgerCrypto.IV_LEN).also { SecureRandom().nextBytes(it) }
  },
) : SnapshotCipher {
  override fun encrypt(plain: ByteArray): ByteArray =
    LedgerCrypto.encrypt(keyProvider(), plain, ivFactory())

  override fun decrypt(blob: ByteArray): ByteArray = LedgerCrypto.decrypt(keyProvider(), blob)
}

/** 已通过 sha256 校验并解密的快照。 */
data class LedgerSnapshot(val id: Long, val version: Int, val json: String)

/** 一次 load 的结果：snapshots 已校验并解密（按 id 倒序）；totalRows / skipped 用于日志与损坏判断。 */
data class LedgerLoadResult(
  val snapshots: List<LedgerSnapshot>,
  val totalRows: Int,
  val skipped: Int,
)

/** 按 id 倒序挑第一份能被 parse 成功的快照（模拟损坏 / 不兼容版本被跳过、尝试上一份）。 */
fun <T : Any> pickFirstUsable(snapshots: List<LedgerSnapshot>, parse: (String) -> T?): T? {
  for (s in snapshots) {
    val r = runCatching { parse(s.json) }.getOrNull()
    if (r != null) return r
  }
  return null
}

/** 账本快照的关键计数：迁移写回后用来核对 DB 读回的内容和内存一致。 */
data class LedgerCounts(val txs: Int, val wallets: Int, val rules: Int, val customers: Int)

/** 读回校验：解析读回的 JSON 得到计数，与期望计数完全一致才算通过；解析失败 / 抛错返回 false。 */
fun verifyReadBack(expected: LedgerCounts, readBackJson: String, parseCounts: (String) -> LedgerCounts?): Boolean {
  val got = runCatching { parseCounts(readBackJson) }.getOrNull() ?: return false
  return got == expected
}

/** 旧 SharedPreferences 里两份明文 JSON 的取舍结果。 */
data class LegacyPick(val raw: String, val fromBackup: Boolean)

/**
 * 从 data_v2 / data_v2_bak 里挑一份可解析的明文快照：
 * 主键优先；主键缺失或解析失败（canParse 为 false）才用备份并标记 fromBackup；都不可用返回 null。
 */
fun pickLegacySnapshot(mainRaw: String?, backupRaw: String?, canParse: (String) -> Boolean): LegacyPick? {
  if (!mainRaw.isNullOrEmpty() && runCatching { canParse(mainRaw) }.getOrDefault(false)) {
    return LegacyPick(mainRaw, fromBackup = false)
  }
  if (!backupRaw.isNullOrEmpty() && runCatching { canParse(backupRaw) }.getOrDefault(false)) {
    return LegacyPick(backupRaw, fromBackup = true)
  }
  return null
}

/** 启动路径：用于日志与分支判断。 */
enum class StartupSource(val label: String) {
  /** DB 有解密 + 校验 + 解析都通过的快照。 */
  SQLITE("sqlite"),

  /** DB 为空，旧 SharedPreferences 有明文：一次性迁移。 */
  MIGRATE("legacy->sqlite"),

  /** DB 不可用（坏快照 / Keystore 失效 / 读取异常），回退读旧明文并重新加密写回。 */
  FALLBACK("fallback-legacy"),

  /** DB 与旧 prefs 都没有可用数据：沿用 seed()。 */
  SEED("seed"),
}

/** 启动决策（纯函数，便于单测）：DB 有效快照 > 0 走 sqlite；旧 prefs 有数据时区分迁移 / 回退；都没有走 seed。 */
fun decideStartupPath(
  validDbSnapshots: Int,
  totalDbRows: Int,
  dbError: Boolean,
  legacy: LegacyPick?,
): StartupSource = when {
  validDbSnapshots > 0 && !dbError -> StartupSource.SQLITE
  legacy != null -> if (dbError || validDbSnapshots > 0 || totalDbRows > 0) StartupSource.FALLBACK else StartupSource.MIGRATE
  else -> StartupSource.SEED
}

// ============================================================================
// Android 实现：Android Keystore 密钥 + SQLite 快照表
// ============================================================================

object LedgerStoreConst {
  const val DB_NAME = "jiyibi_ledger.db"
  const val DB_VERSION = 1
  const val TABLE = "snapshots"
  const val KEEP_SNAPSHOTS = 3
  const val KEY_ALIAS = "jiyibi_ledger_aes256_gcm_v1"
  const val TAG = "LedgerStore"
}

/**
 * 设备上的密钥：Android Keystore 生成不可导出的 AES-256-GCM 密钥（固定 alias，randomized encryption required）。
 * 密钥失效（如 KeyPermanentlyInvalidatedException）时由 [resetKey] 删除后重新生成。
 */
class KeystoreSnapshotCipher(
  private val alias: String = LedgerStoreConst.KEY_ALIAS,
) : SnapshotCipher {
  @Volatile
  private var cached: SecretKey? = null

  private fun key(): SecretKey {
    cached?.let { return it }
    synchronized(this) {
      cached?.let { return it }
      val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val existing = runCatching { (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey }.getOrNull()
      val key = existing ?: generate(ks)
      cached = key
      return key
    }
  }

  private fun generate(ks: KeyStore): SecretKey {
    runCatching { if (ks.containsAlias(alias)) ks.deleteEntry(alias) }
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      alias,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    gen.init(spec)
    return gen.generateKey()
  }

  override fun encrypt(plain: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    try {
      cipher.init(Cipher.ENCRYPT_MODE, key())
    } catch (_: Exception) {
      // 密钥可能已失效：删掉重建后再试一次
      resetKey()
      cipher.init(Cipher.ENCRYPT_MODE, key())
    }
    val ct = cipher.doFinal(plain)
    val iv = cipher.iv
    val out = ByteArray(iv.size + ct.size)
    System.arraycopy(iv, 0, out, 0, iv.size)
    System.arraycopy(ct, 0, out, iv.size, ct.size)
    return out
  }

  override fun decrypt(blob: ByteArray): ByteArray {
    require(blob.size > LedgerCrypto.IV_LEN) { "payload too short" }
    val iv = blob.copyOfRange(0, LedgerCrypto.IV_LEN)
    val ct = blob.copyOfRange(LedgerCrypto.IV_LEN, blob.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(LedgerCrypto.TAG_BITS, iv))
    return cipher.doFinal(ct)
  }

  override fun resetKey() {
    synchronized(this) {
      cached = null
      runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
      }
    }
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
  }
}

/** 持久化抽象：Ledger 只依赖这个接口，方便替换实现与做纯 JVM 逻辑测试。 */
interface LedgerStore {
  /** 按 id 倒序返回可解密且 sha256 校验通过的快照（损坏的自动跳过）。 */
  fun load(): LedgerLoadResult

  /** 单个事务内同步写入新快照，并只保留最近 [LedgerStoreConst.KEEP_SNAPSHOTS] 份。 */
  fun save(json: String, version: Int, txCount: Int)

  /** Keystore 密钥失效时重置。 */
  fun resetKey() {}
}

/**
 * SQLite 快照存储：
 * 表 snapshots(id, version, sha256, payload BLOB, created_at, tx_count)；
 * payload = AES-256-GCM(12 字节 IV || 密文)，sha256 是明文 JSON 的摘要。
 */
class SqliteLedgerStore(
  context: Context,
  private val cipher: SnapshotCipher = KeystoreSnapshotCipher(),
) : LedgerStore {

  private val helper = object : SQLiteOpenHelper(
    context.applicationContext,
    LedgerStoreConst.DB_NAME,
    null,
    LedgerStoreConst.DB_VERSION,
  ) {
    override fun onConfigure(db: SQLiteDatabase) {
      super.onConfigure(db)
      // 每次事务提交同步落盘，保证进程被杀不丢最近一次 persist。
      runCatching { db.execSQL("PRAGMA synchronous=FULL") }
    }

    override fun onCreate(db: SQLiteDatabase) {
      db.execSQL(
        "CREATE TABLE IF NOT EXISTS ${LedgerStoreConst.TABLE}(" +
          "id INTEGER PRIMARY KEY AUTOINCREMENT," +
          "version INTEGER NOT NULL," +
          "sha256 TEXT NOT NULL," +
          "payload BLOB NOT NULL," +
          "created_at INTEGER NOT NULL," +
          "tx_count INTEGER NOT NULL)",
      )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
      // v1 暂无升级；后续结构变更在此按 oldVersion 递增迁移。
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
      // 忽略降级，不删数据。
    }
  }

  override fun load(): LedgerLoadResult {
    val db = helper.readableDatabase
    val out = mutableListOf<LedgerSnapshot>()
    var total = 0
    var skipped = 0
    db.query(
      LedgerStoreConst.TABLE,
      arrayOf("id", "version", "sha256", "payload"),
      null,
      null,
      null,
      null,
      "id DESC",
    ).use { c ->
      val idIdx = c.getColumnIndexOrThrow("id")
      val verIdx = c.getColumnIndexOrThrow("version")
      val shaIdx = c.getColumnIndexOrThrow("sha256")
      val payIdx = c.getColumnIndexOrThrow("payload")
      while (c.moveToNext()) {
        total += 1
        val id = c.getLong(idIdx)
        val version = c.getInt(verIdx)
        val sha = c.getString(shaIdx) ?: ""
        val payload = c.getBlob(payIdx)
        val json = if (payload == null) null else LedgerCrypto.verifyAndDecrypt(payload, sha) { cipher.decrypt(it) }
        if (json == null) {
          skipped += 1
          continue
        }
        out += LedgerSnapshot(id, version, json)
      }
    }
    return LedgerLoadResult(out, total, skipped)
  }

  override fun save(json: String, version: Int, txCount: Int) {
    val plain = json.toByteArray(Charsets.UTF_8)
    val sha = LedgerCrypto.sha256Hex(plain)
    val payload = cipher.encrypt(plain)
    val db = helper.writableDatabase
    db.beginTransaction()
    try {
      val cv = ContentValues().apply {
        put("version", version)
        put("sha256", sha)
        put("payload", payload)
        put("created_at", System.currentTimeMillis())
        put("tx_count", txCount)
      }
      db.insertOrThrow(LedgerStoreConst.TABLE, null, cv)
      db.execSQL(
        "DELETE FROM ${LedgerStoreConst.TABLE} WHERE id NOT IN " +
          "(SELECT id FROM ${LedgerStoreConst.TABLE} ORDER BY id DESC LIMIT ${LedgerStoreConst.KEEP_SNAPSHOTS})",
      )
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
  }

  override fun resetKey() = cipher.resetKey()
}
