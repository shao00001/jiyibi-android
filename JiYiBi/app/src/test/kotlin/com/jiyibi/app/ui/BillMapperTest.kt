package com.jiyibi.app.ui

import com.jiyibi.app.data.BillDirection
import com.jiyibi.app.data.BillFile
import com.jiyibi.app.data.BillRecord
import com.jiyibi.app.data.BillSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class BillMapperTest {
  private val wallets = DefaultWallets.list()

  private fun ts(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
    LocalDateTime.of(y, mo, d, h, mi, s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

  private fun wx(
    type: String,
    dir: BillDirection,
    cents: Int,
    party: String = "",
    product: String = "",
    status: String = "支付成功",
    pay: String = "零钱",
    time: Long = ts(2024, 1, 1, 12, 0),
    order: String = "wx1001",
  ) = BillRecord(
    source = BillSource.WECHAT,
    epochMillis = time,
    direction = dir,
    amountCents = cents,
    counterparty = party,
    product = product,
    tradeType = type,
    status = status,
    orderNo = order,
    payMethod = pay,
  )

  private fun ali(
    type: String,
    dir: BillDirection,
    cents: Int,
    party: String = "",
    product: String = "",
    status: String = "交易成功",
    pay: String = "余额宝",
    refundCents: Int = 0,
    time: Long = ts(2024, 2, 1, 12, 0),
    order: String = "ali1001",
  ) = BillRecord(
    source = BillSource.ALIPAY,
    epochMillis = time,
    direction = dir,
    amountCents = cents,
    counterparty = party,
    product = product,
    tradeType = type,
    status = status,
    orderNo = order,
    payMethod = pay,
    refundCents = refundCents,
  )

  private fun tx(
    kind: TxKind,
    cents: Int,
    merchant: String,
    time: Long,
    id: String = "t-1",
  ) = Tx(
    id = id,
    merchant = merchant,
    amountCents = cents,
    category = "其他",
    tag = Tag.MANUAL,
    epochMillis = time,
    channel = "微信",
    kind = kind,
  )

  // ---------- 微信 ----------

  @Test
  fun wechatExpenseGoesToWechatWalletAndGuessesCategory() {
    val tx = BillMapper.toTx(wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "美团外卖"), BillSource.WECHAT, wallets)
    assertNotNull(tx)
    tx!!
    assertEquals(TxKind.EXPENSE, tx.kind)
    assertEquals("美团", tx.merchant)
    assertEquals("餐饮 · 外卖", tx.category)
    assertEquals(DefaultWallets.WECHAT_ID, tx.walletId)
    assertEquals("微信", tx.channel)
    assertEquals("微信账单导入", tx.source)
    assertEquals(Tag.MANUAL, tx.tag)
  }

  @Test
  fun wechatBankPaymentUsesBankWallet() {
    val tx = BillMapper.toTx(
      wx("商户消费", BillDirection.EXPENSE, 8800, " Apple ", "手机", pay = "招商银行(1234)"),
      BillSource.WECHAT, wallets,
    )!!
    assertEquals(DefaultWallets.BANK_ID, tx.walletId)
    assertEquals("银行卡", tx.channel)
  }

  @Test
  fun wechatTransferIncomeKeepsPeerAndCategory() {
    val tx = BillMapper.toTx(wx("转账", BillDirection.INCOME, 10000, "李四", "", status = "已收钱"), BillSource.WECHAT, wallets)!!
    assertEquals(TxKind.INCOME, tx.kind)
    assertEquals("转账收入", tx.category)
    assertEquals("李四", tx.peer)
    assertEquals("转账", tx.channelDetail)
    assertEquals(DefaultWallets.WECHAT_ID, tx.walletId)
  }

  @Test
  fun wechatTransferOutIsExternalTransfer() {
    val tx = BillMapper.toTx(wx("转账", BillDirection.EXPENSE, 5000, "王五", "", status = "已转账"), BillSource.WECHAT, wallets)!!
    assertEquals(TxKind.TRANSFER, tx.kind)
    assertEquals("转给 王五", tx.merchant)
    assertEquals(Categories.TRANSFER, tx.category)
    assertEquals("王五", tx.peer)
    assertEquals("", tx.toWalletId)
  }

  @Test
  fun wechatRedPacketIncomeIsRedPacketCategory() {
    val tx = BillMapper.toTx(wx("微信红包", BillDirection.INCOME, 888, "张三", "", status = "已收钱"), BillSource.WECHAT, wallets)!!
    assertEquals(TxKind.INCOME, tx.kind)
    assertEquals("红包", tx.category)
    assertEquals("红包", tx.channelDetail)
  }

  @Test
  fun wechatBusinessIncomeUsesBankWalletAndBusinessCategory() {
    val tx = BillMapper.toTx(
      wx("经营收款", BillDirection.INCOME, 10000, "顾客A", "", pay = "经营账户"),
      BillSource.WECHAT, wallets,
    )!!
    assertEquals("经营收款", tx.category)
    assertEquals("扫码收款", tx.channelDetail)
    assertEquals(DefaultWallets.BANK_ID, tx.walletId)
    assertEquals("银行卡", tx.channel)
  }

  @Test
  fun wechatGroupAndSalaryAndInterestIncome() {
    assertEquals(
      "AA 代收",
      BillMapper.toTx(wx("群收款", BillDirection.INCOME, 100, "室友群", "群收款"), BillSource.WECHAT, wallets)!!.category,
    )
    // 工资入账在微信账单里常显示为「转账」，靠商品/备注里的「工资」识别。
    assertEquals(
      "工资",
      BillMapper.toTx(wx("转账", BillDirection.INCOME, 500000, "公司", "工资"), BillSource.WECHAT, wallets)!!.category,
    )
    val interest = BillMapper.toTx(wx("零钱通收益", BillDirection.INCOME, 1, "", "", status = "已到账"), BillSource.WECHAT, wallets)!!
    assertEquals("利息", interest.category)
  }

  @Test
  fun wechatWithdrawAndRefundedAreIgnored() {
    assertNull(BillMapper.toTx(wx("零钱提现", BillDirection.NEUTRAL, 20000), BillSource.WECHAT, wallets))
    assertNull(BillMapper.toTx(wx("零钱提现", BillDirection.EXPENSE, 20000), BillSource.WECHAT, wallets))
    assertNull(
      BillMapper.toTx(
        wx("商户消费", BillDirection.EXPENSE, 5000, "商店", "商品", status = "已全额退款"),
        BillSource.WECHAT, wallets,
      ),
    )
    assertNull(
      BillMapper.toTx(
        wx("商户消费", BillDirection.EXPENSE, 5000, "商店", "商品", status = "交易关闭"),
        BillSource.WECHAT, wallets,
      ),
    )
  }

  @Test
  fun wechatPartialRefundKeepsExpense() {
    val tx = BillMapper.toTx(
      wx("商户消费", BillDirection.EXPENSE, 5000, "商店", "商品", status = "已部分退款"),
      BillSource.WECHAT, wallets,
    )
    assertNotNull(tx)
    assertEquals(5000, tx!!.amountCents)
  }

  // ---------- 支付宝 ----------

  @Test
  fun alipayExpenseUsesCategoryMappingAndAlipayWallet() {
    val tx = BillMapper.toTx(
      ali("餐饮美食", BillDirection.EXPENSE, 3200, "某小馆", "午餐"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals(TxKind.EXPENSE, tx.kind)
    assertEquals("某小馆", tx.merchant)
    assertEquals("餐饮 · 外卖", tx.category)
    assertEquals(DefaultWallets.ALIPAY_ID, tx.walletId)
    assertEquals("支付宝", tx.channel)
    assertEquals("支付宝账单导入", tx.source)
  }

  @Test
  fun alipayPartialRefundIsSubtractedFromExpense() {
    val tx = BillMapper.toTx(
      ali("日用百货", BillDirection.EXPENSE, 5000, "某商店", "退货", refundCents = 2000),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals(3000, tx.amountCents)
  }

  @Test
  fun alipayFullRefundIsIgnored() {
    assertNull(
      BillMapper.toTx(
        ali("日用百货", BillDirection.EXPENSE, 5000, "某商店", "退货", refundCents = 5000),
        BillSource.ALIPAY, wallets,
      ),
    )
  }

  @Test
  fun alipayBankCardUsesBankWallet() {
    val tx = BillMapper.toTx(
      ali("数码电器", BillDirection.EXPENSE, 199900, "某旗舰店", "耳机", pay = "招商银行储蓄卡(1234)"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals(DefaultWallets.BANK_ID, tx.walletId)
    assertEquals("网购", tx.category)
  }

  @Test
  fun alipayTransferOutAndRedPacketIncome() {
    val out = BillMapper.toTx(
      ali("转账红包", BillDirection.EXPENSE, 20000, "张三", "转账", pay = "账户余额"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals(TxKind.TRANSFER, out.kind)
    assertEquals("转给 张三", out.merchant)
    assertEquals("张三", out.peer)

    val income = BillMapper.toTx(
      ali("转账红包", BillDirection.INCOME, 888, "张三", "新年红包"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals(TxKind.INCOME, income.kind)
    assertEquals("红包", income.category)
    assertEquals("张三", income.peer)
  }

  @Test
  fun alipayTransferIncomeAndInterest() {
    val income = BillMapper.toTx(
      ali("转账红包", BillDirection.INCOME, 20000, "李四", "转账", pay = "账户余额"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals("转账收入", income.category)
    assertEquals("转账", income.channelDetail)

    val interest = BillMapper.toTx(
      ali("投资理财", BillDirection.INCOME, 35, "", "余额宝收益"),
      BillSource.ALIPAY, wallets,
    )!!
    assertEquals("利息", interest.category)
  }

  @Test
  fun alipayClosedAndNeutralAreIgnored() {
    assertNull(
      BillMapper.toTx(
        ali("日用百货", BillDirection.EXPENSE, 1000, "某店", "商品", status = "交易关闭"),
        BillSource.ALIPAY, wallets,
      ),
    )
    assertNull(
      BillMapper.toTx(
        ali("投资理财", BillDirection.NEUTRAL, 10000, "", "余额宝-转入"),
        BillSource.ALIPAY, wallets,
      ),
    )
  }

  // ---------- 导入计划与去重 ----------

  @Test
  fun planCountsDuplicatesAndIgnored() {
    val file = BillFile(
      source = BillSource.WECHAT,
      records = listOf(
        wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "美团外卖", time = ts(2024, 1, 1, 8, 15), order = "o1"),
        wx("转账", BillDirection.INCOME, 10000, "李四", "", status = "已收钱", time = ts(2024, 1, 1, 10, 0), order = "o2"),
        wx("零钱提现", BillDirection.NEUTRAL, 20000, time = ts(2024, 1, 1, 11, 0), order = "o3"),
        wx("商户消费", BillDirection.EXPENSE, 5000, "商店", "商品", status = "已全额退款", time = ts(2024, 1, 1, 12, 0), order = "o4"),
      ),
      invalidRows = 1,
    )
    val existing = listOf(tx(TxKind.EXPENSE, 2550, "美团", ts(2024, 1, 1, 8, 15)))
    val plan = BillMapper.plan(file, wallets, existing)
    assertEquals(5, plan.total)
    assertEquals(1, plan.importable)
    assertEquals(1, plan.duplicates)
    assertEquals(3, plan.ignored)
    assertEquals("李四", plan.toAdd[0].merchant)
  }

  @Test
  fun planIsIdempotentAcrossTwoImports() {
    val file = BillFile(
      source = BillSource.WECHAT,
      records = listOf(
        wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "美团外卖", time = ts(2024, 1, 1, 8, 15), order = "o1"),
        wx("商户消费", BillDirection.EXPENSE, 1200, "便利店", "饮料", time = ts(2024, 1, 1, 9, 0), order = "o2"),
      ),
    )
    val first = BillMapper.plan(file, wallets, emptyList())
    assertEquals(2, first.importable)
    val second = BillMapper.plan(file, wallets, first.toAdd)
    assertEquals(0, second.importable)
    assertEquals(2, second.duplicates)
  }

  @Test
  fun duplicateRowInsideSameFileIsSkipped() {
    val rec = wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "美团外卖", time = ts(2024, 1, 1, 8, 15), order = "o1")
    val file = BillFile(source = BillSource.WECHAT, records = listOf(rec, rec))
    val plan = BillMapper.plan(file, wallets, emptyList())
    assertEquals(1, plan.importable)
    assertEquals(1, plan.duplicates)
  }

  @Test
  fun nearMatchNeedsSameNameOrVeryCloseTime() {
    val t0 = ts(2024, 1, 1, 12, 0)
    val file = BillFile(
      source = BillSource.WECHAT,
      records = listOf(
        wx("商户消费", BillDirection.EXPENSE, 2000, "瑞幸咖啡", "拿铁", time = ts(2024, 1, 1, 12, 1, 30), order = "o1"),
      ),
    )
    // 90 秒前同金额但商户名不同：不判重（可能是另一笔消费）。
    val other = listOf(tx(TxKind.EXPENSE, 2000, "其他店", t0, id = "t-other"))
    assertEquals(1, BillMapper.plan(file, wallets, other).importable)
    // 同名商户、90 秒内：判重。
    val same = listOf(tx(TxKind.EXPENSE, 2000, "瑞幸咖啡", t0, id = "t-same"))
    assertEquals(0, BillMapper.plan(file, wallets, same).importable)
  }

  @Test
  fun importedTxIdIsStableForSameOrderAndUniqueAcrossOrders() {
    val a = BillMapper.toTx(wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "", order = "wx123"), BillSource.WECHAT, wallets)!!
    val b = BillMapper.toTx(wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "", order = "wx123"), BillSource.WECHAT, wallets)!!
    val c = BillMapper.toTx(wx("商户消费", BillDirection.EXPENSE, 2550, "美团", "", order = "wx124"), BillSource.WECHAT, wallets)!!
    assertEquals(a.id, b.id)
    assertTrue(a.id != c.id)
    assertTrue(a.id.startsWith("wx-bill-"))
  }
}
