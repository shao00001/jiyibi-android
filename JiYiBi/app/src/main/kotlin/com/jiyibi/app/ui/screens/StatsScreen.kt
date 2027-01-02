package com.jiyibi.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jiyibi.app.ui.Categories
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.PayChannels
import com.jiyibi.app.ui.Tag
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.components.RollingAmount
import com.jiyibi.app.ui.components.pressScale
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.theme.Ds
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** 统计页的查看范围：默认整月，也可以在小日历里选中某一天查看当日收支。 */
@Stable
class StatsDateState(
  monthOffset: Int = 0,
  selectedDay: LocalDate? = null,
) {
  var monthOffset by mutableIntStateOf(monthOffset)
    private set
  var selectedDay by mutableStateOf(selectedDay)
    private set

  fun month(today: LocalDate): YearMonth = YearMonth.from(today).plusMonths(monthOffset.toLong())

  fun canGoNext(today: LocalDate): Boolean {
    val day = selectedDay
    return if (day != null) day.isBefore(today) else monthOffset < 0
  }

  fun showPrev(today: LocalDate) {
    val day = selectedDay
    if (day != null) selectDay(day.minusDays(1), today) else monthOffset -= 1
  }

  fun showNext(today: LocalDate) {
    val day = selectedDay
    if (day != null) {
      if (day.isBefore(today)) selectDay(day.plusDays(1), today)
    } else if (monthOffset < 0) {
      monthOffset += 1
    }
  }

  fun selectDay(date: LocalDate, today: LocalDate) {
    val target = if (date.isAfter(today)) today else date
    selectedDay = target
    monthOffset = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(target)).toInt()
  }

  fun selectMonth(offset: Int) {
    selectedDay = null
    monthOffset = offset.coerceAtMost(0)
  }
}

/**
 * 统计页：支出视角沿用原来的分类 / 7 天 / 常付款方；
 * 收入视角（收款账本模式下默认）看净收入、收入构成、渠道、Top 客户与近 7 天收款。
 * 两个视角共用同一份日期范围（整月或小日历里选中的某一天）。
 */
