package com.jiyibi.app.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 账单来源：微信支付账单 / 支付宝交易流水。 */
enum class BillSource(val label: String) {
  WECHAT("微信"),
  ALIPAY("支付宝"),
}

/** 账单里的「收/支」列：支出 / 收入 / 不计收支（「/」、空、「不计收支」）。 */
enum class BillDirection(val label: String) {
  EXPENSE("支出"),
  INCOME("收入"),
  NEUTRAL("不计收支"),
}

/**
 * 官方账单 CSV 里的一行交易。
 * 这里只做解析和字段清洗，分类、钱包归属、去重都交给 `ui.BillMapper`。
 */
data class BillRecord(
  val source: BillSource,
  val epochMillis: Long,
  val direction: BillDirection,
  val amountCents: Int,
  val counterparty: String = "",
  val product: String = "",
  val tradeType: String = "",
  val status: String = "",
  val orderNo: String = "",
  val payMethod: String = "",
  val refundCents: Int = 0,
  val note: String = "",
)

/** 一份账单文件的解析结果：有效交易行 + 看起来像数据行但没读出来的行数。 */
data class BillFile(
  val source: BillSource,
  val records: List<BillRecord>,
  val invalidRows: Int = 0,
) {
  val totalRows: Int get() = records.size + invalidRows
}

/**
 * 微信支付账单 / 支付宝交易流水的 CSV 解析器。
 *
 * 支持：
 * - 微信支付账单（表头含「交易类型 / 当前状态」，金额带 ¥，UTF-8 带 BOM）；
 * - 微信支付账单 XLSX（新导出格式，日期是 Excel 序列值、金额是数值，交给 [BillXlsx] 先读成行）；
 * - 支付宝新版账单（表头含「交易分类 / 交易订单号」）；
 * - 支付宝旧版账单（表头含「交易号 / 类型 / 商品名称」，GBK 编码）；
 * - 引号包裹的字段（商品名里带逗号、引号）。
 *
 * 纯 Kotlin 实现，不依赖 Android，方便 JVM 单测直接跑。
 */
object BillCsv {
  private val TIME_FORMATS = listOf(
    DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-M-d H:mm"),
    DateTimeFormatter.ofPattern("yyyy-M-d H:m:s"),
    DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy/M/d H:mm"),
    DateTimeFormatter.ofPattern("yyyy.M.d H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy年M月d日 H:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy年M月d日H:mm"),
  )

  private val AMOUNT_RE = Regex("\\d+(?:\\.\\d+)?")
  private val EXCEL_SERIAL_RE = Regex("\\d+(?:\\.\\d+)?")

  /** 解析一份账单字节流；不是微信/支付宝账单时返回 null。 */
  fun parse(bytes: ByteArray): BillFile? {
    // 微信新导出格式是 .xlsx（zip 容器），先读成二维表，再走同一套表头识别。
    if (BillXlsx.isZip(bytes)) {
      val rows = BillXlsx.rows(bytes) ?: return null
      return parseTable(rows, "")
    }
    val auto = decode(bytes)
    parseText(auto)?.let { return it }
    // 少数导出是 GBK 但碰巧能被 UTF-8 解出（或反过来），换一种编码再试。
    if (hasUtf8Bom(bytes)) return null
    val gbk = runCatching { String(bytes, Charset.forName("GBK")) }.getOrNull() ?: return null
    if (gbk == auto) return null
    return parseText(gbk)
  }

  /** 按字节判断编码：BOM → UTF-8/UTF-16；否则先严格 UTF-8，失败退回 GBK。 */
  internal fun decode(bytes: ByteArray): String {
    if (hasUtf8Bom(bytes)) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    return try {
      Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
    } catch (_: CharacterCodingException) {
      String(bytes, Charset.forName("GBK"))
    }
  }

  private fun hasUtf8Bom(b: ByteArray): Boolean =
    b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()

  /** 解析已经解码好的文本（CSV）。 */
  fun parseText(raw: String): BillFile? {
    val text = raw.replace("\uFEFF", "").replace("\u00A0", " ")
    return parseTable(parseRows(text), text)
  }

