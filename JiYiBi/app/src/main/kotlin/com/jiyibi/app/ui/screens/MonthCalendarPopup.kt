package com.jiyibi.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.components.dsGlass
import com.jiyibi.app.ui.components.pressScale
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.theme.Ds
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 统计页月份胶囊展开的小日历：
 * - 从胶囊右下方（transformOrigin 对准月份文字）轻柔展开、收回时也缩回胶囊，圆角从胶囊弧度收敛到卡片 24dp；
 * - 切换月份时日历格按方向同轴滑入滑出，高度用弹簧平滑过渡；
 * - 有账单的日子下方带钴蓝小圆点，今天带细环，选中日为实心钴蓝圆，点日期后查看当日收支。
 */
@Composable
fun MonthCalendarPopup(
  txs: List<Tx>,
  haze: HazeState,
  dateState: StatsDateState,
  onDismiss: () -> Unit,
) {
  val today = rememberToday()
  var calMonth by remember { mutableStateOf(dateState.month(today)) }
  val thisMonth = YearMonth.from(today)
  val txDays = remember(txs) { txs.map { localDate(it.epochMillis) }.toSet() }

  var shown by remember { mutableStateOf(false) }
  var closing by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val close: () -> Unit = {
    if (!closing) {
      closing = true
      shown = false
      scope.launch {
        delay(230)
        onDismiss()
      }
    }
  }
  LaunchedEffect(Unit) { shown = true }
  BackHandler(onBack = { close() })

  // 胶囊的半圆弧度展开后收拢成卡片圆角，让形状过渡连起来。
  val corner = remember { Animatable(36f) }
  LaunchedEffect(Unit) {
    corner.animateTo(24f, tween(340, easing = DsMotion.Emphasized))
  }
  val cardShape = RoundedCornerShape(corner.value.dp)

  Box(Modifier.fillMaxSize()) {
    AnimatedVisibility(
      visible = shown,
      enter = fadeIn(tween(220, easing = DsMotion.Emphasized)),
      exit = fadeOut(tween(160, easing = DsMotion.Exit)),
    ) {
      Box(
        Modifier
          .fillMaxSize()
          .background(Color(0x2E101820))
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) { close() },
      )
    }

    AnimatedVisibility(
      visible = shown,
      modifier = Modifier
        .align(Alignment.TopEnd)
        .statusBarsPadding()
        .padding(top = 50.dp, end = 24.dp)
        .graphicsLayer { transformOrigin = TransformOrigin(0.72f, 0f) },
      enter = scaleIn(
        initialScale = 0.8f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
      ) + fadeIn(tween(170, easing = DsMotion.Emphasized)) +
        slideInVertically(tween(280, easing = DsMotion.Emphasized)) { -it / 5 },
      exit = scaleOut(
        targetScale = 0.85f,
        animationSpec = tween(175, easing = DsMotion.Exit),
      ) + fadeOut(tween(130, easing = DsMotion.Exit)) +
        slideOutVertically(tween(175, easing = DsMotion.Exit)) { -it / 6 },
    ) {
      Column(
        modifier = Modifier
          .width(304.dp)
          .shadow(
            elevation = 22.dp,
            shape = cardShape,
            ambientColor = Color(0x33244B8E),
            spotColor = Color(0x38244B8E),
          )
          .dsGlass(haze, cardShape, fill = Color.White.copy(alpha = 0.88f))
          .clip(cardShape)
          .padding(bottom = 12.dp),
      ) {
        // 日历头部：切月箭头 + 年月标题
        Row(
          modifier = Modifier
            .padding(start = 12.dp, end = 10.dp)
            .padding(top = 10.dp, bottom = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .clickable { calMonth = calMonth.minusMonths(1) },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(DsIconKind.ChevronLeft, Ds.inkMuted, Modifier.size(13.dp), strokeWidth = 2.dp)
          }
          Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            AnimatedContent(
              targetState = calMonth,
              transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(tween(200, easing = DsMotion.Emphasized)) + slideInVertically { it * dir / 3 })
                  .togetherWith(fadeOut(tween(130)) + slideOutVertically { -it * dir / 3 })
              },
              label = "calHeaderMonth",
            ) { m ->
              Text(
                text = "${m.year} 年 ${m.monthValue} 月",
                style = Ds.captionStrong.copy(fontSize = 15.sp),
                color = Ds.inkStrong,
                maxLines = 1,
              )
            }
          }
          val calCanNext = calMonth.isBefore(thisMonth)
          Box(
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .clickable(enabled = calCanNext) { calMonth = calMonth.plusMonths(1) },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(
              DsIconKind.ChevronRight,
              if (calCanNext) Ds.inkMuted else Ds.inkSoft.copy(alpha = 0.35f),
              Modifier.size(13.dp),
              strokeWidth = 2.dp,
            )
          }
        }

        // 周一 ~ 周日表头
        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
          listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
            Box(
              modifier = Modifier.weight(1f).height(24.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(text = label, style = Ds.micro, color = Ds.inkSoft)
            }
          }
        }

        // 日期网格：方向性滑入滑出 + 高度弹簧动画（5/6 行月份切换不跳动）
        Box(
          modifier = Modifier
            .padding(horizontal = 14.dp)
            .animateContentSize(spring(dampingRatio = 0.88f, stiffness = 380f)),
        ) {
          AnimatedContent(
            targetState = calMonth,
            transitionSpec = {
              val dir = if (targetState > initialState) 1 else -1
              (slideInHorizontally(tween(280, easing = DsMotion.Emphasized)) { it * dir / 3 } +
                fadeIn(tween(200, delayMillis = 30, easing = DsMotion.Emphasized)))
                .togetherWith(
                  slideOutHorizontally(tween(210, easing = DsMotion.Emphasized)) { -it * dir / 3 } +
                    fadeOut(tween(130)),
                )
            },
            label = "calGrid",
          ) { m ->
            val firstOffset = m.atDay(1).dayOfWeek.value - 1
            val daysInMonth = m.lengthOfMonth()
            val rowCount = (firstOffset + daysInMonth + 6) / 7
            Column {
              repeat(rowCount) { r ->
                Row {
                  repeat(7) { c ->
                    val idx = r * 7 + c
                    val dayNum = idx - firstOffset + 1
                    if (dayNum < 1 || dayNum > daysInMonth) {
                      Spacer(Modifier.weight(1f).height(40.dp))
                    } else {
                      val date = m.atDay(dayNum)
                      CalendarDayCell(
                        date = date,
                        today = today,
                        selectedDay = dateState.selectedDay,
                        hasTx = date in txDays,
                        modifier = Modifier.weight(1f),
                        onClick = {
                          dateState.selectDay(date, today)
                          scope.launch {
                            delay(120)
                            close()
                          }
                        },
                      )
                    }
                  }
                }
              }
            }
          }
        }

        Hairline(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp))
        Row(
          modifier = Modifier
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            Modifier
              .size(4.dp)
              .clip(CircleShape)
              .background(Ds.primary.copy(alpha = 0.8f)),
          )
          Spacer(Modifier.width(5.dp))
          Text(text = "有账单", style = Ds.micro, color = Ds.inkSoft)
          Spacer(Modifier.weight(1f))

          val monthActionColor by animateColorAsState(
            targetValue = if (dateState.selectedDay != null) Ds.primary else Ds.inkMuted,
            animationSpec = tween(DsMotion.FAST_MS),
            label = "calMonthAction",
          )
          val monthBtnShape = RoundedCornerShape(100.dp)
          Box(
            modifier = Modifier
              .height(30.dp)
              .clip(monthBtnShape)
              .background(if (dateState.selectedDay != null) Ds.primaryTint.copy(alpha = 0.4f) else Color.Transparent)
              .clickable {
                val offset = ChronoUnit.MONTHS.between(thisMonth, calMonth).toInt()
                dateState.selectMonth(offset)
                close()
              }
              .padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(text = "整月", style = Ds.chip, color = monthActionColor)
          }
          Spacer(Modifier.width(6.dp))
          val todayBtnShape = RoundedCornerShape(100.dp)
          Box(
            modifier = Modifier
              .height(30.dp)
              .clip(todayBtnShape)
              .background(Ds.primaryTint.copy(alpha = 0.55f))
              .clickable {
                dateState.selectDay(today, today)
                close()
              }
              .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(text = "今天", style = Ds.chip, color = Ds.primary)
          }
        }
      }
    }
  }
}