@Composable
fun StatsScreen(
  txs: List<Tx>,
  onManageRules: () -> Unit,
  dateState: StatsDateState = remember { StatsDateState() },
  calendarOpen: Boolean = false,
  onToggleCalendar: () -> Unit = {},
) {
  val today = rememberToday()
  val month = dateState.month(today)
  val selectedDay = dateState.selectedDay
  // 支出 / 收入视角：收款账本模式下默认看收入，否则默认看支出；手动切换过就一直记住。
  var incomeView by rememberSaveable { mutableStateOf(Ledger.receiptMode) }
  val monthTxs = if (selectedDay != null) {
    txs.filter { localDate(it.epochMillis) == selectedDay }
  } else {
    txs.filter { YearMonth.from(localDate(it.epochMillis)) == month }
  }
  val prevTxs = if (selectedDay != null) {
    txs.filter { localDate(it.epochMillis) == selectedDay.minusDays(1) }
  } else {
    txs.filter { YearMonth.from(localDate(it.epochMillis)) == month.minusMonths(1) }
  }
  val monthExpenseTxs = monthTxs.filter { it.countsAsExpense }
  val prevExpenseTxs = prevTxs.filter { it.countsAsExpense }
  val total = monthExpenseTxs.sumOf { it.amountCents }
  val prevTotal = prevExpenseTxs.sumOf { it.amountCents }
  val income = monthTxs.filter { it.countsAsIncome }.sumOf { it.amountCents }
  val net = income - total
  val autoPct = if (monthExpenseTxs.isNotEmpty()) (monthExpenseTxs.count { it.tag == Tag.AUTO } * 100f / monthExpenseTxs.size).roundToInt() else 0

  val trend = when {
    monthExpenseTxs.isEmpty() && prevExpenseTxs.isEmpty() -> ""
    prevTotal == 0 -> if (selectedDay != null) "前一天没有记录" else "上月没有记录"
    else -> {
      val d = ((total - prevTotal) * 100f / prevTotal).roundToInt()
      val ref = if (selectedDay != null) "前一天" else "上月"
      if (d >= 0) "比${ref}多 $d%" else "比${ref}少 ${-d}%"
    }
  }
  val caption = listOfNotNull(
    trend.takeIf { it.isNotEmpty() },
    if (monthExpenseTxs.isNotEmpty()) "$autoPct% 自动入账" else null,
  ).joinToString(" · ").ifEmpty { if (selectedDay != null) "这一天还没有记账" else "这个月还没有记账" }

  val byCategory = monthExpenseTxs.groupBy { it.category }
    .map { (cat, list) -> cat to list.sumOf { it.amountCents } }
    .sortedByDescending { it.second }
  val top = byCategory.firstOrNull()
  val merchants = monthExpenseTxs.groupBy { it.merchant }
    .map { (name, list) -> Triple(name, list.size, list.sumOf { it.amountCents }) }
    .sortedByDescending { it.third }
    .take(3)

  // last 7 days (always relative to today, independent of selected month)
  val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
  val daySums = days.map { d -> txs.filter { it.countsAsExpense && localDate(it.epochMillis) == d }.sumOf { it.amountCents } }
  val maxDay = daySums.maxOrNull() ?: 0
  val total7 = daySums.sum()

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 150.dp),
  ) {
    DsTopBar(trailing = {
      val pillShape = RoundedCornerShape(100.dp)
      val canGoNext = dateState.canGoNext(today)
      val activeTint = calendarOpen || selectedDay != null
      val pillBg by animateColorAsState(
        targetValue = if (calendarOpen) Color.White.copy(alpha = 0.92f) else Ds.pillFill.copy(alpha = 0.82f),
        animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
        label = "monthPillBg",
      )
      val pillBorderColor by animateColorAsState(
        targetValue = if (calendarOpen) Ds.primary.copy(alpha = 0.5f) else Ds.pillBorder,
        animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
        label = "monthPillBorder",
      )
      val caretRotation by animateFloatAsState(
        targetValue = if (calendarOpen) 270f else 90f,
        animationSpec = tween(DsMotion.MEDIUM_MS, easing = DsMotion.Emphasized),
        label = "monthCaret",
      )
      Row(
        modifier = Modifier
          .height(32.dp)
          .clip(pillShape)
          .background(pillBg)
          .border(1.dp, pillBorderColor, pillShape),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier = Modifier.size(32.dp, 32.dp).clickable { dateState.showPrev(today) },
          contentAlignment = Alignment.Center,
        ) {
          DsIcon(DsIconKind.ChevronLeft, Ds.inkMuted, Modifier.size(11.dp), strokeWidth = 2.0.dp)
        }
        val labelInteraction = remember { MutableInteractionSource() }
        Row(
          modifier = Modifier
            .pressScale(labelInteraction, 0.96f)
            .clip(pillShape)
            .clickable(interactionSource = labelInteraction, indication = null) { onToggleCalendar() }
            .padding(start = 2.dp, end = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (selectedDay != null) "${selectedDay.monthValue} 月 ${selectedDay.dayOfMonth} 日" else "${month.year} 年 ${month.monthValue} 月",
            style = Ds.micro,
            color = if (selectedDay != null) Ds.primary else Ds.ink,
            maxLines = 1,
          )
          Spacer(Modifier.width(3.dp))
          DsIcon(
            DsIconKind.ChevronRight,
            tint = if (activeTint) Ds.primary else Ds.inkSoft,
            modifier = Modifier
              .size(8.dp)
              .graphicsLayer { rotationZ = caretRotation },
            strokeWidth = 2.2.dp,
          )
        }
        Box(
          modifier = Modifier
            .size(32.dp, 32.dp)
            .clickable(enabled = canGoNext) { dateState.showNext(today) },
          contentAlignment = Alignment.Center,
        ) {
          DsIcon(
            DsIconKind.ChevronRight,
            if (canGoNext) Ds.inkMuted else Ds.inkSoft.copy(alpha = 0.35f),
            Modifier.size(11.dp),
            strokeWidth = 2.0.dp,
          )
        }
      }
    })

    // 收支视角切换：放在日期胶囊下面、大数字上面，两个视角共用同一份日期范围。
    StatsViewToggle(
      income = incomeView,
      onSelect = { incomeView = it },
      modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
    )

    if (incomeView) {
      IncomeStats(
        txs = txs,
        rangeTxs = monthTxs,
        prevRangeTxs = prevTxs,
        selectedDay = selectedDay,
        month = month,
        today = today,
      )
    } else {
      // ---------- 支出视角：保持原有统计口径与界面 ----------
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          text = if (selectedDay != null) "${selectedDay.monthValue} 月 ${selectedDay.dayOfMonth} 日支出" else "${month.monthValue} 月支出",
          style = Ds.eyebrow,
          color = Ds.inkMuted,
        )
        Spacer(Modifier.height(8.dp))
        RollingAmount(text = "¥${yuan(total)}", style = Ds.display, color = Ds.headlineNavy)
        Spacer(Modifier.height(8.dp))
        Text(
          text = "收入 ¥${yuan(income)} · 结余 ${if (net < 0) "-¥" else "+¥"}${yuan(kotlin.math.abs(net))}",
          style = Ds.caption,
          color = if (net < 0) Ds.danger else Ds.inkMuted,
        )
        Spacer(Modifier.height(4.dp))
        Text(text = caption, style = Ds.small, color = Ds.inkSoft)
      }

      SurfaceCard(
        Modifier
          .padding(horizontal = 24.dp)
          .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f)),
      ) {
        if (byCategory.isEmpty()) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(text = if (selectedDay != null) "这一天还没有消费" else "这个月还没有消费", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "记一笔后这里会自动生成分类占比",
              style = Ds.small,
              color = Ds.inkSoft,
              textAlign = TextAlign.Center,
            )
          }
        } else {
          Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            DonutChart(
              segments = byCategory.map { (cat, cents) -> (cents / total.toFloat()) to Ds.categoryColor(cat) },
              modifier = Modifier.size(176.dp),
            ) {
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                  text = "${((top!!.second * 100f) / total).roundToInt()}%",
                  style = Ds.displayMid,
                  color = Ds.headlineNavy,
                )
                Text(text = "${Categories.short(top.first)}占大头", style = Ds.micro, color = Ds.inkSoft)
              }
            }
            Spacer(Modifier.height(18.dp))
            byCategory.forEach { (cat, cents) ->
              val pct = ((cents * 100f) / total).roundToInt()
              LegendRow(Ds.categoryColor(cat), cat, "¥${yuan(cents)} · $pct%")
            }
          }
        }
      }

      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "最近 7 天", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "日均 ¥${yuan((total7 / 7.0).roundToInt())}", style = Ds.small, color = Ds.inkSoft)
          }
          Spacer(Modifier.height(18.dp))
          if (maxDay == 0) {
            Text(
              text = "最近 7 天还没有消费记录",
              style = Ds.small,
              color = Ds.inkSoft,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
            )
          } else {
            SevenDayBars(days = days, sums = daySums, maxSum = maxDay, barColor = Ds.trackBar)
          }
        }
      }

      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "常付款方", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(
              text = "管理",
              style = Ds.small,
              color = Ds.primary,
              modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onManageRules() }.padding(4.dp),
            )
          }
          if (merchants.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
              text = if (selectedDay != null) "这一天还没有付款方记录" else "这个月还没有付款方记录",
              style = Ds.small,
              color = Ds.inkSoft,
              modifier = Modifier.padding(vertical = 6.dp),
            )
          } else {
            Spacer(Modifier.height(4.dp))
            merchants.forEachIndexed { i, (name, count, cents) ->
              RankRow("${i + 1}", name, "$count 次", "¥${yuan(cents)}", topLine = i > 0)
            }
          }
        }
      }
    }

    // ---------- 统计增强：时间范围切换 / 区间汇总 / 近 6 个月趋势 / 分类排行 / 预算执行 ----------
    StatsInsights(
      txs = txs,
      today = today,
      month = month,
      income = incomeView,
      showBudget = !incomeView,
      onPickMonth = { ym ->
        val offset = ChronoUnit.MONTHS.between(YearMonth.from(today), ym).toInt().coerceAtMost(0)
        dateState.selectMonth(offset)
      },
    )

    Text(
      text = "数据来自本地账本，不上传",
      style = Ds.micro,
      color = Ds.inkSoft,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
    )
  }
}

