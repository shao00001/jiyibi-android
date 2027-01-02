package com.jiyibi.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualPayScreenTest {

  @Test
  fun friendTransferSuccessPageByVerifiedName() {
    // 真机 OCR 样本（2027-01-01 22:40，微信好友转账成功页）
    val pay = ManualPayScreen.parse(listOf("支付成功", "李明航(**航)", "0.01", "完成"))!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(1, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun transferSuccessWithExplicitWords() {
    val pay = ManualPayScreen.parse(listOf("转账成功", "转给 张三", "¥50.00"))!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(5000, pay.amountCents)
    assertEquals("张三", pay.peer)
  }

  @Test
  fun payerWaitingForReceiverStillCountsAsTransfer() {
    val pay = ManualPayScreen.parse(listOf("等待对方确认收款", "转账给 李明航", "¥0.01"))!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(1, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun payerTransferDetailPageIsTransferOut() {
    // 真机 OCR 样本（2027-01-02 14:41，付款方转账详情页）：「李明航已收款」= 对方收下了，对付款方是转出
    val pay = ManualPayScreen.parse(
      listOf(
        "く", "14:41", "转账时间", "收款时间", "微信", "¥0.10 144 4",
        "李明航已收款", "0.10", "2027年01月01日22:25:42", "2027年01月01日22:25:52", "账单详情",
      ),
    )!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(10, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun payerChatAcceptedTransferCardIsTransferOut() {
    // 真机 OCR 样本（2027-01-02 14:41，付款方聊天里的转账卡片）：已被接收 = 对方收下了
    val pay = ManualPayScreen.parse(
      listOf("14:41", "转账", "转账", "李明航", "0.10", "已被接收", "¥0.10", "昨天 22:25", "已收款"),
    )!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(10, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun payerDetailWithCounterpartyReceivedIsTransferOut() {
    // 付款方详情页另一种状态文案：对方已收钱
    val pay = ManualPayScreen.parse(
      listOf("当前状态", "对方已收钱", "转账说明", "转账时间", "¥30.00", "收款时间"),
    )!!
    assertEquals(PayDirection.TRANSFER, pay.direction)
    assertEquals(3000, pay.amountCents)
  }

  @Test
  fun receiverPendingConfirmationIsNotRecorded() {
    val pay = ManualPayScreen.parse(listOf("李明航", "¥0.01", "待你确认收款", "确认收款"))
    assertNull(pay)
  }

  @Test
  fun receiverConfirmedIsIncome() {
    val pay = ManualPayScreen.parse(listOf("已收款", "¥0.01", "来自 李明航", "已存入零钱"))!!
    assertEquals(PayDirection.INCOME, pay.direction)
    assertEquals(1, pay.amountCents)
    assertEquals("李明航", pay.peer)
  }

  @Test
  fun plainExpenseSuccessPageIsLeftToAutoPath() {
    // 普通支付成功页（没有好友昵称、没有转账字样）自动监听会认，手动磁贴不接手
    assertNull(ManualPayScreen.parse(listOf("14:19", "5G", "支付成功", "¥13.10", "完成")))
  }

  @Test
  fun merchantQrCollectionPageWithoutPeerIsIncome() {
    // 收款码收款没有对方昵称，也直接记收入（不再交给自动路径）
    val pay = ManualPayScreen.parse(listOf("收款成功", "¥13.10", "已存入零钱"))!!
    assertEquals(PayDirection.INCOME, pay.direction)
    assertEquals(1310, pay.amountCents)
    assertEquals("", pay.peer)
  }

  @Test
  fun qrReceivedMoneyWithoutPeerIsIncome() {
    val pay = ManualPayScreen.parse(listOf("14:19", "5G", "已收钱", "¥8.80"))!!
    assertEquals(PayDirection.INCOME, pay.direction)
    assertEquals(880, pay.amountCents)
    assertEquals("", pay.peer)
  }

  @Test
  fun failedOrNonResultPagesAreIgnored() {
    assertNull(ManualPayScreen.parse(listOf("支付失败", "¥10.00")))
    assertNull(ManualPayScreen.parse(listOf("请输入密码", "¥10.00")))
    assertNull(ManualPayScreen.parse(listOf("和 李明航 的聊天", "¥0.01", "转账")))
    assertNull(ManualPayScreen.parse(emptyList()))
  }

  @Test
  fun statusBarNoiseDoesNotBecomeAmount() {
    // 状态栏时间/网速混进整屏 OCR 时不能把金额带偏
    val pay = ManualPayScreen.parse(listOf("14:19", "5G", "23.4", "KB/s", "转账成功", "¥13.10"))!!
    assertEquals(1310, pay.amountCents)
    assertEquals(PayDirection.TRANSFER, pay.direction)
  }
}

class RecentPayTest {

  @Test
  fun autoRecordBlocksManualSameAmountRegardlessOfDirection() {
    RecentPay.clear()
    RecentPay.record("微信", 1, PayDirection.EXPENSE, RecentPay.Source.AUTO, now = 1_000L)
    assertTrue(RecentPay.autoAlreadyHandled("微信", 1, now = 5_000L))
    assertNotNull(RecentPay.recent("微信", 1, now = 5_000L))
    assertNull(RecentPay.recent("微信", 2, now = 5_000L))
    // 窗口外过期
    assertNull(RecentPay.recent("微信", 1, now = 1_000L + RecentPay.WINDOW_MS + 1))
  }

  @Test
  fun manualRecordBlocksAutoSameAmount() {
    RecentPay.clear()
    RecentPay.record("微信", 1, PayDirection.TRANSFER, RecentPay.Source.MANUAL, now = 1_000L)
    assertTrue(RecentPay.manualAlreadyHandled("微信", 1, now = 3_000L))
    assertTrue(!RecentPay.autoAlreadyHandled("微信", 1, now = 3_000L))
  }

  @Test
  fun recordOnlyKeptForWindow() {
    RecentPay.clear()
    RecentPay.record("微信", 50, PayDirection.INCOME, RecentPay.Source.MANUAL, now = 100L)
    assertTrue(!RecentPay.manualAlreadyHandled("微信", 50, now = 100L + RecentPay.WINDOW_MS + 1))
  }
}
