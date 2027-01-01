package com.jiyibi.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.RollingAmount
import com.jiyibi.app.ui.dateFullLabel
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.theme.Ds
import java.time.YearMonth
import kotlin.math.roundToInt

/**
 * 「存一笔」模式下的统计页 —— 只统计存了多少：
 * 一共存下、本月 / 平均 / 最多一笔、最近 7 天节奏、从哪个钱包省下、目标进度。
 * 和记账统计（花了多少）是两套口径，靠账号本翻面进入后从底部 统计 进来。
 */
@Composable
fun SaveStatsScreen(onExit: () -> Unit) {
  // 只统计真正留在存钱罐里的钱：已经退回原钱包的记录不算。
  val savings = Ledger.savings.filter { !it.returned }
  val total = Ledger.totalSavedCents()
  val goalCents = Ledger.savingGoalCents
  val goalName = Ledger.savingGoalName
  val today = rememberToday()
  val month = YearMonth.from(today)
  val monthSaved = savings.filter { YearMonth.from(localDate(it.epochMillis)) == month }.sumOf { it.amountCents }
  val avgCents = if (savings.isEmpty()) 0 else total / savings.size
  val maxSingle = savings.maxOfOrNull { it.amountCents } ?: 0
  val pct = if (goalCents > 0) (total * 100f / goalCents).roundToInt() else 0

  val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
  val daySums = days.map { d -> savings.filter { localDate(it.epochMillis) == d }.sumOf { it.amountCents } }
  val maxDay = daySums.maxOrNull() ?: 0
  val total7 = daySums.sum()

  val byWallet = savings.groupBy { it.walletId }
    .map { (id, list) -> Triple(id, list.size, list.sumOf { it.amountCents }) }
    .sortedByDescending { it.third }

  // 各钱包正在跑的定期存钱计划，不管这次有没有选中那个钱包，都能在这里一眼看到。
  val plans = Ledger.savePlans.filter { Ledger.walletById(it.walletId) != null }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 150.dp),
  ) {
    DsTopBar(title = "存一笔", onBack = onExit)

    Column(
      modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(text = "存钱罐 · 一共存下", style = Ds.eyebrow, color = Ds.inkMuted)
      Spacer(Modifier.height(8.dp))
      RollingAmount(text = "¥${yuan(total)}", style = Ds.display, color = Ds.headlineNavy)
      Spacer(Modifier.height(8.dp))
      Text(
        text = if (savings.isEmpty()) "还没有存过钱"
        else "共 ${savings.size} 笔 · 平均每笔 ¥${yuan(avgCents)} · 目标达成 $pct%",
        style = Ds.caption,
        color = Ds.inkMuted,
      )
    }

    SurfaceCard(Modifier.padding(horizontal = 24.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatTile("本月存下", "¥${yuan(monthSaved)}", Modifier.weight(1f))
        StatDivider()
        StatTile("平均每笔", "¥${yuan(avgCents)}", Modifier.weight(1f))
        StatDivider()
        StatTile("最多一笔", "¥${yuan(maxSingle)}", Modifier.weight(1f))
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
            text = "最近 7 天还没有存下钱",
            style = Ds.small,
            color = Ds.inkSoft,
            modifier = Modifier.padding(vertical = 26.dp),
          )
        } else {
          SevenDayBars(days = days, sums = daySums, maxSum = maxDay, barColor = Ds.chart3)
        }
      }
    }

    if (byWallet.isNotEmpty()) {
      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "从哪省下的", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "按来源钱包", style = Ds.small, color = Ds.inkSoft)
          }
          byWallet.forEachIndexed { i, (walletId, _, cents) ->
            val wallet = Ledger.walletById(walletId)
            val share = if (total > 0) cents.toFloat() / total else 0f
            val bar by animateFloatAsState(
              targetValue = share,
              animationSpec = tween(560, easing = DsMotion.Emphasized),
              label = "walletShare$i",
            )
            val dot = wallet?.let { walletKindColor(it.kind) } ?: Ds.inkSoft
            Column(Modifier.fillMaxWidth().padding(top = if (i == 0) 16.dp else 14.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(9.dp))
                Text(
                  text = Ledger.walletName(walletId, wallet?.name ?: "钱包"),
                  style = Ds.caption,
                  color = Ds.inkMuted,
                  modifier = Modifier.weight(1f),
                )
                Text(text = "¥${yuan(cents)}", style = Ds.captionStrong, color = Ds.inkStrong)
                Spacer(Modifier.width(8.dp))
                Text(
                  text = "${(share * 100).roundToInt()}%",
                  style = Ds.small,
                  color = Ds.inkSoft,
                  textAlign = TextAlign.End,
                  modifier = Modifier.width(36.dp),
                )
              }
              Spacer(Modifier.height(8.dp))
              Box(
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(100.dp)).background(Ds.trackBar),
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth(bar)
                    .height(5.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(dot),
                )
              }
            }
          }
        }
      }
    }

    if (plans.isNotEmpty()) {
      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "定期存钱计划", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.weight(1f))
            Text(text = "${plans.size} 个钱包", style = Ds.small, color = Ds.inkSoft)
          }
          plans.forEachIndexed { i, plan ->
            val wallet = Ledger.walletById(plan.walletId) ?: return@forEachIndexed
            Column(Modifier.fillMaxWidth().padding(top = if (i == 0) 14.dp else 12.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(walletKindColor(wallet.kind)))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                  Text(
                    text = "${wallet.name} · ${plan.cycleLabel}",
                    style = Ds.caption,
                    color = Ds.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Spacer(Modifier.height(2.dp))
                  Text(text = "每次 ¥${yuan(plan.amountCents)}", style = Ds.small, color = Ds.inkSoft)
                }
                Column(horizontalAlignment = Alignment.End) {
                  Text(text = "下次结算", style = Ds.micro, color = Ds.inkSoft)
                  Spacer(Modifier.height(2.dp))
                  Text(text = dateFullLabel(plan.nextEpochMillis), style = Ds.captionStrong, color = Ds.headlineNavy)
                }
              }
              if (i < plans.lastIndex) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Ds.hairline))
              }
            }
          }
          Spacer(Modifier.height(12.dp))
          Text(
            text = "在「存一笔」里选中对应钱包，就能修改金额、周期或取消计划。",
            style = Ds.micro,
            color = Ds.inkSoft,
          )
        }
      }
    }

    if (goalCents > 0) {
      SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
        Column(Modifier.padding(20.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              text = "存钱目标 · $goalName",
              style = Ds.captionStrong,
              color = Ds.ink,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            val reached = total >= goalCents
            Text(
              text = if (reached) "已达成" else "还差 ¥${yuan(goalCents - total)}",
              style = Ds.small,
              color = if (reached) Ds.primary else Ds.inkSoft,
            )
          }
          Spacer(Modifier.height(12.dp))
          val fraction = (total.toFloat() / goalCents).coerceIn(0f, 1f)
          val bar by animateFloatAsState(
            targetValue = fraction,
            animationSpec = tween(560, easing = DsMotion.Emphasized),
            label = "goalShare",
          )
          Box(
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(100.dp)).background(Ds.trackBar),
          ) {
            Box(
              modifier = Modifier
                .fillMaxWidth(bar)
                .height(6.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Ds.primary),
            )
          }
          Spacer(Modifier.height(8.dp))
          Row {
            Text(text = "已存 ¥${yuan(total)}", style = Ds.micro, color = Ds.inkMuted)
            Spacer(Modifier.weight(1f))
            Text(text = "目标 ¥${yuan(goalCents)}", style = Ds.micro, color = Ds.inkMuted)
          }
        }
      }
    }

    Text(
      text = "手动存下的只记在存钱罐里 · 定期存钱到点自动从钱包扣款，退回后不再计入",
      style = Ds.micro,
      color = Ds.inkSoft,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
    )
  }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(text = value, style = Ds.title, color = Ds.headlineNavy, maxLines = 1)
    Spacer(Modifier.height(4.dp))
    Text(text = label, style = Ds.micro, color = Ds.inkSoft)
  }
}

@Composable
private fun StatDivider() {
  Box(Modifier.width(1.dp).height(30.dp).background(Ds.hairline))
}