/**
 * 收入视角：和支出视角共用 dateState 的月份 / 选中日范围。
 * - 大数字是区间净收入（Σ 收入行金额，退款负值自然扣减）；
 * - 笔数 / 客单价 / 分类构成 / 渠道构成 / Top 客户 / 近 7 天收款都只按「正收入」算（金额 > 0 且非退款），
 *   这样构成占比的分母（毛收入）彼此一致，退款冲减单独在标题下方的说明行里标出来。
 */
@Composable
private fun IncomeStats(
  txs: List<Tx>,
  rangeTxs: List<Tx>,
  prevRangeTxs: List<Tx>,
  selectedDay: LocalDate?,
  month: YearMonth,
  today: LocalDate,
) {
  val rangeText = if (selectedDay != null) "这一天" else "这个月"

  // ---------- 区间收入 ----------
  val incomeTxs = rangeTxs.filter { it.kind == TxKind.INCOME }
  val prevIncomeTxs = prevRangeTxs.filter { it.kind == TxKind.INCOME }
  // 净收入：只求和，退款行金额为负自然扣减。
  val netIncome = incomeTxs.sumOf { it.amountCents }
  val prevNetIncome = prevIncomeTxs.sumOf { it.amountCents }
  val refundOut = incomeTxs.filter { it.amountCents < 0 }.sumOf { -it.amountCents }
  // 正收入：真实收到的钱（不含退款冲减）。
  val paidTxs = incomeTxs.filter { it.amountCents > 0 && !it.isRefund }
  val grossIncome = paidTxs.sumOf { it.amountCents }
  val orders = paidTxs.size
  val avgTicket = if (orders > 0) (netIncome.toDouble() / orders).roundToInt() else 0

  val rangeTrend = when {
    incomeTxs.isEmpty() && prevIncomeTxs.isEmpty() -> ""
    prevNetIncome <= 0 -> if (selectedDay != null) "前一天没有收入" else "上月没有收入"
    else -> {
      val d = ((netIncome - prevNetIncome) * 100f / prevNetIncome).roundToInt()
      val ref = if (selectedDay != null) "前一天" else "上月"
      if (d >= 0) "比${ref}多 $d%" else "比${ref}少 ${-d}%"
    }
  }
  val subline = when {
    orders > 0 -> "$orders 笔 · 客单价 ¥${yuan(avgTicket)}"
    incomeTxs.isNotEmpty() -> "只有退款冲减，还没有新收入"
    else -> "还没有收款记录"
  }
  val caption = listOfNotNull(
    rangeTrend.takeIf { it.isNotEmpty() },
    if (refundOut > 0) "已扣退款 ¥${yuan(refundOut)}" else null,
  ).joinToString(" · ")

  // ---------- 收入构成：按收入类型（category）汇总正收入 ----------
  val byCategory = paidTxs.groupBy { it.category }
    .map { (cat, list) -> cat to list.sumOf { it.amountCents } }
    .filter { it.second > 0 }
    .sortedByDescending { it.second }

  // ---------- 渠道构成：微信 / 支付宝 / 银行卡 / 现金 / 其他 ----------
  val byChannel = paidTxs.groupBy { channelBucket(it.channel) }
    .map { (ch, list) -> ch to list.sumOf { it.amountCents } }
    .filter { it.second > 0 }
    .sortedByDescending { it.second }

  // ---------- Top 客户：payer → peer → merchant，全空的不算 ----------
  val topCustomers = paidTxs
    .map { tx -> tx to tx.payer.trim().ifEmpty { tx.peer.trim() }.ifEmpty { tx.merchant.trim() } }
    .filter { it.second.isNotEmpty() }
    .groupBy({ it.second }, { it.first })
    .map { (name, list) -> Triple(name, list.size, list.sumOf { it.amountCents }) }
    .sortedByDescending { it.third }
    .take(3)

  // ---------- 近 7 天收款：始终以今天为终点，与选中范围无关（和支出视角一致） ----------
  val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
  val daySums = days.map { d ->
    txs.filter { it.kind == TxKind.INCOME && it.amountCents > 0 && !it.isRefund && localDate(it.epochMillis) == d }
      .sumOf { it.amountCents }
  }
  val maxDay = daySums.maxOrNull() ?: 0
  val total7 = daySums.sum()

  Column(
    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text(
      text = if (selectedDay != null) "${selectedDay.monthValue} 月 ${selectedDay.dayOfMonth} 日收入" else "${month.monthValue} 月收入",
      style = Ds.eyebrow,
      color = Ds.inkMuted,
    )
    Spacer(Modifier.height(8.dp))
    RollingAmount(
      text = signedYuan(netIncome),
      style = Ds.display,
      color = if (netIncome < 0) Ds.danger else Ds.headlineNavy,
    )
    Spacer(Modifier.height(8.dp))
    Text(text = subline, style = Ds.caption, color = Ds.inkMuted)
    if (caption.isNotEmpty()) {
      Spacer(Modifier.height(4.dp))
      Text(text = caption, style = Ds.small, color = Ds.inkSoft)
    }
  }

  if (incomeTxs.isEmpty()) {
    // 区间内一条收入都没有：只保留一个空态卡片，视角切换按钮在上面照常可用。
    SurfaceCard(Modifier.padding(horizontal = 24.dp)) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(text = "${rangeText}还没有收入", style = Ds.bodyStrong, color = Ds.ink)
        Spacer(Modifier.height(4.dp))
        Text(
          text = "记一笔收入后这里会自动汇总分类、渠道和常客",
          style = Ds.small,
          color = Ds.inkSoft,
          textAlign = TextAlign.Center,
        )
      }
    }
  } else {
    // 收入构成：复用支出视角的环图 + 占比列表
    SurfaceCard(Modifier.padding(horizontal = 24.dp)) {
      if (byCategory.isEmpty()) {
        // 只有退款冲减行、还没有正收入
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 34.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(text = "${rangeText}只有退款，还没有正收入", style = Ds.bodyStrong, color = Ds.ink)
          Spacer(Modifier.height(4.dp))
          Text(
            text = "新的收款到账后这里会自动生成收入构成",
            style = Ds.small,
            color = Ds.inkSoft,
            textAlign = TextAlign.Center,
          )
        }
      } else {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = "收入构成", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "共 ¥${yuan(grossIncome)}", style = Ds.small, color = Ds.inkSoft)
          }
          Spacer(Modifier.height(16.dp))
          DonutChart(
            segments = byCategory.mapIndexed { i, (_, cents) -> (cents / grossIncome.toFloat()) to incomeChartColor(i) },
            modifier = Modifier.size(176.dp),
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              // 这里 byCategory 一定非空（上面的 else 分支），直接取第一名做环心。
              val first = byCategory.first()
              Text(
                text = "${((first.second * 100f) / grossIncome).roundToInt()}%",
                style = Ds.displayMid,
                color = Ds.headlineNavy,
              )
              Text(text = "${Categories.short(first.first)}占大头", style = Ds.micro, color = Ds.inkSoft)
            }
          }
          Spacer(Modifier.height(18.dp))
          byCategory.forEachIndexed { i, (cat, cents) ->
            val pct = ((cents * 100f) / grossIncome).roundToInt()
            LegendRow(incomeChartColor(i), Categories.short(cat), "¥${yuan(cents)} · $pct%")
          }
        }
      }
    }

    // 渠道构成
    if (byChannel.isNotEmpty()) {
      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "渠道构成", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "按到账渠道", style = Ds.small, color = Ds.inkSoft)
          }
          Spacer(Modifier.height(10.dp))
          byChannel.forEach { (channel, cents) ->
            val pct = ((cents * 100f) / grossIncome).roundToInt()
            LegendRow(
              color = walletKindColor(PayChannels.kindOf(channel)),
              name = channel,
              value = "¥${yuan(cents)} · $pct%",
            )
          }
        }
      }
    }

    // Top 客户：一个名字都拿不到时整块不显示
    if (topCustomers.isNotEmpty()) {
      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "Top 客户", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "按收款金额", style = Ds.small, color = Ds.inkSoft)
          }
          Spacer(Modifier.height(4.dp))
          topCustomers.forEachIndexed { i, (name, count, cents) ->
            RankRow("${i + 1}", name, "$count 次", "¥${yuan(cents)}", topLine = i > 0)
          }
        }
      }
    }

    // 近 7 天收款：复用支出视角的 7 天柱状图，只换成收入口径与浅一档的柱色
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(text = "最近 7 天收款", style = Ds.captionStrong, color = Ds.ink)
          Spacer(Modifier.weight(1f))
          Text(text = "日均 ¥${yuan((total7 / 7.0).roundToInt())}", style = Ds.small, color = Ds.inkSoft)
        }
        Spacer(Modifier.height(18.dp))
        if (maxDay == 0) {
          Text(
            text = "最近 7 天还没有收款记录",
            style = Ds.small,
            color = Ds.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
          )
        } else {
          SevenDayBars(days = days, sums = daySums, maxSum = maxDay, barColor = Ds.chart3)
        }
      }
    }
  }
}

