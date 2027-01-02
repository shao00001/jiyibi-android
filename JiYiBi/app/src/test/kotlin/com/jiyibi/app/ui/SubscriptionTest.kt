package com.jiyibi.app.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SubscriptionTest {

  private val zone: ZoneId get() = ZoneId.systemDefault()

  private fun epochOf(y: Int, m: Int, d: Int): Long =
    LocalDate.of(y, m, d).atStartOfDay(zone).toInstant().toEpochMilli()

  private fun dateOf(epoch: Long): LocalDate = localDate(epoch)

  @Before
  fun setUp() {
    Ledger.txs.clear()
    Ledger.subscriptions.clear()
    Ledger.wallets.clear()
    Ledger.wallets.add(Wallet("w1", "微信零钱", WalletKind.WECHAT, 0))
  }

  @After
  fun tearDown() {
    Ledger.txs.clear()
    Ledger.subscriptions.clear()
    Ledger.wallets.clear()
  }

  @Test
  fun monthlyAnchorStaysOnOriginalDay() {
    val anchor = epochOf(2026, 1, 31)
    // 2 月落到 28 日，3 月回到 31 日，不会越扣越早。
    assertEquals(LocalDate.of(2026, 2, 28), dateOf(subOccurrenceAt(anchor, SubCycle.MONTHLY, 1)))
    assertEquals(LocalDate.of(2026, 3, 31), dateOf(subOccurrenceAt(anchor, SubCycle.MONTHLY, 2)))
    assertEquals(LocalDate.of(2027, 1, 31), dateOf(subOccurrenceAt(anchor, SubCycle.MONTHLY, 12)))
  }

  @Test
  fun monthlyAnchorLandsOnLeapDay() {
    val anchor = epochOf(2028, 1, 31)
    assertEquals(LocalDate.of(2028, 2, 29), dateOf(subOccurrenceAt(anchor, SubCycle.MONTHLY, 1)))
  }

  @Test
  fun quarterlyYearlyWeekly() {
    val anchor = epochOf(2026, 3, 15)
    assertEquals(LocalDate.of(2026, 6, 15), dateOf(subOccurrenceAt(anchor, SubCycle.QUARTERLY, 1)))
    assertEquals(LocalDate.of(2028, 3, 15), dateOf(subOccurrenceAt(anchor, SubCycle.YEARLY, 2)))
    assertEquals(LocalDate.of(2026, 3, 29), dateOf(subOccurrenceAt(anchor, SubCycle.WEEKLY, 2)))
  }

  @Test
  fun firstEpochKeepsTodayAndSkipsPastAnchor() {
    val now = epochOf(2026, 6, 10) + 12 * 60 * 60 * 1000L
    // 选今天：就是今天扣费。
    assertEquals(epochOf(2026, 6, 10), subFirstEpoch(epochOf(2026, 6, 10), SubCycle.MONTHLY, now))
    // 选未来：原样用选的日期。
    assertEquals(epochOf(2026, 6, 15), subFirstEpoch(epochOf(2026, 6, 15), SubCycle.MONTHLY, now))
    // 选过去：顺延到下一个还没过的扣费日。
    assertEquals(epochOf(2026, 7, 1), subFirstEpoch(epochOf(2026, 6, 1), SubCycle.MONTHLY, now))
  }

  @Test
  fun nextEpochIsStrictlyAfter() {
    val anchor = epochOf(2026, 1, 31)
    assertEquals(epochOf(2026, 3, 31), subNextEpoch(anchor, SubCycle.MONTHLY, epochOf(2026, 2, 28)))
    assertEquals(epochOf(2026, 2, 28), subNextEpoch(anchor, SubCycle.MONTHLY, epochOf(2026, 1, 31)))
  }

  @Test
  fun monthlyEstimateNormalisesCycles() {
    fun sub(cents: Int, cycle: SubCycle) = Subscription(
      id = "x",
      name = "测试",
      amountCents = cents,
      cycle = cycle,
      anchorEpochMillis = epochOf(2026, 1, 1),
      nextEpochMillis = epochOf(2026, 1, 1),
      walletId = "w1",
    )
    assertEquals(2500, subMonthlyCents(sub(2500, SubCycle.MONTHLY)))
    assertEquals(6500, subMonthlyCents(sub(1500, SubCycle.WEEKLY)))
    assertEquals(1000, subMonthlyCents(sub(3000, SubCycle.QUARTERLY)))
    assertEquals(1650, subMonthlyCents(sub(19800, SubCycle.YEARLY)))
  }

  @Test
  fun dueSubscriptionRecordsOnceAndAdvances() {
    val sub = Subscription(
      id = "s1",
      name = "视频会员",
      amountCents = 2500,
      cycle = SubCycle.MONTHLY,
      anchorEpochMillis = epochOf(2026, 1, 15),
      nextEpochMillis = epochOf(2026, 1, 15),
      walletId = "w1",
      category = "娱乐",
    )
    Ledger.subscriptions.add(sub)
    val now = epochOf(2026, 1, 16) + 9 * 60 * 60 * 1000L

    val first = Ledger.settleDueSubscriptions(now)
    assertEquals(1, first.size)
    val tx = first.single()
    assertEquals("视频会员", tx.merchant)
    assertEquals(2500, tx.amountCents)
    assertEquals("娱乐", tx.category)
    assertEquals(Tag.AUTO, tx.tag)
    assertEquals(TxKind.EXPENSE, tx.kind)
    assertEquals("w1", tx.walletId)
    assertEquals("自动续费", tx.source)
    // 记账时间落在扣费日当天零点，而不是结算的那一刻。
    assertEquals(epochOf(2026, 1, 15), tx.epochMillis)
    assertEquals(epochOf(2026, 2, 15), Ledger.subscriptions.single().nextEpochMillis)

    // 同一天再结算一次：不重复记，下次扣费日也不动。
    val again = Ledger.settleDueSubscriptions(now)
    assertTrue(again.isEmpty())
    assertEquals(epochOf(2026, 2, 15), Ledger.subscriptions.single().nextEpochMillis)
  }

  @Test
  fun alreadyBookedChargeIsNotDuplicated() {
    // 现实里微信已经推过通知并自动记下了这笔 25 元，订阅结算时不应该再记一次。
    Ledger.txs.add(
      Tx(
        id = "auto-1",
        merchant = "微信支付",
        amountCents = 2500,
        category = "其他",
        tag = Tag.AUTO,
        epochMillis = epochOf(2026, 1, 15) + 8 * 60 * 60 * 1000L,
        walletId = "w1",
        kind = TxKind.EXPENSE,
      ),
    )
    Ledger.subscriptions.add(
      Subscription(
        id = "s1",
        name = "视频会员",
        amountCents = 2500,
        cycle = SubCycle.MONTHLY,
        anchorEpochMillis = epochOf(2026, 1, 15),
        nextEpochMillis = epochOf(2026, 1, 15),
        walletId = "w1",
      ),
    )

    val out = Ledger.settleDueSubscriptions(epochOf(2026, 1, 16))
    assertTrue(out.isEmpty())
    assertEquals(1, Ledger.txs.size)
    // 排期照常顺延。
    assertEquals(epochOf(2026, 2, 15), Ledger.subscriptions.single().nextEpochMillis)
  }

  @Test
  fun missedCyclesAreBackfilled() {
    Ledger.subscriptions.add(
      Subscription(
        id = "s1",
        name = "云盘",
        amountCents = 1200,
        cycle = SubCycle.MONTHLY,
        anchorEpochMillis = epochOf(2026, 1, 15),
        nextEpochMillis = epochOf(2026, 1, 15),
        walletId = "w1",
      ),
    )
    val out = Ledger.settleDueSubscriptions(epochOf(2026, 3, 20))
    assertEquals(
      listOf(epochOf(2026, 1, 15), epochOf(2026, 2, 15), epochOf(2026, 3, 15)),
      out.map { it.epochMillis }.sorted(),
    )
    assertEquals(epochOf(2026, 4, 15), Ledger.subscriptions.single().nextEpochMillis)
    // 账本按时间倒序：最新的一笔在最前面。
    assertEquals(epochOf(2026, 3, 15), Ledger.txs.first().epochMillis)
  }

  @Test
  fun disabledSubscriptionIsNotSettled() {
    Ledger.subscriptions.add(
      Subscription(
        id = "s1",
        name = "会员",
        amountCents = 1800,
        cycle = SubCycle.MONTHLY,
        anchorEpochMillis = epochOf(2026, 1, 15),
        nextEpochMillis = epochOf(2026, 1, 15),
        walletId = "w1",
        enabled = false,
      ),
    )
    val out = Ledger.settleDueSubscriptions(epochOf(2026, 3, 20))
    assertTrue(out.isEmpty())
    assertTrue(Ledger.txs.isEmpty())
    assertEquals(epochOf(2026, 1, 15), Ledger.subscriptions.single().nextEpochMillis)
  }

  @Test
  fun reEnablingDoesNotBackfillDisabledPeriod() {
    val today = localMidnight()
    val past = today - 40L * 86_400_000L
    Ledger.subscriptions.add(
      Subscription(
        id = "s1",
        name = "会员",
        amountCents = 1800,
        cycle = SubCycle.MONTHLY,
        anchorEpochMillis = past,
        nextEpochMillis = past,
        walletId = "w1",
        enabled = false,
      ),
    )
    assertTrue(Ledger.setSubscriptionEnabled("s1", true))
    val sub = Ledger.subscriptions.single()
    assertTrue(sub.enabled)
    assertTrue(sub.nextEpochMillis > today)
    assertTrue(Ledger.settleDueSubscriptions().isEmpty())
  }

  @Test
  fun saveSubscriptionKeepsScheduleWhenOnlyAmountChanges() {
    val anchor = localDateMidnight(LocalDate.now().plusDays(5))
    val created = Ledger.saveSubscription(
      id = null,
      name = "视频会员",
      amountCents = 2500,
      cycle = SubCycle.MONTHLY,
      anchorEpochMillis = anchor,
      walletId = "w1",
      category = "娱乐",
      note = "",
    )
    assertNotNull(created)
    assertEquals(anchor, created!!.nextEpochMillis)

    val updated = Ledger.saveSubscription(
      id = created.id,
      name = "视频会员",
      amountCents = 3000,
      cycle = SubCycle.MONTHLY,
      anchorEpochMillis = created.anchorEpochMillis,
      walletId = "w1",
      category = "娱乐",
      note = "",
    )!!
    assertEquals(3000, updated.amountCents)
    assertEquals(anchor, updated.nextEpochMillis)
    assertEquals(1, Ledger.subscriptions.size)

    // 改扣费日：按新日期重新排期。
    val moved = Ledger.saveSubscription(
      id = created.id,
      name = "视频会员",
      amountCents = 3000,
      cycle = SubCycle.MONTHLY,
      anchorEpochMillis = localDateMidnight(LocalDate.now().plusDays(10)),
      walletId = "w1",
      category = "娱乐",
      note = "",
    )!!
    assertEquals(localDateMidnight(LocalDate.now().plusDays(10)), moved.nextEpochMillis)

    // 非法输入不落库。
    assertNull(
      Ledger.saveSubscription(
        id = null,
        name = "  ",
        amountCents = 100,
        cycle = SubCycle.MONTHLY,
        anchorEpochMillis = anchor,
        walletId = "w1",
        category = "娱乐",
        note = "",
      ),
    )
    assertEquals(1, Ledger.subscriptions.size)

    Ledger.deleteSubscription(created.id)
    assertTrue(Ledger.subscriptions.isEmpty())
  }

  private fun localDateMidnight(date: LocalDate): Long =
    date.atStartOfDay(zone).toInstant().toEpochMilli()
}
