package com.jiyibi.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.data.ParseLog
import com.jiyibi.app.data.ParseResult
import com.jiyibi.app.ui.Rule
import com.jiyibi.app.ui.Tag
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.DsSwitch
import com.jiyibi.app.ui.components.FauxGlassCard
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.components.RollingAmount
import com.jiyibi.app.ui.dayLabel
import com.jiyibi.app.ui.formatClock
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.theme.Ds
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

@Composable
fun AutoScreen(
  txs: List<Tx>,
  rules: List<Rule>,
  onNewRule: () -> Unit,
  onConfirmPending: (Tx) -> Unit,
  onPickCategory: (Tx) -> Unit,
  onToggleRule: (Rule, Boolean) -> Unit,
  onRuleClick: (Rule) -> Unit,
  onOpenReceipts: () -> Unit = {},
  onOpenDaybook: () -> Unit = {},
  onOpenQuickReceipt: () -> Unit = {},
) {
  var notice by remember { mutableStateOf<String?>(null) }
  var noticeTick by remember { mutableIntStateOf(0) }
  // 确认完「已记住 / 已入账」的轻提示过几秒自动收起，让「都确认完了」空态卡有机会再出现。
  LaunchedEffect(noticeTick) {
    if (notice == null) return@LaunchedEffect
    delay(2400)
    notice = null
  }

  val context = LocalContext.current
  LaunchedEffect(Unit) { ParseLog.ensureLoaded(context.applicationContext) }
  var logExpanded by remember { mutableStateOf(false) }
  val logs = ParseLog.observe()

  val today = rememberToday()
  val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
  val weekEnd = weekStart.plusDays(7)
  val weekTxs = txs.filter {
    val d = localDate(it.epochMillis)
    it.countsAsExpense && !d.isBefore(weekStart) && d.isBefore(weekEnd)
  }
  val autoCount = weekTxs.count { it.tag == Tag.AUTO }
  val pct = if (weekTxs.isNotEmpty()) (autoCount * 100f / weekTxs.size).roundToInt() else 0
  val pending = txs.filter { it.tag == Tag.PENDING }.sortedByDescending { it.epochMillis }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 150.dp),
  ) {
    DsTopBar(rightLabel = "+ 新规则", onRightClick = onNewRule)
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Text(text = "自动记账", style = Ds.heading, color = Ds.inkStrong)
      Spacer(Modifier.height(4.dp))
      Text(text = "教一次，以后不用管", style = Ds.caption, color = Ds.inkSoft)
    }

    // 收款账本模式才出现的工具入口：快捷收款 / 日结 / 客户与应收。
    if (com.jiyibi.app.ui.Ledger.receiptMode) {
      Row(
        modifier = Modifier.padding(horizontal = 24.dp).padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        GhostPill("快捷收款", onClick = onOpenQuickReceipt, modifier = Modifier.weight(1f), height = 40.dp)
        GhostPill("日结", onClick = onOpenDaybook, modifier = Modifier.weight(1f), height = 40.dp)
        val due = com.jiyibi.app.ui.Ledger.outstandingCents()
        GhostPill(
          text = if (due > 0) "待收 ¥${yuan(due)}" else "客户 / 应收",
          onClick = onOpenReceipts,
          modifier = Modifier.weight(1.2f),
          height = 40.dp,
        )
      }
    }

    // Dark inversion card (DESIGN.md Harness polarity): white numerals on near-black.
    Box(
      modifier = Modifier
        .padding(horizontal = 24.dp)
        .padding(top = 20.dp)
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(Ds.harnessCard)
        .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
      Row(verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
          Text(text = "本周 ${weekTxs.size} 笔消费", style = Ds.micro, color = Ds.onDarkMuted)
          Spacer(Modifier.height(4.dp))
          Row(verticalAlignment = Alignment.Bottom) {
            RollingAmount(
              text = "$pct",
              style = Ds.displayMid.copy(fontSize = 42.sp, lineHeight = 46.sp),
              color = Color.White,
            )
            Text(
              text = "%",
              style = Ds.cardTitle,
              color = Color.White,
              modifier = Modifier.padding(bottom = 5.dp, start = 1.dp),
            )
          }
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(text = "$autoCount 笔", style = Ds.cardTitle, color = Color.White)
          Spacer(Modifier.height(3.dp))
          Text(
            text = if (weekTxs.isEmpty()) "这周还没有消费" else "没打扰你就记好了",
            style = Ds.small,
            color = Ds.onDarkMuted,
          )
        }
      }
    }

    SectionHeader(
      title = "要你确认的",
      mid = if (pending.isNotEmpty()) "${pending.size} 件" else null,
      trailing = if (pending.isEmpty()) "已清空" else "新商户",
    )
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f))) {
      pending.forEach { tx ->
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp)) {
          Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(
                modifier = Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Ds.primaryTint.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
              ) {
                Text(text = tx.initial, style = Ds.bodyStrong, color = Ds.ink)
              }
              Spacer(Modifier.width(12.dp))
              Column {
                Text(text = tx.merchant, style = Ds.bodyStrong, color = Ds.ink)
                Spacer(Modifier.height(2.dp))
                Text(
                  text = "${dayLabel(tx.epochMillis)} ${formatClock(tx.epochMillis)} · ¥${yuan(tx.amountCents)} · ${com.jiyibi.app.ui.Ledger.walletName(tx.walletId, tx.account)}",
                  style = Ds.small,
                  color = Ds.inkSoft,
                )
              }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(text = "猜它是 ", style = Ds.caption, color = Ds.inkMuted)
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(100.dp))
                  .background(Ds.fieldFill)
                  .padding(horizontal = 10.dp, vertical = 4.dp),
              ) {
                Text(text = tx.category, style = Ds.chip, color = Ds.ink)
              }
              Text(text = "，猜得对吗？", style = Ds.caption, color = Ds.inkMuted)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              val canRemember = tx.canRemember && tx.kind == com.jiyibi.app.ui.TxKind.EXPENSE
              DarkPill(
                text = if (canRemember) "对，记住它" else "对，就这样记",
                onClick = {
                  notice = if (canRemember) "已记住「${tx.merchant}」→ ${tx.category}" else "已入账 ${tx.merchant} → ${tx.category}"
                  noticeTick += 1
                  onConfirmPending(tx)
                },
                modifier = Modifier.weight(1.25f),
                height = 44.dp,
              )
              GhostPill("改一下", onClick = { onPickCategory(tx) }, modifier = Modifier.weight(0.75f), height = 44.dp)
            }
          }
        }
      }
      AnimatedVisibility(
        visible = notice != null,
        enter = expandVertically(tween(240, easing = DsMotion.Emphasized)) + fadeIn(tween(200)),
        exit = shrinkVertically(tween(180, easing = DsMotion.Exit)) + fadeOut(tween(140)),
      ) {
        FauxGlassCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp).fillMaxWidth()) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier.size(24.dp).clip(CircleShape).background(Ds.primaryTint),
              contentAlignment = Alignment.Center,
            ) {
              DsIcon(DsIconKind.Check, Ds.primary, Modifier.size(12.dp), strokeWidth = 2.2.dp)
            }
            Spacer(Modifier.width(10.dp))
            Text(text = notice.orEmpty(), style = Ds.caption, color = Ds.ink)
          }
        }
      }
      if (pending.isEmpty() && notice == null) {
        FauxGlassCard(Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier.size(24.dp).clip(CircleShape).background(Ds.primaryTint),
              contentAlignment = Alignment.Center,
            ) {
              DsIcon(DsIconKind.Check, Ds.primary, Modifier.size(12.dp), strokeWidth = 2.2.dp)
            }
            Spacer(Modifier.width(10.dp))
            Text(text = "都确认完了，有新付款时会再来问你", style = Ds.caption, color = Ds.ink)
          }
        }
      }
    }

    SectionHeader(title = "已记住的规则", trailing = "${rules.size} 个")
    if (rules.isEmpty()) {
      FauxGlassCard(Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
        Text(
          text = "还没有规则，点右上角「+ 新规则」添加。",
          style = Ds.small,
          color = Ds.inkSoft,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )
      }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f))) {
      rules.forEachIndexed { index, rule ->
        Column(Modifier.padding(horizontal = 24.dp)) {
          if (index > 0) Hairline()
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable { onRuleClick(rule) }
              .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Ds.glass),
              contentAlignment = Alignment.Center,
            ) {
              Text(text = rule.initial, style = Ds.bodyStrong, color = Ds.ink)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              Text(text = rule.merchant, style = Ds.bodyStrong, color = Ds.ink)
              Spacer(Modifier.height(2.dp))
              Text(
                text = "→ ${if (rule.income) "收入 · " else ""}${rule.category} · 已自动入账 ${rule.hits} 次" + if (!rule.enabled) " · 已暂停" else "",
                style = Ds.small,
                color = Ds.inkSoft,
              )
            }
            Spacer(Modifier.width(10.dp))
            DsSwitch(checked = rule.enabled, onCheckedChange = { onToggleRule(rule, it) })
          }
        }
      }
    }

    SectionHeader(
      title = "识别日志",
      mid = if (logs.isNotEmpty()) "${logs.size} 条" else null,
      trailing = if (logs.isNotEmpty()) "清空" else null,
      onTrailingClick = { ParseLog.clear() },
    )
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp)) {
      Column(Modifier.padding(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth().clickable { logExpanded = !logExpanded },
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(text = "最近识别记录", style = Ds.bodyStrong, color = Ds.ink)
          Spacer(Modifier.weight(1f))
          Text(
            text = "复制日志",
            style = Ds.caption,
            color = Ds.primary,
            modifier = Modifier
              .clip(RoundedCornerShape(8.dp))
              .clickable {
                val copied = ParseLog.copyToClipboard(context.applicationContext)
                notice = if (copied > 0) "已复制 $copied 条识别记录" else "暂无记录可复制"
                noticeTick += 1
              }
              .padding(horizontal = 6.dp, vertical = 4.dp),
          )
          Spacer(Modifier.width(10.dp))
          DsIcon(DsIconKind.ChevronRight, Ds.inkMuted, Modifier.size(16.dp), strokeWidth = 2.0.dp)
        }
        AnimatedVisibility(visible = logExpanded) {
          Column {
            if (logs.isEmpty()) {
              Text(
                text = "还没有识别记录",
                style = Ds.small,
                color = Ds.inkSoft,
                modifier = Modifier.padding(vertical = 8.dp),
              )
            } else {
              logs.forEachIndexed { index, entry ->
                if (index > 0) Hairline(Modifier.padding(vertical = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Text(
                        text = entry.title.ifEmpty { entry.app.ifEmpty { "未命名" } },
                        style = Ds.bodyStrong,
                        color = Ds.ink,
                        maxLines = 1,
                      )
                      if (entry.app.isNotEmpty() && entry.app != entry.title) {
                        Spacer(Modifier.width(8.dp))
                        Text(text = entry.app, style = Ds.micro, color = Ds.inkSoft)
                      }
                    }
                    Spacer(Modifier.height(2.dp))
                    val meta = buildList {
                      add(formatClock(entry.at))
                      if (entry.source.isNotEmpty()) add(entry.source)
                      if (entry.direction.isNotEmpty()) add(entry.direction)
                    }.joinToString(" · ")
                    val reasonLine = if (entry.reason.isNotEmpty()) "$meta · ${entry.reason}" else meta
                    Text(text = reasonLine, style = Ds.small, color = Ds.inkSoft, maxLines = 1)
                    if (entry.raw.isNotEmpty()) {
                      Spacer(Modifier.height(2.dp))
                      Text(text = entry.raw, style = Ds.micro, color = Ds.inkMuted, maxLines = 2)
                    }
                  }
                  Spacer(Modifier.width(10.dp))
                  Column(horizontalAlignment = Alignment.End) {
                    if (entry.amountCents > 0) {
                      Text(text = "¥${yuan(entry.amountCents)}", style = Ds.bodyStrong, color = Ds.ink)
                    }
                    Text(
                      text = entry.result,
                      style = Ds.chip,
                      color = parseResultColor(entry.result),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

private fun parseResultColor(result: String): Color = when (result) {
  ParseResult.BOOKED, ParseResult.SILENT_INCOME, ParseResult.REFUND -> Ds.primary
  ParseResult.PENDING -> Ds.headlineNavy
  ParseResult.IGNORED -> Ds.inkSoft
  else -> Ds.inkMuted
}
