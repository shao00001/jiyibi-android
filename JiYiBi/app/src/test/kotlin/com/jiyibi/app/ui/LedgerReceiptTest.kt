package com.jiyibi.app.ui

import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 收款账本新逻辑的单测：退款冲减、客户/应收、快捷收款、收入静默、日切窗口、备份恢复。
 * Ledger 是单例，这里不调 init（persist 在无 prefs 时自动跳过），每个用例前后手动清空状态。
 */
class LedgerReceiptTest {

  @Before
  fun setUp() = reset()

  @After
  fun tearDown() = reset()

  private fun reset() {
    Ledger.txs.clear()
    Ledger.rules.clear()
    Ledger.customers.clear()
    Ledger.receivables.clear()
    Ledger.wallets.clear()
    Ledger.wallets.addAll(DefaultWallets.list())
    Ledger.updateReceiptMode(false)
    Ledger.updateDayCutHour(0)
  }

  private fun incomeEvent(
    cents: Int,
    peer: String = "",
    incomeType: String = "经营收款",
    channelDetail: String = "扫码收款",
    channel: String = "微信",
    merchant: String = "",
  ) = PayEvent(
    pkg = if (channel == "微信") "com.tencent.mm" else "com.eg.android.AlipayGphone",
    channel = channel,
    amountCents = cents,
    merchant = merchant,
    direction = PayDirection.INCOME,
    title = "微信支付",
    text = "收款 $cents",
    timestamp = System.currentTimeMillis(),
    peer = peer,
    incomeType = incomeType,
    channelDetail = channelDetail,
  )

  private fun localMs(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) =
    LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

  @Test
  fun refundMatchesOriginalAndReducesWallet() {
    val tx = Ledger.addFromIsland(incomeEvent(10000), "经营收款", false)
    assertEquals("w-wechat", tx.walletId)
    assertEquals(10000, Ledger.balanceCents("w-wechat"))

    val r1 = Ledger.applyRefund(3000, "微信", "扫码收款", source = "退款 · 通知")!!
    assertEquals(-3000, r1.amountCents)
    assertEquals("退款", r1.category)
    assertEquals("w-wechat", r1.walletId)
    assertEquals(tx.id, r1.refundOf)
    assertEquals(3000, Ledger.txs.first { it.id == tx.id }.refundedCents)
    assertEquals(7000, Ledger.balanceCents("w-wechat"))

    // 部分退款可以累加，直到退满；退满后不再挂到这笔上
    val r2 = Ledger.applyRefund(7000, "微信")!!
    assertEquals(tx.id, r2.refundOf)
    assertEquals(10000, Ledger.txs.first { it.id == tx.id }.refundedCents)
    assertEquals(0, Ledger.balanceCents("w-wechat"))

    val r3 = Ledger.applyRefund(1000, "微信")!!
    assertEquals(-1000, r3.amountCents)
    assertEquals("", r3.refundOf)
    assertEquals(-1000, Ledger.balanceCents("w-wechat"))
  }

  @Test
  fun refundWithoutOriginalStillWritesNegativeIncome() {
    val r = Ledger.applyRefund(500, "支付宝")!!
    assertEquals(-500, r.amountCents)
    assertEquals(TxKind.INCOME, r.kind)
    assertTrue(r.isRefund)
    assertEquals(-500, Ledger.balanceCents("w-alipay"))
  }

  @Test
  fun refundEventUsesEventFields() {
    val event = PayEvent(
      pkg = "com.tencent.mm", channel = "微信", amountCents = 250, merchant = "", direction = PayDirection.INCOME,
      title = "微信支付", text = "退款成功 ¥2.50", timestamp = System.currentTimeMillis(),
      peer = "", incomeType = "退款", channelDetail = "退款", isRefund = true,
    )
    val tx = Ledger.applyRefundEvent(event)!!
    assertEquals(-250, tx.amountCents)
    assertEquals("退款 · 通知", tx.source)
  }