@Composable
private fun CalendarDayCell(
  date: LocalDate,
  today: LocalDate,
  selectedDay: LocalDate?,
  hasTx: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val enabled = !date.isAfter(today)
  val isSelected = date == selectedDay
  val isToday = date == today
  val bg by animateColorAsState(
    targetValue = if (isSelected) Ds.primary else Color.Transparent,
    animationSpec = tween(DsMotion.FAST_MS),
    label = "calDayBg",
  )
  val fg by animateColorAsState(
    targetValue = when {
      isSelected -> Color.White
      !enabled -> Ds.inkSoft.copy(alpha = 0.3f)
      isToday -> Ds.primary
      else -> Ds.ink
    },
    animationSpec = tween(DsMotion.FAST_MS),
    label = "calDayFg",
  )
  val interaction = remember { MutableInteractionSource() }
  Box(modifier.height(40.dp), contentAlignment = Alignment.TopCenter) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Box(
        modifier = Modifier
          .size(29.dp)
          .pressScale(interaction, 0.9f)
          .clip(CircleShape)
          .background(bg)
          .then(
            if (isToday && !isSelected) {
              Modifier.border(1.dp, Ds.primary.copy(alpha = 0.45f), CircleShape)
            } else {
              Modifier
            },
          )
          .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = date.dayOfMonth.toString(),
          style = Ds.caption.copy(
            fontSize = 13.sp,
            fontWeight = if (isSelected || isToday) FontWeight.Medium else FontWeight.Normal,
          ),
          color = fg,
          maxLines = 1,
        )
      }
      Spacer(Modifier.height(3.dp))
      Box(
        Modifier
          .size(3.dp)
          .clip(CircleShape)
          .background(
            if (hasTx) Ds.primary.copy(alpha = if (enabled) 0.8f else 0.3f) else Color.Transparent,
          ),
      )
    }
  }
}
