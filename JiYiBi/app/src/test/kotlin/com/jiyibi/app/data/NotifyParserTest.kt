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
    assertEquals("经营收款", e.incomeType)
    assertEquals("扫码收款", e.channelDetail)
  }

  @Test
  fun transferArrivedIsNotNoise() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "张三向你转账 ¥200.00 已到账"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(20000, e.amountCents)
    assertEquals("张三", e.peer)
    assertEquals("转账收入", e.incomeType)
    assertEquals("转账", e.channelDetail)
  }

  @Test
  fun wechatTransferInHasIncomeTypeAndChannelDetail() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "张三向你转账 ¥200.00"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(20000, e.amountCents)
    assertEquals("张三", e.peer)
    assertEquals("转账收入", e.incomeType)
    assertEquals("转账", e.channelDetail)
  }

  @Test
  fun wechatMerchantCollectionBecomesBusinessIncome() {
    val e = NotifyParser.parse(wechat, listOf("微信收款助手", "经营收款到账 100.00元"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(10000, e.amountCents)
    assertEquals("经营收款", e.incomeType)
    assertEquals("经营码", e.channelDetail)
  }

  @Test
  fun alipayQrPaymentBecomesBusinessIncome() {
    val e = NotifyParser.parse(alipay, listOf("交易提醒", "扫码向你付款 12.50元"))!!
    assertEquals(PayDirection.INCOME, e.direction)
    assertEquals(1250, e.amountCents)
    assertEquals("经营收款", e.incomeType)
    assertEquals("扫码收款", e.channelDetail)
  }

  @Test
  fun wechatWithdrawIsIgnored() {
    val e = NotifyParser.parse(wechat, listOf("微信支付", "零钱提现 100.00元 已到账"))!!
    assertEquals(PayDirection.IGNORE, e.direction)
  }

  // ---- 收入分类 / 方式推断（纯函数，反射调用 private 便于覆盖各分支） ----

  @Test
  fun incomeTypeInferenceCoversSubTypes() {
    val cls = NotifyParser::class.java
    val detail = cls.getDeclaredMethod("inferChannelDetail", String::class.java, Boolean::class.javaPrimitiveType)
      .apply { isAccessible = true }
    val type = cls.getDeclaredMethod(
      "inferIncomeType", String::class.java, String::class.java, Boolean::class.javaPrimitiveType,
    ).apply { isAccessible = true }
    fun infer(text: String, incoming: Boolean = false): Pair<String, String> {
      val d = detail.invoke(NotifyParser, text, incoming) as String
      val t = type.invoke(NotifyParser, text, d, incoming) as String
      return t to d
    }
    assertEquals("红包" to "红包", infer("微信红包 8.88元"))
    assertEquals("AA 代收" to "群收款", infer("群收款到账 30.00元"))
    assertEquals("AA 代收" to "群收款", infer("AA收款 20.00元"))
    assertEquals("报销" to "收款", infer("报销到账 120.00元"))
    assertEquals("工资" to "收款", infer("代发工资 8000.00元"))
    assertEquals("转账收入" to "转账", infer("张三向你转账 ¥200.00", incoming = true))
    assertEquals("经营收款" to "经营码", infer("商户收款到账 50.00元"))
    assertEquals("红包" to "赞赏码", infer("赞赏码收款 5.00元"))
    assertEquals("转账收入" to "收款", infer("收到一笔 10.00元"))
  }

  @Test
  fun refundIsParsedAsRefundEvent() {
    val refund = NotifyParser.parse(wechat, listOf("微信支付", "已退款 ¥13.10"))!!
    assertEquals(PayDirection.INCOME, refund.direction)
    assertEquals(true, refund.isRefund)
    assertEquals(1310, refund.amountCents)
    assertEquals("退款", refund.incomeType)
    assertEquals("退款", refund.channelDetail)

    val ali = NotifyParser.parse(alipay, listOf("交易提醒", "退款 12.50 元 已退回余额"))!!
    assertEquals(PayDirection.INCOME, ali.direction)
    assertEquals(true, ali.isRefund)
    assertEquals(1250, ali.amountCents)

    // 营销话术里的「退款」不算退款事件
    val ad = NotifyParser.parse(wechat, listOf("微信支付", "本店支持7天无理由退款 ¥0.01"))!!
    assertEquals(PayDirection.IGNORE, ad.direction)
  }

  @Test
  fun noiseIsIgnored() {
    val points = NotifyParser.parse(alipay, listOf("交易提醒", "你有一笔6.98元的支出，点击领取10个支付宝积分"))!!
    assertEquals(PayDirection.IGNORE, points.direction)

    val pending = NotifyParser.parse(wechat, listOf("微信", "[转账] 你有一笔待接收的转账，将于2小时后过期"))
    assertNull(pending)
  }
}