  @Test
  fun incomeEventAutoCreatesCustomerAndReceivableSettlement() {
    val tx = Ledger.addFromIsland(
      incomeEvent(10000, peer = "张三", incomeType = "转账收入", channelDetail = "转账"),
      "转账收入", false,
    )
    assertEquals("张三", tx.payer)
    assertTrue(tx.customerId.isNotEmpty())
    assertTrue(Ledger.customers.any { it.name == "张三" })
    assertEquals(1, Ledger.customers.size)

    val rec = Ledger.addReceivable("", "张三", 20000, note = "午饭赊账")!!
    assertEquals(20000, rec.outstandingCents)
    assertEquals("张三", rec.customerName)
    assertTrue(rec.customerId.isNotEmpty())

    // 部分核销
    val p1 = Ledger.settleReceivable(rec.id, 12000, "w-cash", "转账收入")!!
    assertEquals(TxKind.INCOME, p1.kind)
    assertEquals(12000, p1.amountCents)
    assertEquals("w-cash", p1.walletId)
    assertEquals("张三", p1.payer)
    assertEquals(rec.id, p1.receivableId)
    assertEquals(8000, Ledger.receivables.first { it.id == rec.id }.outstandingCents)
    assertEquals(false, Ledger.receivables.first { it.id == rec.id }.closed)
    assertEquals(8000, Ledger.outstandingCents())

    // 尾款结清
    Ledger.settleReceivable(rec.id, 99000, "w-cash")
    val done = Ledger.receivables.first { it.id == rec.id }
    assertTrue(done.closed)
    assertEquals(0, done.outstandingCents)
    assertEquals(0, Ledger.outstandingCents())
    assertEquals(20000, Ledger.balanceCents("w-cash"))

    // 已结清不能再核销
    assertNull(Ledger.settleReceivable(rec.id, 100, "w-cash"))
  }

  @Test
  fun quickReceiptRecordsIncomeAndCustomer() {
    val tx = Ledger.addQuickReceipt(5000, "经营收款", "w-wechat", "李四", project = "剪发")!!
    assertEquals(TxKind.INCOME, tx.kind)
    assertEquals(5000, tx.amountCents)
    assertEquals("快捷收款", tx.source)
    assertEquals("李四", tx.payer)
    assertEquals("剪发", tx.project)
    assertEquals("经营收款", tx.category)
    assertTrue(tx.customerId.isNotEmpty())
    assertTrue(Ledger.customers.any { it.name == "李四" })
    assertEquals(5000, Ledger.balanceCents("w-wechat"))

    // 现金钱包 + 空分类时 channelDetail 自动落「现金」
    val cash = Ledger.addQuickReceipt(1200, "其他", "w-cash", "")!!
    assertEquals("现金", cash.channelDetail)
    assertEquals("", cash.payer)
  }

  @Test
  fun shouldAutoBookIncomeFollowsReceiptModeOrIncomeRule() {
    val ev = incomeEvent(800, peer = "王五", incomeType = "转账收入", channelDetail = "转账")
    assertEquals(false, Ledger.shouldAutoBookIncome(ev))

    Ledger.updateReceiptMode(true)
    assertEquals(true, Ledger.shouldAutoBookIncome(ev))
    val tx = Ledger.autoBookIncome(ev)!!
    assertEquals("转账收入", tx.category)
    assertEquals("王五", tx.payer)
    assertTrue(tx.id.startsWith("island-"))
    Ledger.updateReceiptMode(false)
    assertEquals(false, Ledger.shouldAutoBookIncome(ev))

    // 停用的收入规则不触发
    Ledger.addRule("王五", "红包", income = true)
    assertEquals(true, Ledger.shouldAutoBookIncome(ev))
    Ledger.setRuleEnabled("王五", false, income = true)
    assertEquals(false, Ledger.shouldAutoBookIncome(ev))

    // 重新启用后，静默入账用规则里的分类，并且 hits +1
    Ledger.setRuleEnabled("王五", true, income = true)
    val tx2 = Ledger.autoBookIncome(ev)!!
    assertEquals("红包", tx2.category)
    assertEquals(1, Ledger.findRule("王五", income = true)!!.hits)
    // 支出规则与收入规则互不干扰
    assertNull(Ledger.findRule("王五", income = false))
  }

  @Test
  fun dayWindowRespectsCutHour() {
    val noon = localMs(2027, 1, 2, 12, 0)
    val (s0, e0) = Ledger.dayWindow(noon, 0)
    assertEquals(localMs(2027, 1, 2, 0, 0), s0)
    assertEquals(localMs(2027, 1, 3, 0, 0), e0)

    // 日切 4 点：凌晨 3 点算前一天
    val (s1, _) = Ledger.dayWindow(localMs(2027, 1, 2, 3, 0), 4)
    assertEquals(localMs(2027, 1, 1, 4, 0), s1)
    // 凌晨 5 点算当天
    val (s2, _) = Ledger.dayWindow(localMs(2027, 1, 2, 5, 0), 4)
    assertEquals(localMs(2027, 1, 2, 4, 0), s2)
  }

}
