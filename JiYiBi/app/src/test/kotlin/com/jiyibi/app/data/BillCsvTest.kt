package com.jiyibi.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.ZoneId

class BillCsvTest {

  private val wechatHeader =
    "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注"

  private val alipayNewHeader =
    "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注"

  private val alipayOldHeader =
    "交易号,商家订单号,交易创建时间,付款时间,最近修改时间,交易来源地,类型,交易对方,商品名称,金额（元）,收/支,交易状态,服务费（元）,成功退款（元）,备注,资金状态"

  private fun epoch(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
    LocalDateTime.of(y, mo, d, h, mi, s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

  @Test
  fun wechatBillParsesRowsAndSkipsHeaderAndFooter() {
    val text = """
      微信支付账单明细
      微信昵称：[测试]
      起始时间：[2024-01-01 00:00:00] 终止时间：[2024-01-31 23:59:59]
      ----------------------微信支付账单明细列表--------------------
      $wechatHeader
      2024-01-01 08:15:00,商户消费,美团,"美团外卖, 午餐",支出,¥25.50,零钱,支付成功,4200001,1001,/
      2024-01-01 09:00:00,微信红包,张三,/,支出,¥10.00,零钱,支付成功,4200002,/,/
      2024-01-01 10:00:00,转账,李四,/,收入,¥100.00,零钱,已收钱,4200003,/,/
      2024-01-01 11:00:00,零钱提现,/,/,/,¥200.00,零钱,已到账,4200004,/,/
      ------微信支付账单明细列表------
    """.trimIndent()

    val file = BillCsv.parseText(text)
    assertNotNull(file)
    assertEquals(BillSource.WECHAT, file!!.source)
    assertEquals(4, file.records.size)
    assertEquals(0, file.invalidRows)

    val first = file.records[0]
    assertEquals("美团", first.counterparty)
    assertEquals("美团外卖, 午餐", first.product)
    assertEquals(2550, first.amountCents)
    assertEquals(BillDirection.EXPENSE, first.direction)
    assertEquals("4200001", first.orderNo)
    assertEquals(epoch(2024, 1, 1, 8, 15), first.epochMillis)

    assertEquals(BillDirection.INCOME, file.records[2].direction)
    assertEquals(BillDirection.NEUTRAL, file.records[3].direction)
    assertEquals("零钱提现", file.records[3].tradeType)
  }

  @Test
  fun wechatOrderNoStripsExcelPrefixes() {
    val text = """
      $wechatHeader
      2024-01-02 09:00:00,商户消费,便利店,饮料,支出,¥3.00,零钱,支付成功,"`4200009",1002,/
      2024-01-02 09:05:00,商户消费,便利店,饮料,支出,¥3.00,零钱,支付成功,"	4200010",1003,/
    """.trimIndent()
    val file = BillCsv.parseText(text)!!
    assertEquals("4200009", file.records[0].orderNo)
    assertEquals("4200010", file.records[1].orderNo)
  }

  @Test
  fun alipayNewBillParses() {
    val text = """
      支付宝交易记录明细查询
      账号：[测试]
      $alipayNewHeader
      2024-02-01 12:00:00,餐饮美食,牛肉面馆,abc,牛肉面,支出,32.00,余额宝,交易成功,2024020101,1001,
      2024-02-01 13:00:00,转账红包,张三,bbb,新年红包,收入,8.88,账户余额,交易成功,2024020102,1002,
      2024-02-01 14:00:00,投资理财,余额宝,,余额宝收益,收入,0.35,余额宝,交易成功,2024020103,,
    """.trimIndent()
    val file = BillCsv.parseText(text)
    assertNotNull(file)
    assertEquals(BillSource.ALIPAY, file!!.source)
    assertEquals(3, file.records.size)
    assertEquals(3200, file.records[0].amountCents)
    assertEquals("牛肉面馆", file.records[0].counterparty)
    assertEquals("余额宝", file.records[0].payMethod)
    assertEquals("2024020102", file.records[1].orderNo)
    assertEquals(BillDirection.INCOME, file.records[1].direction)
    assertEquals("余额宝收益", file.records[2].product)
  }

  @Test
  fun alipayLegacyGbkBillParses() {
    val text = """
      $alipayOldHeader
      2024020101,1001,2024-02-01 12:00:00,2024-02-01 12:00:05,2024-02-01 12:00:05,支付宝网站,即时到账交易,牛肉面馆,牛肉面,32.00,支出,交易成功,0.00,0.00,,已支出
      2024020102,1002,2024-02-01 13:00:00,2024-02-01 13:00:05,2024-02-01 13:00:05,支付宝网站,即时到账交易,某商店,退货,50.00,支出,交易成功,0.00,20.00,,已支出
    """.trimIndent()
    val bytes = text.toByteArray(Charset.forName("GBK"))

    val file = BillCsv.parse(bytes)
    assertNotNull(file)
    assertEquals(BillSource.ALIPAY, file!!.source)
    assertEquals(2, file.records.size)
    val first = file.records[0]
    assertEquals("牛肉面馆", first.counterparty)
    assertEquals(3200, first.amountCents)
    assertEquals(BillDirection.EXPENSE, first.direction)
    assertEquals(epoch(2024, 2, 1, 12, 0), first.epochMillis)
    assertEquals(2000, file.records[1].refundCents)
  }

  @Test
  fun utf8BillWithBomAndCrlfParses() {
    val text = "$wechatHeader\r\n2024-01-03 10:00:00,商户消费,便利店,饮料,支出,¥6.00,零钱,支付成功,4200011,1004,/\r\n"
    val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
    val file = BillCsv.parse(bytes)
    assertNotNull(file)
    assertEquals(BillSource.WECHAT, file!!.source)
    assertEquals(1, file.records.size)
    assertEquals(600, file.records[0].amountCents)
  }

  @Test
  fun nonBillTextReturnsNull() {
    assertNull(BillCsv.parse("hello,world\n1,2,3".toByteArray()))
    assertNull(BillCsv.parseText(""))
  }

  @Test
  fun moneyFormatsParse() {
    assertEquals(123456, BillCsv.parseAmount("¥1,234.56"))
    assertEquals(123456, BillCsv.parseAmount("￥1234.56"))
    assertEquals(1, BillCsv.parseAmount("0.01"))
    assertEquals(1200, BillCsv.parseAmount("12"))
    assertEquals(1001, BillCsv.parseAmount("10.005"))
    assertEquals(0, BillCsv.parseAmount(""))
    assertEquals(0, BillCsv.parseAmount("/"))
  }

  @Test
  fun timeFormatsParse() {
    assertEquals(epoch(2024, 1, 2, 3, 4, 5), BillCsv.parseTime("2024-01-02 03:04:05"))
    assertEquals(epoch(2024, 1, 2, 3, 4), BillCsv.parseTime("2024/1/2 3:04"))
    assertEquals(epoch(2024, 1, 2, 3, 4, 5), BillCsv.parseTime("2024-1-2 3:04:05"))
    assertEquals(0L, BillCsv.parseTime("不是时间"))
  }

  @Test
  fun csvRowsHandleQuotesCommasAndEscapedQuotes() {
    val rows = BillCsv.parseRows("a,\"b,c\",\"d\"\"e\"\n1,2,3")
    assertEquals(2, rows.size)
    assertEquals(listOf("a", "b,c", "d\"e"), rows[0])
    assertEquals(listOf("1", "2", "3"), rows[1])
  }

  @Test
  fun invalidDataRowIsCountedNotDropped() {
    val text = """
      $wechatHeader
      2024-01-04 09:00:00,商户消费,便利店,饮料,支出,¥3.00,零钱,支付成功,4200012,1005,/
      2024-13-45 99:99:99,商户消费,便利店,饮料,支出,¥3.00,零钱,支付成功,4200013,1006,/
      not-a-date,商户消费,便利店,饮料,支出,¥3.00,零钱,支付成功,4200014,1007,/
    """.trimIndent()
    val file = BillCsv.parseText(text)!!
    assertEquals(1, file.records.size)
    // 以数字开头但解析不出时间的行计入 invalid；以字母开头的行当作表尾说明跳过。
    assertEquals(1, file.invalidRows)
    assertEquals(2, file.totalRows)
  }

  // ---------- XLSX（微信新导出格式） ----------

  /** 造一个最小 xlsx：sharedStrings + sheet1（不写样式/workbook，解析只需要这两张表）。 */
  private fun xlsx(shared: List<String>, rowsXml: String): ByteArray {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val sst = buildString {
      append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
      append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
      shared.forEach { append("<si><t>").append(esc(it)).append("</t></si>") }
      append("</sst>")
    }
    val sheet = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
      """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$rowsXml</sheetData></worksheet>"""
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bos).use { z ->
      z.putNextEntry(java.util.zip.ZipEntry("xl/sharedStrings.xml"))
      z.write(sst.toByteArray(Charsets.UTF_8))
      z.closeEntry()
      z.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
      z.write(sheet.toByteArray(Charsets.UTF_8))
      z.closeEntry()
    }
    return bos.toByteArray()
  }

  private fun sharedCell(ref: String, index: Int) = """<c r="$ref" t="s"><v>$index</v></c>"""
  private fun valueCell(ref: String, value: String) = """<c r="$ref"><v>$value</v></c>"""
  private fun inlineCell(ref: String, text: String) = """<c r="$ref" t="inlineStr"><is><t>$text</t></is></c>"""
  private fun col(i: Int) = ('A' + i).toString()

  @Test
  fun wechatXlsxWithSerialDatesAndNumericAmountsParses() {
    val shared = listOf(
      "微信支付账单明细", // 0
      "交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)", "支付方式", "当前状态", "交易单号", "商户单号", "备注", // 1..11
      "商户消费", "美团", "美团外卖", "支出", "零钱", "支付成功", "4200001", "/", // 12..19
      "转账", "李四", "收入", "已收钱", "4200002", // 20..24
      "4200003", // 25
    )
    val headerRow = "<row r=\"18\">" + (1..11).mapIndexed { i, s -> sharedCell("${col(i)}18", s) }.joinToString("") + "</row>"
    // 46389.5 = 2027-01-02 12:00:00；金额是纯数值，不是带 ¥ 的字符串。
    val row19 = "<row r=\"19\">" +
      valueCell("A19", "46389.5") + sharedCell("B19", 12) + sharedCell("C19", 13) + sharedCell("D19", 14) +
      sharedCell("E19", 15) + valueCell("F19", "25.5") + sharedCell("G19", 16) + sharedCell("H19", 17) +
      sharedCell("I19", 18) + sharedCell("J19", 19) + sharedCell("K19", 19) + "</row>"
    val row20 = "<row r=\"20\">" +
      valueCell("A20", "46389.25") + sharedCell("B20", 20) + sharedCell("C20", 21) + sharedCell("D20", 19) +
      sharedCell("E20", 22) + valueCell("F20", "100") + sharedCell("G20", 16) + sharedCell("H20", 23) +
      sharedCell("I20", 24) + sharedCell("J20", 19) + sharedCell("K20", 19) + "</row>"
    // 第 21 行：部分单元格是 inlineStr，且有的列留空。
    val row21 = "<row r=\"21\">" +
      valueCell("A21", "46389.75") + inlineCell("B21", "群收款") + inlineCell("C21", "王五") + inlineCell("D21", "群收款") +
      sharedCell("E21", 22) + valueCell("F21", "0.5") + sharedCell("G21", 16) + sharedCell("H21", 23) +
      inlineCell("I21", "4200003") + "</row>"

    val rowsXml = "<row r=\"1\">${sharedCell("A1", 0)}</row>" + headerRow + row19 + row20 + row21
    val file = BillCsv.parse(xlsx(shared, rowsXml))
    assertNotNull(file)
    file!!
    assertEquals(BillSource.WECHAT, file.source)
    assertEquals(3, file.records.size)

    val first = file.records[0]
    assertEquals(epoch(2027, 1, 2, 12, 0, 0), first.epochMillis)
    assertEquals(2550, first.amountCents)
    assertEquals(BillDirection.EXPENSE, first.direction)
    assertEquals("美团", first.counterparty)
    assertEquals("美团外卖", first.product)
    assertEquals("商户消费", first.tradeType)
    assertEquals("零钱", first.payMethod)
    assertEquals("支付成功", first.status)
    assertEquals("4200001", first.orderNo)

    val second = file.records[1]
    assertEquals(epoch(2027, 1, 2, 6, 0, 0), second.epochMillis)
    assertEquals(10000, second.amountCents)
    assertEquals(BillDirection.INCOME, second.direction)
    assertEquals("李四", second.counterparty)

    val third = file.records[2]
    assertEquals(50, third.amountCents)
    assertEquals("群收款", third.tradeType)
    assertEquals("王五", third.counterparty)
    assertEquals("4200003", third.orderNo)
    assertEquals(BillDirection.INCOME, third.direction)
  }

  @Test
  fun excelSerialDatesConvertToLocalWallClock() {
    assertEquals(epoch(2027, 1, 2, 12, 0, 0), BillCsv.parseTime("46389.5"))
    assertEquals(epoch(2024, 1, 1, 12, 0, 0), BillCsv.parseTime("45292.5"))
    // 微信真实导出里的浮点序列：2027-01-02 15:27:31
    assertEquals(epoch(2027, 1, 2, 15, 27, 31), BillCsv.parseTime("46389.644108796296"))
    // 普通文本日期不受影响；越界的数字不当作日期。
    assertEquals(0L, BillCsv.parseTime("12345"))
  }

  @Test
  fun zipThatIsNotXlsxReturnsNull() {
    val bos = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(bos).use { z ->
      z.putNextEntry(java.util.zip.ZipEntry("readme.txt"))
      z.write("hello".toByteArray())
      z.closeEntry()
    }
    assertNull(BillCsv.parse(bos.toByteArray()))
  }
}
