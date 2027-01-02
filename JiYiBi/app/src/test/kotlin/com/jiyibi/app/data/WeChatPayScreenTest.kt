package com.jiyibi.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeChatPayScreenTest {

  @Test
  fun collectionSuccessPageIsIncome() {
    // 收款码收款成功页：无对方昵称
    val pay = WeChatPayScreen.parseIncome(listOf("收款成功", "¥13.10", "已存入零钱"))!!
    assertEquals(1310, pay.amountCents)
    assertEquals("", pay.merchant)
    assertEquals("", pay.peer)
  }

  @Test
  fun collectionSuccessPageWithPeer() {
    // 好友转账收款页：有对方昵称
    val pay = WeChatPayScreen.parseIncome(listOf("已收款", "¥0.01", "来自 李明航", "收款到账"))!!
    assertEquals(1, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun peerPaysYouPatternIsRecognised() {
    val pay = WeChatPayScreen.parseIncome(listOf("二维码收款", "张三向你付款 ¥12.50", "已存入零钱"))!!
    assertEquals(1250, pay.amountCents)
    assertEquals("张三", pay.peer)
  }

  @Test
  fun pendingConfirmationPageIsNotIncome() {
    val pay = WeChatPayScreen.parseIncome(listOf("待你确认收款", "¥0.01", "确认收款"))
    assertNull(pay)
  }

  @Test
  fun paySuccessPageIsNotIncome() {
    val pay = WeChatPayScreen.parseIncome(listOf("支付成功", "¥13.10", "完成"))
    assertNull(pay)
  }

  @Test
  fun refundOrFailedPageIsNotIncome() {
    assertNull(WeChatPayScreen.parseIncome(listOf("收款失败", "¥13.10", "已退还")))
    assertNull(WeChatPayScreen.parseIncome(listOf("已收款", "¥13.10", "已退款")))
    assertNull(WeChatPayScreen.parseIncome(listOf("收款成功", "¥13.10", "交易关闭")))
  }

  @Test
  fun transferPageIsNotIncome() {
    // 好友转账页含「转账」二字，交给别的路径，不当收款页
    assertNull(WeChatPayScreen.parseIncome(listOf("转账", "李明航", "¥0.01", "已收款")))
  }

  @Test
  fun ocrNoiseDoesNotBotherAmount() {
    // 状态栏时间 / 网速混入 OCR 行时不能把金额带偏
    val pay = WeChatPayScreen.parseIncome(
      listOf("14:19", "5G", "1.23", "KB/s", "收款成功", "¥13.10", "已存入零钱"),
    )!!
    assertEquals(1310, pay.amountCents)
  }

  @Test
  fun expenseParseStillWorksAndIgnoresIncomePage() {
    val pay = WeChatPayScreen.parse(listOf("支付成功", "¥13.10", "完成"), "拼多多")!!
    assertEquals(1310, pay.amountCents)
    assertEquals("拼多多", pay.merchant)
    // 收款页不能被支出页解析误吃
    assertNull(WeChatPayScreen.parse(listOf("收款成功", "¥13.10", "已存入零钱")))
  }
}
