package com.jiyibi.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Categories
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.Wallet
import com.jiyibi.app.ui.WalletKind
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.theme.Ds
import com.jiyibi.app.ui.weekdayShort
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

fun yuan(cents: Int): String = String.format(Locale.US, "%,.2f", abs(cents) / 100.0)

/** 跟着系统日期走的「今天」：应用一直开着跨过零点，页面上的今天/昨天/本月也会自己刷新。 */
@Composable
fun rememberToday(): LocalDate {
  var today by remember { mutableStateOf(LocalDate.now()) }
  LaunchedEffect(Unit) {
    while (true) {
      val now = LocalDate.now()
      if (now != today) today = now
      val nextMidnight = now.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
      delay((nextMidnight - System.currentTimeMillis()).coerceAtLeast(1_000L) + 200L)
    }
  }
  return today
}

/** Page wordmark on the left, optional back / glass pill or custom trailing slot on the right. */
@Composable
fun DsTopBar(
  rightLabel: String? = null,
  onRightClick: () -> Unit = {},
  trailing: (@Composable () -> Unit)? = null,
  title: String = "记一笔",
  onBack: (() -> Unit)? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (onBack != null) {
      Box(
        modifier = Modifier
          .size(32.dp)
          .clip(RoundedCornerShape(100.dp))
          .clickable { onBack() },
        contentAlignment = Alignment.Center,
      ) {
        DsIcon(DsIconKind.ChevronLeft, Ds.inkMuted, Modifier.size(17.dp), strokeWidth = 2.0.dp)
      }
      Spacer(Modifier.width(2.dp))
    }
    Text(text = title, style = Ds.cardTitle.copy(fontWeight = FontWeight.Medium), color = Ds.primary)
    Spacer(Modifier.weight(1f))
    if (trailing != null) {
      trailing()
    } else if (rightLabel != null) {
      Row(
        modifier = Modifier
          .height(32.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.pillFill.copy(alpha = 0.82f))
          .border(1.dp, Ds.pillBorder, RoundedCornerShape(100.dp))
          .clickable { onRightClick() }
          .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        DsIcon(DsIconKind.Sparkle, Ds.primary, Modifier.size(11.dp))
        Spacer(Modifier.width(5.dp))
        Text(text = rightLabel, style = Ds.micro, color = Ds.ink)
      }
    }
  }
}

@Composable
fun SectionHeader(
  title: String,
  mid: String? = null,
  trailing: String? = null,
  onTrailingClick: (() -> Unit)? = null,
  topPadding: Dp = 26.dp,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = topPadding, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = title, style = Ds.captionStrong, color = Ds.inkMuted)
    if (mid != null) {
      Spacer(Modifier.width(6.dp))
      Text(text = "· $mid", style = Ds.caption, color = Ds.inkSoft)
    }
    Spacer(Modifier.weight(1f))
    if (trailing != null) {
      Text(
        text = trailing,
        style = Ds.caption,
        color = if (onTrailingClick != null) Ds.primary else Ds.inkSoft,
        modifier = if (onTrailingClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable { onTrailingClick() }.padding(4.dp) else Modifier,
      )
    }
  }
}

@Composable
fun SurfaceCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(24.dp))
      .background(Ds.surface)
      .border(1.dp, Ds.hairline, RoundedCornerShape(24.dp)),
    content = content,
  )
}

/** 金额输入框：大号 ¥ + 小数键盘 + 聚焦钴蓝描边。记账 / 存一笔 / 钱包 / 预算共用。 */
@Composable
fun AmountField(
  value: String,
  onValueChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  verticalPadding: Dp = 12.dp,
) {
  val interaction = remember { MutableInteractionSource() }
  val focused by interaction.collectIsFocusedAsState()
  val shape = RoundedCornerShape(20.dp)
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(shape)
      .background(Ds.fieldFill)
      .border(1.dp, if (focused) Ds.primary.copy(alpha = 0.45f) else Ds.hairline, shape)
      .padding(horizontal = 16.dp, vertical = verticalPadding),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = "¥",
      style = Ds.displayMid.copy(fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = 0.sp),
      color = Ds.inkMuted,
    )
    Spacer(Modifier.width(8.dp))
    Box(Modifier.weight(1f)) {
      if (value.isEmpty()) {
        Text(
          text = "0.00",
          style = Ds.displayMid.copy(fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
          color = Ds.inkSoft.copy(alpha = 0.5f),
        )
      }
      BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        textStyle = Ds.displayMid.copy(fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp, color = Ds.ink),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        cursorBrush = SolidColor(Ds.primary),
        interactionSource = interaction,
      )
    }
  }
}

