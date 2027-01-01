package com.jiyibi.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotifyParserTest {
  private val wechat = NotifyParser.WECHAT
  private val alipay = NotifyParser.ALIPAY

  @Test
  fun wechatExpenseOnlyAmount() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "已支付 ¥13.10"))!!
    assertEquals(PayDirection.EXPENSE, e.direction)
    assertEquals(1310, e.amountCents)
    assertEquals("", e.peer)
  }

  @Test
  fun alipayExpenseWithMerchant() {
    val e = NotifyParser.parse(alipay, listOf("交易提醒", "你有一笔 32.00 元的支出，牛肉面馆"))!!
    assertEquals(PayDirection.EXPENSE, e.direction)
    assertEquals(3200, e.amountCents)
    assertEquals("牛肉面馆", e.merchant)
  }

  @Test
  fun wechatTransferOutKeepsPeer() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "你已成功向张三转账 ¥50.00"))!!
    assertEquals(PayDirection.TRANSFER, e.direction)
    assertEquals(5000, e.amountCents)
    assertEquals("张三", e.peer)
  }

  @Test
  fun wechatTransferInBecomesIncome() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "张三向你转账 ¥200.00"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(20000, e.amountCents)
    assertEquals("张三", e.peer)
  }

  @Test
  fun wechatCollectionBecomesIncome() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "微信支付收款 0.01元"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(1, e.amountCents)
  }

  @Test
  fun transferArrivedIsNotNoise() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "张三向你转账 ¥200.00 已到账"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(20000, e.amountCents)
    assertEquals("张三", e.peer)
  }

  @Test
  fun noiseIsIgnored() {
    val refund = NotifyParser.parse(wechat, listOf("微信支付", "已退款 ¥13.10"))!!
    assertEquals(PayDirection.IGNORE, refund.direction)

    val points = NotifyParser.parse(alipay, listOf("交易提醒", "你有一笔6.98元的支出，点击领取10个支付宝积分"))!!
    assertEquals(PayDirection.IGNORE, points.direction)

    val pending = NotifyParser.parse(wechat, listOf("微信", "[转账] 你有一笔待接收的转账，将于2小时后过期"))
    assertNull(pending)
  }
}
