package com.jiyibi.app.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.spec.SecretKeySpec

/**
 * 数据层加固的纯 JVM 单测：AES-256-GCM 加解密、sha256 校验、损坏快照跳过选择、
 * 旧 prefs 取舍、启动路径决策、迁移读回校验。
 * 用普通 SecretKeySpec 注入密钥，Keystore 只在真机走。
 */
class LedgerStoreTest {

  private val key1 = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
  private val key2 = SecretKeySpec(ByteArray(32) { (it + 101).toByte() }, "AES")
  private val sampleJson = """{"version":3,"txs":[{"merchant":"楼下便利店"}],"wallets":[{"name":"微信零钱"}]}"""

  // ---------- sha256 ----------

  @Test
  fun sha256MatchesKnownVector() {
    assertEquals(
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
      LedgerCrypto.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
    )
    assertEquals(
      "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      LedgerCrypto.sha256Hex(ByteArray(0)),
    )
  }

  // ---------- AES-256-GCM 加解密 ----------

  @Test
  fun aesGcmRoundTripAndRandomIv() {
    val plain = sampleJson.toByteArray(Charsets.UTF_8)
    val blob1 = LedgerCrypto.encrypt(key1, plain)
    val blob2 = LedgerCrypto.encrypt(key1, plain)
    // payload = 12 字节 IV || 密文（含 16 字节 tag）
    assertTrue(blob1.size > LedgerCrypto.IV_LEN + plain.size)
    assertFalse(blob1.contentEquals(plain))
    assertFalse("随机 IV：两次加密结果应不同", blob1.contentEquals(blob2))
    assertFalse("密文里不应出现明文商户名", String(blob1, Charsets.ISO_8859_1).contains("便利店"))
    assertArrayEquals(plain, LedgerCrypto.decrypt(key1, blob1))
    assertArrayEquals(plain, LedgerCrypto.decrypt(key1, blob2))
    // 不用 android.util.Base64：输出是原始字节，可直接入库
    assertTrue(blob1.any { it.toInt() !in 32..126 })
  }

  @Test
  fun aesGcmRejectsWrongKeyAndTamperedPayload() {
    val blob = LedgerCrypto.encrypt(key1, sampleJson.toByteArray(Charsets.UTF_8))
    // 换钥解密失败
    assertNull(
      LedgerCrypto.verifyAndDecrypt(blob, LedgerCrypto.sha256Hex(sampleJson.toByteArray())) { LedgerCrypto.decrypt(key2, it) },
    )
    // 篡改密文任意一字节 → GCM 认证失败
    val tampered = blob.copyOf()
    tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
    assertNull(
      LedgerCrypto.verifyAndDecrypt(tampered, LedgerCrypto.sha256Hex(sampleJson.toByteArray())) { LedgerCrypto.decrypt(key1, it) },
    )
    // 篡改 IV
    val badIv = blob.copyOf()
    badIv[0] = (badIv[0].toInt() xor 0x10).toByte()
    assertNull(
      LedgerCrypto.verifyAndDecrypt(badIv, LedgerCrypto.sha256Hex(sampleJson.toByteArray())) { LedgerCrypto.decrypt(key1, it) },
    )
    // 截断 payload（不足 IV 长度）
    assertNull(
      LedgerCrypto.verifyAndDecrypt(ByteArray(5), "deadbeef") { LedgerCrypto.decrypt(key1, it) },
    )
  }

  @Test
  fun injectedAesGcmSnapshotCipherRoundTrip() {
    val cipher = AesGcmSnapshotCipher({ key1 })
    val plain = "{\"hello\":\"世界\"}".toByteArray(Charsets.UTF_8)
    val blob = cipher.encrypt(plain)
    assertArrayEquals(plain, cipher.decrypt(blob))
    // 模拟 Keystore 失效后换钥：旧 payload 解不开，新 payload 用新钥可解
    cipher.resetKey()
    val cipher2 = AesGcmSnapshotCipher({ key2 })
    val blob2 = cipher2.encrypt(plain)
    assertArrayEquals(plain, cipher2.decrypt(blob2))
    assertFalse(blob.contentEquals(blob2))
  }

  // ---------- sha256 校验 / 损坏快照跳过 ----------

  @Test
  fun verifyAndDecryptChecksSha256() {
    val plain = sampleJson.toByteArray(Charsets.UTF_8)
    val blob = LedgerCrypto.encrypt(key1, plain, ByteArray(12) { it.toByte() })
    val goodSha = LedgerCrypto.sha256Hex(plain)
    assertEquals(sampleJson, LedgerCrypto.verifyAndDecrypt(blob, goodSha) { LedgerCrypto.decrypt(key1, it) })
    // sha 大小写不敏感
    assertEquals(sampleJson, LedgerCrypto.verifyAndDecrypt(blob, goodSha.uppercase()) { LedgerCrypto.decrypt(key1, it) })
    // sha 不一致（例如入库后被改了摘要字段）→ 视为损坏
    assertNull(LedgerCrypto.verifyAndDecrypt(blob, "0".repeat(64)) { LedgerCrypto.decrypt(key1, it) })
    // 空 payload
    assertNull(LedgerCrypto.verifyAndDecrypt(ByteArray(0), goodSha) { it })
  }