/** 支出 / 收入视角切换：小号胶囊分段控件，描边与顶部日期胶囊同一套玻璃样式。 */
@Composable
private fun StatsViewToggle(
  income: Boolean,
  onSelect: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(100.dp)
  Row(
    modifier = modifier
      .height(34.dp)
      .clip(shape)
      .background(Ds.pillFill.copy(alpha = 0.82f))
      .border(1.dp, Ds.pillBorder, shape)
      .padding(3.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    StatsViewTab("支出", selected = !income, onClick = { onSelect(false) })
    StatsViewTab("收入", selected = income, onClick = { onSelect(true) })
  }
}

@Composable
private fun StatsViewTab(label: String, selected: Boolean, onClick: () -> Unit) {
  val interaction = remember { MutableInteractionSource() }
  val shape = RoundedCornerShape(100.dp)
  val bg by animateColorAsState(
    targetValue = if (selected) Color.White else Color.Transparent,
    animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
    label = "statsViewTabBg",
  )
  val borderColor by animateColorAsState(
    targetValue = if (selected) Ds.primary.copy(alpha = 0.28f) else Color.Transparent,
    animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
    label = "statsViewTabBorder",
  )
  val fg by animateColorAsState(
    targetValue = if (selected) Ds.primary else Ds.inkMuted,
    animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
    label = "statsViewTabFg",
  )
  Box(
    modifier = Modifier
      .pressScale(interaction, 0.96f)
      .width(56.dp)
      .height(28.dp)
      .clip(shape)
      .background(bg)
      .border(1.dp, borderColor, shape)
      .clickable(interactionSource = interaction, indication = null) { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Text(text = label, style = Ds.chip, color = fg, maxLines = 1)
  }
}

/** 带符号金额：负数显示 -¥1.00、正数显示 ¥1.00，不出现 "+-¥" 这类拼接。 */
private fun signedYuan(cents: Int): String = (if (cents < 0) "-¥" else "¥") + yuan(cents)

/**
 * 收入分类的环图配色：收入类型没有在 Ds.categoryColor 里单独配色（经营收款 / AA 代收 等会全落到同一档），
 * 这里按金额排名轮换同一组蓝色阶梯，保证相邻扇区彼此分得开。
 */
private val IncomeChartColors = listOf(
  Ds.chart1, Ds.chart3, Ds.chart2, Ds.chart6, Ds.chart7, Ds.chart4, Ds.chart8, Ds.chart5, Ds.chart9,
)

private fun incomeChartColor(rank: Int): Color = IncomeChartColors[rank % IncomeChartColors.size]

/** 渠道归类：把零散写法统一到 微信 / 支付宝 / 银行卡 / 现金 / 其他 五类。 */
private fun channelBucket(channel: String): String = when {
  channel.contains("微信") -> "微信"
  channel.contains("支付宝") -> "支付宝"
  channel.contains("银行") -> "银行卡"
  channel.contains("现金") -> "现金"
  else -> "其他"
}

@Composable
private fun DonutChart(
  segments: List<Pair<Float, Color>>,
  modifier: Modifier = Modifier,
  center: @Composable () -> Unit,
) {
  val reveal = remember { Animatable(0f) }
  LaunchedEffect(segments) {
    reveal.snapTo(0f)
    reveal.animateTo(1f, tween(640, easing = DsMotion.Emphasized))
  }
  Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxSize()) {
      val stroke = 20.dp.toPx()
      val inset = stroke / 2f
      val arcSize = Size(size.width - stroke, size.height - stroke)
      var start = -90f
      segments.forEach { (fraction, color) ->
        val sweep = fraction * 360f
        drawArc(
          color = color,
          startAngle = start + 1.5f,
          sweepAngle = (sweep - 3f).coerceAtLeast(0f) * reveal.value,
          useCenter = false,
          topLeft = Offset(inset, inset),
          size = arcSize,
          style = Stroke(width = stroke, cap = StrokeCap.Butt),
        )
        start += sweep
      }
    }
    Box(Modifier.graphicsLayer { alpha = reveal.value }) { center() }
  }
}

