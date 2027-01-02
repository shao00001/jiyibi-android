package com.jiyibi.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportDataTest {

  private fun tx(
    kind: TxKind,
    cents: Int,
    category: String,
    merchant: String,
    channel: String = "微信",
    walletId: String = "w-wechat",
    payer: String = "",
    remark: String = "",
    feeCents: Int = 0,
    refundOf: String = "",
    ts: Long = 1_700_000_000_000L,
  ) = Tx(
    id = "t-$merchant-$cents",
    merchant = merchant,
    amountCents = cents,
    category = category,
    tag = Tag.MANUAL,
    epochMillis = ts,
    channel = channel,
    account = "微信零钱",
    kind = kind,
    walletId = walletId,
    payer = payer,
    remark = remark,
    feeCents = feeCents,
    refundOf = refundOf,
  )

  @Test
  fun csvHasBomHeaderAndRows() {
    val txs = listOf(
      tx(TxKind.EXPENSE, 2550, "餐饮 · 外卖", "美团", remark = "带,逗号的备注"),
      tx(TxKind.INCOME, 6000, "经营收款", "扫码收款", payer = "张三", feeCents = 38),
      tx(TxKind.INCOME, -3000, "退款", "退款 · 扫码收款", refundOf = "t-x"),
    )
    val csv = ExportData.ledgerCsv(txs, DefaultWallets.list())
    assertTrue(csv.startsWith("\uFEFF"))
    val lines = csv.removePrefix("\uFEFF").trim().split("\n")
    assertEquals(4, lines.size)
    assertEquals("时间,方向,金额(元),手续费(元),分类,渠道,收款方式,钱包,付款方/客户,项目,备注,来源", lines[0])
    assertTrue(lines[1].contains(",支出,25.50,"))
    assertTrue(lines[1].contains("\"带,逗号的备注\""))
    assertTrue(lines[1].contains(",微信零钱,"))
    assertTrue(lines[2].contains(",收入,60.00,0.38,"))
    assertTrue(lines[2].contains(",张三,"))
    assertTrue(lines[3].contains(",退款,-30.00,"))
  }

  @Test
  fun csvEscapesQuotes() {
    val csv = ExportData.ledgerCsv(listOf(tx(TxKind.EXPENSE, 100, "其他", "店\"名", remark = "a\"b")), DefaultWallets.list())
    val line = csv.trim().split("\n")[1]
    assertTrue(line.contains("\"a\"\"b\""))
  }

  @Test
  fun backupEncryptDecryptRoundtrip() {
    val json = "{\"txs\":[],\"receiptMode\":true}"
    // 空口令 = 明文
    assertEquals(json, ExportData.encryptBackup(json, ""))
    assertFalse(ExportData.isEncrypted(json))
    assertEquals(json, ExportData.decryptBackup(json, ""))

    val enc = ExportData.encryptBackup(json, "my-pass-123")
    assertTrue(ExportData.isEncrypted(enc))
    assertTrue(enc.startsWith("JYBBAK1:"))
    assertEquals(json, ExportData.decryptBackup(enc, "my-pass-123"))
    assertNull(ExportData.decryptBackup(enc, "wrong-pass"))
    assertNull(ExportData.decryptBackup(enc, ""))
    // 同一明文两次加密的密文不同（随机 salt/iv）
    assertTrue(enc != ExportData.encryptBackup(json, "my-pass-123"))
  }

  @Test
  fun tamperedOrGarbageBackupReturnsNull() {
    val enc = ExportData.encryptBackup("{\"a\":1}", "pw")
    val tampered = enc.dropLast(2) + "AA"
    assertNull(ExportData.decryptBackup(tampered, "pw"))
    assertNull(ExportData.decryptBackup("hello world", "pw"))
    assertNull(ExportData.decryptBackup("JYBBAK1:notbase64!!", "pw"))
  }
}