/** 最近 7 天柱状图：统计页（支出）和存统计页（存钱）共用，只是柱子颜色不同。 */
@Composable
fun SevenDayBars(
  days: List<LocalDate>,
  sums: List<Int>,
  maxSum: Int,
  barColor: Color,
  modifier: Modifier = Modifier,
) {
  val reveal = remember { Animatable(0f) }
  LaunchedEffect(sums) {
    reveal.snapTo(0f)
    reveal.animateTo(1f, tween(620, easing = DsMotion.Emphasized))
  }
  Row(
    modifier = modifier.fillMaxWidth().height(112.dp),
    verticalAlignment = Alignment.Bottom,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    days.forEachIndexed { i, d ->
      val isToday = i == days.lastIndex
      val targetDp = if (sums[i] == 0) 4f else (86f * sums[i] / maxSum).coerceAtLeast(8f)
      val barDp = if (sums[i] == 0) 4f else targetDp * reveal.value
      Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
          Modifier
            .width(18.dp)
            .height(barDp.dp)
            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
            .background(
              when {
                sums[i] == 0 -> Ds.track
                isToday -> Ds.primary
                else -> barColor
              },
            ),
        )
        Spacer(Modifier.height(7.dp))
        Text(
          text = weekdayShort(d),
          style = Ds.micro,
          color = if (isToday) Ds.inkStrong else Ds.inkSoft,
        )
      }
    }
  }
}

/** Shared 3-column category chip grid used by every sheet and the auto screen. */
@Composable
fun CategoryChipGrid(
  selected: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
  categories: List<String> = Categories.all,
) {
  // 分类列表变化后，已选分类若已不存在则回退「其他」/首项，避免没有任何高亮。
  val selectedSafe = categories.firstOrNull { it == selected }
    ?: categories.firstOrNull { it == "其他" }
    ?: categories.firstOrNull()
    ?: selected
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    categories.chunked(3).forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        row.forEach { c ->
          DsChip(c, selectedSafe == c, { onSelect(c) }, Modifier.weight(1f))
        }
      }
    }
  }
}

/** 三选一：支出 / 收入 / 转账。 */
@Composable
fun KindTabs(
  selected: TxKind,
  onSelect: (TxKind) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(100.dp))
      .background(Ds.fieldFill)
      .padding(4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    TxKind.entries.forEach { k ->
      val active = k == selected
      Box(
        modifier = Modifier
          .weight(1f)
          .height(36.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(if (active) Ds.surface else Color.Transparent)
          .border(1.dp, if (active) Ds.primary.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(100.dp))
          .clickable { onSelect(k) },
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = k.label,
          style = Ds.chip,
          color = if (active) Ds.primary else Ds.inkMuted,
        )
      }
    }
  }
}

/** 钱包选择网格：每个钱包一个 chip，可再追加一个特殊选项（比如转账选「其他人」）。 */
@Composable
fun WalletChipGrid(
  wallets: List<Wallet>,
  selectedId: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
  extraOption: Pair<String, String>? = null,
) {
  val options = wallets.map { it.id to it.name } + listOfNotNull(extraOption)
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    options.chunked(3).forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        row.forEach { (id, label) ->
          DsChip(label, selectedId == id, { onSelect(id) }, Modifier.weight(1f))
        }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

/** 钱包类型的小圆点配色，只做点缀不抢钴蓝主色。 */
fun walletKindColor(kind: WalletKind): Color = when (kind) {
  WalletKind.WECHAT -> Color(0xFF2AAE67)
  WalletKind.ALIPAY -> Color(0xFF1677FF)
  WalletKind.BANK -> Color(0xFF152443)
  WalletKind.CASH -> Color(0xFF946200)
  WalletKind.OTHER -> Color(0xFF81858C)
}