@Composable
private fun LegendRow(color: Color, name: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(8.dp).clip(RoundedCornerShape(100.dp)).background(color))
    Spacer(Modifier.width(9.dp))
    Text(text = name, style = Ds.caption, color = Ds.inkMuted)
    Spacer(Modifier.weight(1f))
    Text(text = value, style = Ds.captionStrong, color = Ds.inkStrong)
  }
}

@Composable
private fun RankRow(rank: String, name: String, count: String, amount: String, topLine: Boolean) {
  Column {
    if (topLine) Hairline()
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = rank, style = Ds.micro, color = Ds.inkSoft, modifier = Modifier.width(20.dp))
      Text(text = name, style = Ds.bodyStrong, color = Ds.ink, modifier = Modifier.weight(1f))
      Text(text = count, style = Ds.small, color = Ds.inkSoft, modifier = Modifier.padding(end = 14.dp))
      Text(text = amount, style = Ds.bodyStrong, color = Ds.inkStrong)
    }
  }
}

// ---------- 统计增强：区间汇总 / 近 6 个月趋势 / 分类排行 / 预算执行 ----------

/** 新增统计模块的时间范围：始终以「今天」为终点，与页面顶部的月份导航互不影响。 */
private enum class StatsRange(val label: String) {
  MONTH("本月"),
  RECENT3("近 3 月"),
  RECENT6("近 6 月"),
  YEAR("本年"),
}

private fun StatsRange.startDate(today: LocalDate): LocalDate = when (this) {
  StatsRange.MONTH -> today.withDayOfMonth(1)
  StatsRange.RECENT3 -> today.withDayOfMonth(1).minusMonths(2)
  StatsRange.RECENT6 -> today.withDayOfMonth(1).minusMonths(5)
  StatsRange.YEAR -> today.withDayOfYear(1)
}