  /**
   * 从二维表里识别账单并解析交易行：CSV 和 XLSX 走的是同一套表头识别与字段映射。
   * [hint] 只在表头字段无法判断来源时用于全文兜底（如正文里出现「微信支付账单」）。
   */
  internal fun parseTable(rows: List<List<String>>, hint: String): BillFile? {
    if (rows.isEmpty()) return null

    // 找到真正的表头行：官方账单前面有十几行说明文字。
    var headerIdx = -1
    var header: List<String> = emptyList()
    for ((i, r) in rows.withIndex()) {
      val cells = r.map { it.trim() }
      if (cells.size < 5) continue
      val hasDir = cells.any { it == "收/支" }
      val hasAmt = cells.any { it.contains("金额") }
      val hasTime = cells.any { it == "交易时间" || it == "交易创建时间" || it == "付款时间" }
      if (hasDir && hasAmt && hasTime) {
        headerIdx = i
        header = cells
        break
      }
    }
    if (headerIdx < 0) return null

    val source = when {
      header.any { it == "交易类型" } || header.any { it == "当前状态" } -> BillSource.WECHAT
      header.any { it == "交易分类" } || header.any { it == "交易号" } ||
        header.any { it == "交易订单号" } || header.any { it == "类型" } -> BillSource.ALIPAY
      hint.contains("微信支付账单") -> BillSource.WECHAT
      hint.contains("支付宝") -> BillSource.ALIPAY
      else -> return null
    }

    fun idx(vararg names: String): Int {
      for (n in names) {
        val i = header.indexOfFirst { it == n }
        if (i >= 0) return i
      }
      for (n in names) {
        val i = header.indexOfFirst { it.contains(n) }
        if (i >= 0) return i
      }
      return -1
    }

    val iTime = idx("交易时间", "交易创建时间", "付款时间")
    val iDir = idx("收/支")
    val iAmt = idx("金额(元)", "金额（元）", "金额")
    if (iTime < 0 || iDir < 0 || iAmt < 0) return null
    val iCp = idx("交易对方")
    val iProduct = idx("商品说明", "商品名称", "商品")
    val iType = idx("交易类型", "交易分类", "类型")
    val iStatus = idx("当前状态", "交易状态")
    val iOrder = idx("交易单号", "交易订单号", "交易号")
    val iPay = idx("支付方式", "收/付款方式")
    val iNote = idx("备注")
    val iRefund = idx("成功退款（元）", "成功退款")

    val records = ArrayList<BillRecord>()
    var invalid = 0
    for (i in headerIdx + 1 until rows.size) {
      val r = rows[i]
      if (r.all { it.isBlank() }) continue
      fun cell(index: Int): String = if (index in r.indices) r[index].trim() else ""

      val rawTime = cell(iTime)
      // 表尾的「共 N 笔」「------」之类的说明行不以日期开头，直接跳过，不计入错误。
      if (rawTime.isEmpty() || !rawTime.first().isDigit()) continue

      val epoch = parseTime(rawTime)
      val amount = parseAmount(cell(iAmt))
      if (epoch <= 0L || amount <= 0) {
        invalid += 1
        continue
      }
      records += BillRecord(
        source = source,
        epochMillis = epoch,
        direction = directionOf(cell(iDir)),
        amountCents = amount,
        counterparty = cleanName(cell(iCp)),
        product = cell(iProduct).trim('"'),
        tradeType = cell(iType),
        status = cell(iStatus),
        orderNo = cleanOrder(cell(iOrder)),
        payMethod = cell(iPay),
        refundCents = if (iRefund >= 0) parseAmount(cell(iRefund)) else 0,
        note = cell(iNote),
      )
    }
    return BillFile(source, records, invalid)
  }

  /** 极简 CSV 行解析：支持引号字段、引号内逗号/换行、"" 转义、CRLF/LF/CR。 */
  internal fun parseRows(text: String): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val field = StringBuilder()
    var inQuotes = false
    var i = 0
    val n = text.length
    while (i < n) {
      val c = text[i]
      if (inQuotes) {
        if (c == '"') {
          if (i + 1 < n && text[i + 1] == '"') {
            field.append('"')
            i++
          } else {
            inQuotes = false
          }
        } else {
          field.append(c)
        }
      } else {
        when (c) {
          '"' -> if (field.isEmpty()) inQuotes = true else field.append(c)
          ',' -> {
            row.add(field.toString())
            field.setLength(0)
          }
          '\r', '\n' -> {
            if (c == '\r' && i + 1 < n && text[i + 1] == '\n') i++
            row.add(field.toString())
            field.setLength(0)
            rows.add(row)
            row = ArrayList()
          }
          else -> field.append(c)
        }
      }
      i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) {
      row.add(field.toString())
      rows.add(row)
    }
    return rows
  }

  /** 解析账单时间文本为本地时区的时间戳；失败返回 0。 */
  internal fun parseTime(raw: String): Long {
    val s = raw.trim()
    if (s.isEmpty()) return 0L
    // XLSX 里的日期列是 Excel 序列值（1899-12-30 起的天数，带小数表示时分秒），
    // 例如 46389.644108796296 → 2027-01-02 15:27:31。按本地时区还原成墙上时间，
    // 与 CSV 里的「2027-01-02 15:27:31」保持同一时间戳。
    if (EXCEL_SERIAL_RE.matches(s)) {
      val d = s.toDoubleOrNull() ?: return 0L
      if (d >= 20000.0 && d <= 80000.0) {
        val secs = Math.round(d * 86400.0)
        return LocalDateTime.of(1899, 12, 30, 0, 0)
          .plusSeconds(secs)
          .atZone(ZoneId.systemDefault())
          .toInstant()
          .toEpochMilli()
      }
      return 0L
    }
    val t = s.replace("T", " ")
    for (f in TIME_FORMATS) {
      val d = runCatching { LocalDateTime.parse(t, f) }.getOrNull()
      if (d != null) return d.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    return 0L
  }

  /** 解析金额文本为分：去掉 ¥ / ￥ / 千分位逗号 / 「元」，四舍五入到分。 */
  internal fun parseAmount(raw: String): Int {
    val s = raw.trim().replace(",", "").replace("，", "")
    if (s.isEmpty()) return 0
    val m = AMOUNT_RE.find(s) ?: return 0
    return try {
      BigDecimal(m.value).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toInt()
    } catch (_: Exception) {
      0
    }
  }

  private fun directionOf(raw: String): BillDirection = when (raw.trim()) {
    "收入" -> BillDirection.INCOME
    "支出" -> BillDirection.EXPENSE
    else -> BillDirection.NEUTRAL
  }

  private fun cleanName(raw: String): String {
    val s = raw.trim()
    return if (s == "/" || s == "-" || s == "—" || s == "无") "" else s
  }

  /**
   * 微信/支付宝为了防止订单号被 Excel 当科学计数法，会在前面加制表符、单引号或反引号。
   * 这里把这些前缀清掉，保证同一笔订单每次导出都得到同一个 id。
   */
  private fun cleanOrder(raw: String): String {
    var s = raw.trim()
    while (s.isNotEmpty() && s[0] in charArrayOf('\t', ' ', '\'', '`', '=', '"')) {
      s = s.substring(1)
    }
    return s.trim()
  }
}
