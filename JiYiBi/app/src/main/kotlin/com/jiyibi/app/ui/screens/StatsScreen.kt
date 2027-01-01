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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.jiyibi.app.ui.Tag
import com.jiyibi.app.ui.Tx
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
            text = "记一笔或确认待入账的账单，这里会自动生成分类占比",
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

    Text(
      text = "数据来自本地账本，不上传",
      style = Ds.micro,
      color = Ds.inkSoft,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
    )
  }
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