/**
 * 统计页增强区：两个视角共用，沿用页面口径（支出 countsAsExpense / 收入 countsAsIncome），
 * 并额外跳过待确认流水（tag == PENDING，尚未确认的入账不算进趋势与预算）。
 */
@Composable
private fun StatsInsights(
  txs: List<Tx>,
  today: LocalDate,
  month: YearMonth,
  income: Boolean,
  showBudget: Boolean,
  onPickMonth: (YearMonth) -> Unit,
) {
  var rangeIdx by rememberSaveable { mutableIntStateOf(0) }
  val range = StatsRange.entries[rangeIdx.coerceIn(0, StatsRange.entries.lastIndex)]
  val start = range.startDate(today)
  val spanDays = (ChronoUnit.DAYS.between(start, today) + 1).toInt().coerceAtLeast(1)
  val spanText = if (start.year == today.year) {
    "${start.monthValue} 月 ${start.dayOfMonth} 日 – ${today.monthValue} 月 ${today.dayOfMonth} 日"
  } else {
    "${start.year} 年 ${start.monthValue} 月 ${start.dayOfMonth} 日 – ${today.year} 年 ${today.monthValue} 月 ${today.dayOfMonth} 日"
  }

  // 只取区间内、已确认（非待确认）的流水
  val rangeTxs = txs.filter {
    val d = localDate(it.epochMillis)
    !d.isBefore(start) && !d.isAfter(today) && it.tag != Tag.PENDING
  }
  val rangeExpense = rangeTxs.filter { it.countsAsExpense }.sumOf { it.amountCents }
  val rangeIncome = rangeTxs.filter { it.countsAsIncome }.sumOf { it.amountCents }
  val rangeNet = rangeIncome - rangeExpense
  val rangeDaily = (rangeExpense.toDouble() / spanDays).roundToInt()

  // 分类排行：支出视角排支出分类，收入视角排收入分类；只排金额为正的分类，退款冲减不参与排行
  val rankRows = rangeTxs
    .filter { if (income) it.countsAsIncome else it.countsAsExpense }
    .groupBy { it.category }
    .map { (cat, list) -> Triple(cat, list.size, list.sumOf { it.amountCents }) }
    .filter { it.third > 0 }
    .sortedByDescending { it.third }
  val rankTotal = rankRows.sumOf { it.third }
  val rankTop = rankRows.take(6)

  Column(modifier = Modifier.fillMaxWidth()) {
    // (5) 时间范围切换：本月 / 近 3 月 / 近 6 月 / 本年
    StatsRangeToggle(
      selected = range,
      onSelect = { rangeIdx = it.ordinal },
      modifier = Modifier.padding(horizontal = 24.dp).padding(top = 8.dp),
    )

    // (3) 区间汇总
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(text = "收支汇总", style = Ds.captionStrong, color = Ds.ink)
          Spacer(Modifier.weight(1f))
          Text(text = range.label, style = Ds.small, color = Ds.inkSoft)
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          StatTile("支出", "¥${yuan(rangeExpense)}", Ds.inkStrong, Modifier.weight(1f))
          StatTile("收入", "¥${yuan(rangeIncome)}", Ds.primary, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          StatTile(
            "结余",
            (if (rangeNet < 0) "-¥" else "+¥") + yuan(rangeNet),
            if (rangeNet < 0) Ds.danger else Ds.headlineNavy,
            Modifier.weight(1f),
          )
          StatTile("日均支出", "¥${yuan(rangeDaily)}", Ds.inkStrong, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
          text = "$spanText · 共 $spanDays 天",
          style = Ds.micro,
          color = Ds.inkSoft,
        )
      }
    }

    // (1) 近 6 个月收支趋势（收入 / 支出双柱）
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(text = "近 6 个月收支", style = Ds.captionStrong, color = Ds.ink)
          Spacer(Modifier.weight(1f))
          TrendLegend(Ds.primary, "支出")
          Spacer(Modifier.width(10.dp))
          TrendLegend(Ds.chart3, "收入")
        }
        Spacer(Modifier.height(16.dp))
        SixMonthBars(txs = txs, today = today, currentMonth = month, onPickMonth = onPickMonth)
        Spacer(Modifier.height(10.dp))
        Text(
          text = "点月份可切到该月",
          style = Ds.micro,
          color = Ds.inkSoft,
          modifier = Modifier.fillMaxWidth(),
          textAlign = TextAlign.Center,
        )
      }
    }

    // (2) 分类排行（金额 / 笔数 / 占比 / 进度条）
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = if (income) "收入分类排行" else "支出分类排行",
            style = Ds.captionStrong,
            color = Ds.ink,
          )
          Spacer(Modifier.weight(1f))
          Text(
            text = if (rankRows.isEmpty()) "按金额" else "共 ${rankRows.size} 类 · 按金额",
            style = Ds.small,
            color = Ds.inkSoft,
          )
        }
        Spacer(Modifier.height(4.dp))
        if (rankTop.isEmpty()) {
          Text(
            text = "${range.label}还没有${if (income) "收入" else "支出"}记录",
            style = Ds.small,
            color = Ds.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
          )
        } else {
          rankTop.forEachIndexed { i, item ->
            val cat = item.first
            val count = item.second
            val cents = item.third
            val fraction = if (rankTotal > 0) cents.toFloat() / rankTotal else 0f
            CategoryRankRow(
              rank = "${i + 1}",
              name = if (income) Categories.short(cat) else cat,
              count = count,
              cents = cents,
              pct = (fraction * 100f).roundToInt(),
              fraction = fraction,
              color = if (income) incomeChartColor(i) else Ds.categoryColor(cat),
              topLine = i > 0,
            )
          }
          if (rankRows.size > rankTop.size) {
            Spacer(Modifier.height(4.dp))
            Text(
              text = "其余 ${rankRows.size - rankTop.size} 类合计 ¥${yuan(rankTotal - rankTop.sumOf { it.third })}",
              style = Ds.micro,
              color = Ds.inkSoft,
            )
          }
        }
      }
    }

    // (4) 预算执行：只在支出视角显示（收入视角不涉及本月预算）
    if (showBudget) {
      BudgetExecutionCard(txs = txs, today = today)
    }
  }
}

