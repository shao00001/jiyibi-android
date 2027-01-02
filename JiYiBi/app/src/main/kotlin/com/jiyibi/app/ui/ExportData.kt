package com.jiyibi.app.ui

import java.math.BigDecimal
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 导出 CSV 与备份 JSON 的加密 / 解密工具。
 * 纯 JVM 实现（不碰 Android API），方便单元测试直接跑。
 */
object ExportData {

  private const val ENC_PREFIX = "JYBBAK1:"
  private const val ITERATIONS = 100_000
  private const val SALT_LEN = 16
  private const val IV_LEN = 12

  private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

  /**
   * 账本 CSV（UTF-8 带 BOM，Excel 可直接打开）。
   * 列：时间, 方向, 金额(元), 手续费(元), 分类, 渠道, 收款方式, 钱包, 付款方/客户, 项目, 备注, 来源
   * 退款行方向为「退款」，金额为负。
   */
  fun ledgerCsv(txs: List<Tx>, wallets: List<Wallet>): String {
    val walletNames = wallets.associate { it.id to it.name }
    val zone = ZoneId.systemDefault()
    val sb = StringBuilder()
    sb.append('\uFEFF')
    sb.append("时间,方向,金额(元),手续费(元),分类,渠道,收款方式,钱包,付款方/客户,项目,备注,来源\n")
    for (t in txs.sortedBy { it.epochMillis }) {
      val time = Instant.ofEpochMilli(t.epochMillis).atZone(zone).format(TIME_FMT)
      val dir = when {
        t.isRefund -> "退款"
        t.kind == TxKind.INCOME -> "收入"
        t.kind == TxKind.TRANSFER -> "转账"
        else -> "支出"
      }
      val payee = t.payer.ifBlank { t.peer }
      val wallet = walletNames[t.walletId] ?: t.account
      val cells = listOf(
        time,
        dir,
        yuan(t.amountCents),
        if (t.feeCents > 0) yuan(t.feeCents) else "0.00",
        t.category,
        t.channel,
        t.channelDetail,
        wallet,
        payee,
        t.project,
        t.remark,
        t.source,
      )
      sb.append(cells.joinToString(",") { csvCell(it) }).append('\n')
    }
    return sb.toString()
  }

  private fun yuan(cents: Int): String =
    BigDecimal(cents).movePointLeft(2).setScale(2).toPlainString()

  private fun csvCell(raw: String): String {
    val s = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
    return if (s.contains(',') || s.contains('"')) {
      "\"" + s.replace("\"", "\"\"") + "\""
    } else {
      s
    }
  }

  /** 用口令加密备份 JSON（AES-256-GCM + PBKDF2WithHmacSHA256）；口令为空则返回明文 JSON。 */
  fun encryptBackup(json: String, password: String): String {
    if (password.isEmpty()) return json
    val rnd = SecureRandom()
    val salt = ByteArray(SALT_LEN).also { rnd.nextBytes(it) }
    val iv = ByteArray(IV_LEN).also { rnd.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveKey(password, salt), "AES"), GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
    val raw = ByteArray(SALT_LEN + IV_LEN + ct.size)
    System.arraycopy(salt, 0, raw, 0, SALT_LEN)
    System.arraycopy(iv, 0, raw, SALT_LEN, IV_LEN)
    System.arraycopy(ct, 0, raw, SALT_LEN + IV_LEN, ct.size)
    return ENC_PREFIX + Base64.getEncoder().encodeToString(raw)
  }

  /** 文本是否是口令加密过的备份。 */
  fun isEncrypted(text: String): Boolean = text.trimStart().startsWith(ENC_PREFIX)

  /**
   * 解密备份：加密文本需要正确口令；明文 JSON 原样返回；其它情况（口令错 / 损坏）返回 null。
   */
  fun decryptBackup(text: String, password: String): String? {
    val s = text.trim()
    if (!s.startsWith(ENC_PREFIX)) {
      return if (s.startsWith("{")) s else null
    }
    if (password.isEmpty()) return null
    return try {
      val raw = Base64.getDecoder().decode(s.removePrefix(ENC_PREFIX).trim())
      if (raw.size <= SALT_LEN + IV_LEN) return null
      val salt = raw.copyOfRange(0, SALT_LEN)
      val iv = raw.copyOfRange(SALT_LEN, SALT_LEN + IV_LEN)
      val ct = raw.copyOfRange(SALT_LEN + IV_LEN, raw.size)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveKey(password, salt), "AES"), GCMParameterSpec(128, iv))
      String(cipher.doFinal(ct), Charsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  private fun deriveKey(password: String, salt: ByteArray): ByteArray {
    val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
    return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
  }
}