  @Test
  fun pickFirstUsableSkipsCorruptOrUnparsableSnapshots() {
    val list = listOf(
      LedgerSnapshot(3, 3, "{broken json"),
      LedgerSnapshot(2, 2, "{\"txs\":1}"), // 解析器不认识 → 跳过
      LedgerSnapshot(1, 3, "{\"txs\":[])"), // 打不开
      LedgerSnapshot(0, 3, "{\"txs\":[1,2]}"),
    )
    val picked = pickFirstUsable(list) { raw ->
      val o = runCatching { fakeParse(raw) }.getOrNull() ?: return@pickFirstUsable null
      o
    }
    assertEquals("{\"txs\":[1,2]}", picked)
    // 全都不可用 → null
    assertNull(pickFirstUsable(listOf(LedgerSnapshot(1, 3, "x")), { null }))
    // 解析器抛异常也被当成不可用
    assertNull(pickFirstUsable(listOf(LedgerSnapshot(1, 3, "x")), { throw IllegalStateException("boom") }))
  }

  private fun fakeParse(raw: String): String? =
    if (raw == "{\"txs\":[1,2]}") raw else null

  // ---------- 旧 prefs 取舍 / 启动决策 ----------

  @Test
  fun pickLegacySnapshotPrefersMainThenBackup() {
    val mainOk: (String) -> Boolean = { it == "MAIN" }
    val p1 = pickLegacySnapshot("MAIN", "BAK", mainOk)
    assertEquals("MAIN", p1?.raw)
    assertEquals(false, p1?.fromBackup)

    val p2 = pickLegacySnapshot("CORRUPT", "BAK", { it == "BAK" })
    assertEquals("BAK", p2?.raw)
    assertEquals(true, p2?.fromBackup)

    assertNull(pickLegacySnapshot(null, null, mainOk))
    assertNull(pickLegacySnapshot("", "", mainOk))
    assertNull(pickLegacySnapshot("BAD", "ALSO_BAD", { false }))
    // 主键缺失时用备份
    assertEquals(true, pickLegacySnapshot(null, "BAK", { it == "BAK" })?.fromBackup)
  }

  @Test
  fun decideStartupPathCoversAllBranches() {
    val legacy = LegacyPick("raw", fromBackup = false)
    // DB 有可用快照 → sqlite
    assertEquals(StartupSource.SQLITE, decideStartupPath(2, 2, dbError = false, legacy = legacy))
    // DB 空 + 旧 prefs 有数据 → 一次性迁移
    assertEquals(StartupSource.MIGRATE, decideStartupPath(0, 0, dbError = false, legacy = legacy))
    // DB 全是坏快照（有行但没解出来）+ 旧 prefs 有数据 → 回退旧明文
    assertEquals(StartupSource.FALLBACK, decideStartupPath(0, 2, dbError = false, legacy = legacy))
    // DB 读取异常（如 Keystore 失效）+ 旧 prefs 有数据 → 回退
    assertEquals(StartupSource.FALLBACK, decideStartupPath(0, 0, dbError = true, legacy = legacy))
    // 两边都没有 → seed
    assertEquals(StartupSource.SEED, decideStartupPath(0, 0, dbError = false, legacy = null))
    // 有有效快照但 load 抛了错 → 不信任 DB，走 seed（没有 legacy 时）
    assertEquals(StartupSource.SEED, decideStartupPath(1, 0, dbError = true, legacy = null))
  }

  // ---------- 迁移读回校验 ----------

  @Test
  fun verifyReadBackRequiresExactCounts() {
    val expected = LedgerCounts(txs = 17, wallets = 4, rules = 2, customers = 1)
    val parser: (String) -> LedgerCounts? = { raw ->
      when (raw) {
        "SAME" -> expected
        "TX_DIFF" -> expected.copy(txs = 16)
        "WALLET_DIFF" -> expected.copy(wallets = 3)
        "RULE_DIFF" -> expected.copy(rules = 0)
        "CUSTOMER_DIFF" -> expected.copy(customers = 0)
        "BAD" -> null
        else -> throw IllegalArgumentException("boom")
      }
    }
    assertTrue(verifyReadBack(expected, "SAME", parser))
    assertFalse(verifyReadBack(expected, "TX_DIFF", parser))
    assertFalse(verifyReadBack(expected, "WALLET_DIFF", parser))
    assertFalse(verifyReadBack(expected, "RULE_DIFF", parser))
    assertFalse(verifyReadBack(expected, "CUSTOMER_DIFF", parser))
    assertFalse(verifyReadBack(expected, "BAD", parser))
    assertFalse(verifyReadBack(expected, "THROW", parser))
  }

  // ---------- 端到端纯逻辑：加密入库 → 读回解密 → 校验 ----------

  @Test
  fun snapshotRoundTripThroughCryptoMatchesShaAndContent() {
    val json = sampleJson
    val plain = json.toByteArray(Charsets.UTF_8)
    val sha = LedgerCrypto.sha256Hex(plain)
    val payload = LedgerCrypto.encrypt(key1, plain)
    // 模拟 SQLite 里读回两行：id 大的损坏、id 小的正常 → 应跳过损坏选上一份
    val rows = listOf(
      Pair(2L, Triple("wrongsha", payload.copyOf(), 3)),
      Pair(1L, Triple(sha, payload.copyOf(), 3)),
    )
    val valid = rows.mapNotNull { (id, triple) ->
      val (rowSha, blob, ver) = triple
      LedgerCrypto.verifyAndDecrypt(blob, rowSha) { LedgerCrypto.decrypt(key1, it) }
        ?.let { LedgerSnapshot(id, ver, it) }
    }
    assertEquals(1, valid.size)
    assertEquals(1L, valid.first().id)
    assertEquals(json, valid.first().json)
    assertNotEquals(0, valid.first().json.length)
    // java.util.Base64 可用于日志/调试编码，不依赖 android.util.Base64
    val b64 = Base64.getEncoder().encodeToString(payload)
    assertArrayEquals(payload, Base64.getDecoder().decode(b64))
  }
}