@Composable
private fun StatsRangeToggle(
  selected: StatsRange,
  onSelect: (StatsRange) -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(100.dp)
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(shape)
      .background(Ds.pillFill.copy(alpha = 0.82f))
      .border(1.dp, Ds.pillBorder, shape)
      .padding(3.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    StatsRange.entries.forEach { r ->
      val active = r == selected
      val interaction = remember { MutableInteractionSource() }
      val bg by animateColorAsState(
        targetValue = if (active) Color.White else Color.Transparent,
        animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
        label = "rangeTabBg",
      )
      val borderColor by animateColorAsState(
        targetValue = if (active) Ds.primary.copy(alpha = 0.28f) else Color.Transparent,
        animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
        label = "rangeTabBorder",
      )
      val fg by animateColorAsState(
        targetValue = if (active) Ds.primary else Ds.inkMuted,
        animationSpec = tween(DsMotion.FAST_MS, easing = DsMotion.Emphasized),
        label = "rangeTabFg",
      )
      Box(
        modifier = Modifier
          .weight(1f)
          .height(30.dp)
          .pressScale(interaction, 0.96f)
          .clip(shape)
          .background(bg)
          .border(1.dp, borderColor, shape)
          .clickable(interactionSource = interaction, indication = null) { onSelect(r) },
        contentAlignment = Alignment.Center,
      ) {
        Text(text = r.label, style = Ds.chip, color = fg, maxLines = 1)
      }
    }
  }
}

@Composable
private fun StatTile(
  label: String,
  value: String,
  valueColor: Color,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 14.dp, vertical = 12.dp),
  ) {
    Text(text = label, style = Ds.micro, color = Ds.inkSoft)
    Spacer(Modifier.height(4.dp))
    Text(text = value, style = Ds.bodyStrong, color = valueColor, maxLines = 1)
  }
}

@Composable
private fun TrendLegend(color: Color, label: String) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(8.dp).clip(RoundedCornerShape(100.dp)).background(color))
    Spacer(Modifier.width(4.dp))
    Text(text = label, style = Ds.micro, color = Ds.inkSoft)
  }
}

/** 近 6 个月收入 / 支出双柱：横轴是月份，点某个月可把页面顶部的月份导航切过去。 */
@Composable
private fun SixMonthBars(
  txs: List<Tx>,
  today: LocalDate,
  currentMonth: YearMonth,
  onPickMonth: (YearMonth) -> Unit,
) {
  val months = (5 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
  val exp = IntArray(6)
  val inc = IntArray(6)
  txs.forEach { tx ->
    if (tx.tag == Tag.PENDING) return@forEach
    val isExp = tx.countsAsExpense
    val isInc = tx.countsAsIncome
    if (!isExp && !isInc) return@forEach
    val idx = months.indexOf(YearMonth.from(localDate(tx.epochMillis)))
    if (idx >= 0) {
      if (isExp) exp[idx] += tx.amountCents
      if (isInc) inc[idx] += tx.amountCents
    }
  }
  val maxVal = maxOf(exp.maxOrNull() ?: 0, inc.maxOrNull() ?: 0)
  if (maxVal <= 0) {
    Text(
      text = "近 6 个月还没有收支记录",
      style = Ds.small,
      color = Ds.inkSoft,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
    )
    return
  }
  val reveal = remember { Animatable(0f) }
  LaunchedEffect(exp.toList(), inc.toList()) {
    reveal.snapTo(0f)
    reveal.animateTo(1f, tween(620, easing = DsMotion.Emphasized))
  }
  val thisMonth = YearMonth.from(today)
  Row(
    modifier = Modifier.fillMaxWidth().height(132.dp),
    verticalAlignment = Alignment.Bottom,
  ) {
    months.forEachIndexed { i, m ->
      val selected = m == currentMonth
      val isThisMonth = m == thisMonth
      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
          .clip(RoundedCornerShape(12.dp))
          .clickable { onPickMonth(m) }
          .padding(bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
      ) {
        Row(
          verticalAlignment = Alignment.Bottom,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          val expH = if (exp[i] <= 0) 3f else (88f * exp[i] / maxVal).coerceAtLeast(6f) * reveal.value
          Box(
            Modifier
              .width(9.dp)
              .height(expH.dp)
              .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
              .background(
                when {
                  exp[i] <= 0 -> Ds.track
                  selected -> Ds.primary
                  else -> Ds.trackBar
                },
              ),
          )
          val incH = if (inc[i] <= 0) 3f else (88f * inc[i] / maxVal).coerceAtLeast(6f) * reveal.value
          Box(
            Modifier
              .width(9.dp)
              .height(incH.dp)
              .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
              .background(if (inc[i] <= 0) Ds.track else Ds.chart3),
          )
        }
        Spacer(Modifier.height(8.dp))
        Text(
          text = "${m.monthValue}月",
          style = Ds.micro,
          color = when {
            selected -> Ds.primary
            isThisMonth -> Ds.inkStrong
            else -> Ds.inkSoft
          },
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun CategoryRankRow(
  rank: String,
  name: String,
  count: Int,
  cents: Int,
  pct: Int,
  fraction: Float,
  color: Color,
  topLine: Boolean,
) {
  val fill by animateFloatAsState(
    targetValue = fraction.coerceIn(0f, 1f),
    animationSpec = tween(DsMotion.MEDIUM_MS, easing = DsMotion.Emphasized),
    label = "rankBar",
  )
  Column {
    if (topLine) Hairline()
    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = rank, style = Ds.micro, color = Ds.inkSoft, modifier = Modifier.width(20.dp))
      Text(text = name, style = Ds.bodyStrong, color = Ds.ink, modifier = Modifier.weight(1f), maxLines = 1)
      Text(text = "¥${yuan(cents)}", style = Ds.bodyStrong, color = Ds.inkStrong)
    }
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 20.dp, top = 6.dp, bottom = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier
          .weight(1f)
          .height(6.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.track),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(fill.coerceIn(0f, 1f))
            .fillMaxHeight()
            .clip(RoundedCornerShape(100.dp))
            .background(color),
        )
      }
      Spacer(Modifier.width(10.dp))
      Text(
        text = "$count 笔 · $pct%",
        style = Ds.small,
        color = Ds.inkSoft,
        modifier = Modifier.width(84.dp),
        textAlign = TextAlign.End,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun BudgetExecutionCard(txs: List<Tx>, today: LocalDate) {
  val budget = Ledger.budgetCents
  val thisMonth = YearMonth.from(today)
  val used = txs.filter {
    it.countsAsExpense && it.tag != Tag.PENDING &&
      YearMonth.from(localDate(it.epochMillis)) == thisMonth
  }.sumOf { it.amountCents }
  val remain = budget - used
  val over = remain < 0
  val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
  val dailyLeft = if (remain > 0) (remain.toDouble() / daysLeft).roundToInt() else 0
  val progress by animateFloatAsState(
    targetValue = if (budget > 0) (used.toFloat() / budget).coerceIn(0f, 1f) else 0f,
    animationSpec = tween(DsMotion.MEDIUM_MS, easing = DsMotion.Emphasized),
    label = "budgetProgress",
  )

  // 上月同期：上月 1 号到与今天同一日（小月自动落到月底）
  val lastMonth = thisMonth.minusMonths(1)
  val lastStart = lastMonth.atDay(1)
  val lastEnd = lastMonth.atDay(minOf(today.dayOfMonth, lastMonth.lengthOfMonth()))
  val lastSameUsed = txs.filter {
    it.countsAsExpense && it.tag != Tag.PENDING && run {
      val d = localDate(it.epochMillis)
      !d.isBefore(lastStart) && !d.isAfter(lastEnd)
    }
  }.sumOf { it.amountCents }
  val diff = used - lastSameUsed
  val compareText = when {
    lastSameUsed <= 0 && used <= 0 -> "上月同期没有支出记录"
    lastSameUsed <= 0 -> "上月同期没有记录"
    diff == 0 -> "与上月同期持平"
    else -> {
      val pct = (kotlin.math.abs(diff) * 100f / lastSameUsed).roundToInt()
      if (diff > 0) "比上月同期多 ¥${yuan(diff)}（+$pct%）" else "比上月同期少 ¥${yuan(diff)}（-$pct%）"
    }
  }

  SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
    Column(Modifier.padding(20.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "预算执行", style = Ds.captionStrong, color = Ds.ink)
        Spacer(Modifier.weight(1f))
        Text(text = "本月预算 ¥${yuan(budget)}", style = Ds.small, color = Ds.inkSoft)
      }
      Spacer(Modifier.height(10.dp))
      Text(
        text = when {
          budget <= 0 -> "还没有设置本月预算"
          over -> "已超支 ¥${yuan(-remain)}"
          else -> "剩余 ¥${yuan(remain)}"
        },
        style = Ds.cardTitle,
        color = if (over) Ds.danger else Ds.headlineNavy,
      )
      Spacer(Modifier.height(12.dp))
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(8.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.track),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(progress)
            .fillMaxHeight()
            .clip(RoundedCornerShape(100.dp))
            .background(if (over) Ds.danger else Ds.primary),
        )
      }
      Spacer(Modifier.height(14.dp))
      Row(modifier = Modifier.fillMaxWidth()) {
        BudgetMetric("已用", "¥${yuan(used)}", Modifier.weight(1f))
        BudgetMetric(
          "剩余",
          if (remain < 0) "-¥${yuan(-remain)}" else "¥${yuan(remain)}",
          Modifier.weight(1f),
          if (over) Ds.danger else Ds.inkStrong,
        )
        BudgetMetric("日均可用", "¥${yuan(dailyLeft)}", Modifier.weight(1f))
      }
      Spacer(Modifier.height(12.dp))
      Text(
        text = "本月还剩 $daysLeft 天（含今天） · $compareText",
        style = Ds.small,
        color = Ds.inkSoft,
      )
    }
  }
}

@Composable
private fun BudgetMetric(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
  valueColor: Color = Ds.inkStrong,
) {
  Column(modifier = modifier) {
    Text(text = label, style = Ds.micro, color = Ds.inkSoft)
    Spacer(Modifier.height(3.dp))
    Text(text = value, style = Ds.captionStrong, color = valueColor, maxLines = 1)
  }
}
