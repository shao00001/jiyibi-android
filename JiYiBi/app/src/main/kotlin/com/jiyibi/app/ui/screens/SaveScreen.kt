package com.jiyibi.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.SavePlan
import com.jiyibi.app.ui.Saving
import com.jiyibi.app.ui.Wallet
import com.jiyibi.app.ui.WalletKind
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.FauxGlassCard
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.components.RollingAmount
import com.jiyibi.app.ui.components.pressScale
import com.jiyibi.app.ui.dateFullLabel
import com.jiyibi.app.ui.dayLabel
import com.jiyibi.app.ui.formatClock
import com.jiyibi.app.ui.parseYuanToCents
import com.jiyibi.app.ui.planWhenLabel
import com.jiyibi.app.ui.theme.Ds
import kotlin.math.roundToInt

/**
 * 账本首页的「背面」：点今日支出那块玻璃翻面过来。
 *
 * 结构刻意和正面镜像：今日支出 ↔ 存一笔、月预算 ↔ 存钱目标、钱包 ↔ 存一笔表单、流水 ↔ 存钱记录，
 * 所以翻面时像同一张纸的另一面，而不是跳去了另一个页面。
 *
 * 存一笔表单里选中「从哪个钱包省下的」后，可以给这个钱包设定期存钱计划：
 * 每月固定日或每 N 天，到点自动从该钱包扣固定金额存入存钱罐，扣完还能退回原钱包。
 */
@Composable
fun SaveScreen(
  onFlipBack: () -> Unit,
  onEditGoal: () -> Unit,
  onSavingClick: (Saving) -> Unit,
  onEditPlan: (String) -> Unit = {},
) {
  val wallets = Ledger.wallets
  val records = Ledger.savings.sortedByDescending { it.epochMillis }
  val savings = records.filter { !it.returned }
  val totalSaved = Ledger.totalSavedCents()
  val goalCents = Ledger.savingGoalCents
  val goalName = Ledger.savingGoalName

  var amount by remember { mutableStateOf("") }
  var walletId by remember {
    mutableStateOf(wallets.firstOrNull { it.kind == WalletKind.WECHAT }?.id ?: wallets.firstOrNull()?.id ?: "")
  }
  var note by remember { mutableStateOf("") }
  val cents = parseYuanToCents(amount) ?: 0
  val haptic = LocalHapticFeedback.current

  LazyColumn(
    modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding(),
    contentPadding = PaddingValues(bottom = 150.dp),
  ) {
    item { DsTopBar(title = "存一笔", onBack = onFlipBack, rightLabel = "改目标", onRightClick = onEditGoal) }
    item {
      SaveHeroBlock(
        totalSaved = totalSaved,
        count = savings.size,
        goalCents = goalCents,
        dateLabel = dateFullLabel(System.currentTimeMillis()),
        onClick = onFlipBack,
      )
    }
    item {
      GoalCard(
        savedCents = totalSaved,
        goalCents = goalCents,
        goalName = goalName,
        onClick = onEditGoal,
      )
    }
    item { SectionHeader(title = "存一笔", mid = "把省下来的钱留住", topPadding = 14.dp) }
    item {
      SaveComposer(
        wallets = wallets,
        amount = amount,
        onAmountChange = { amount = it },
        walletId = walletId,
        onWalletChange = { walletId = it },
        note = note,
        onNoteChange = { note = it },
        plan = Ledger.planFor(walletId),
        onEditPlan = { onEditPlan(walletId) },
        onSave = {
          if (cents > 0) {
            Ledger.addSaving(cents, note, walletId)
            amount = ""
            note = ""
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          }
        },
      )
    }
    item {
      val returnedCount = records.size - savings.size
      SectionHeader(
        title = "存钱记录",
        mid = if (returnedCount > 0) "共 ${savings.size} 笔 · $returnedCount 笔已退回" else "共 ${savings.size} 笔",
        trailing = if (savings.isNotEmpty()) "合计 ¥${yuan(totalSaved)}" else null,
        topPadding = 18.dp,
      )
    }
    if (records.isEmpty()) {
      item {
        Text(
          text = "还没有存过钱，从上面存第一笔吧",
          style = Ds.small,
          color = Ds.inkSoft,
          textAlign = TextAlign.Center,
          modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
        )
      }
    } else {
      itemsIndexed(records, key = { _, s -> s.id }) { index, saving ->
        SavingRow(
          saving = saving,
          showTopLine = index > 0,
          onClick = { onSavingClick(saving) },
          modifier = Modifier.animateItem(
            fadeInSpec = tween(260),
            placementSpec = tween(300, easing = DsMotion.Emphasized),
            fadeOutSpec = tween(180),
          ),
        )
      }
    }
    item {
      Text(
        text = "手动存下的只记在存钱罐里 · 定期存钱到点自动从钱包扣款，可随时退回",
        style = Ds.micro,
        color = Ds.inkSoft,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 26.dp),
      )
    }
  }
}

@Composable
private fun SaveHeroBlock(
  totalSaved: Int,
  count: Int,
  goalCents: Int,
  dateLabel: String,
  onClick: () -> Unit,
) {
  val pct = if (goalCents > 0) (totalSaved * 100f / goalCents).roundToInt() else 0
  val interaction = remember { MutableInteractionSource() }
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp)
      .pressScale(interaction, pressedScale = 0.975f)
      .clip(RoundedCornerShape(28.dp))
      .clickable(interactionSource = interaction, indication = null) { onClick() }
      .padding(top = 10.dp, bottom = 14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(text = "存钱罐 · $dateLabel", style = Ds.eyebrow, color = Ds.inkMuted)
      Spacer(Modifier.width(5.dp))
      DsIcon(DsIconKind.Flip, Ds.inkSoft, Modifier.size(11.dp), strokeWidth = 1.9.dp)
    }
    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.Bottom) {
      Text(
        text = "¥",
        style = Ds.display.copy(fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = 0.sp),
        color = Ds.headlineNavy,
        modifier = Modifier.padding(bottom = 6.dp),
      )
      Spacer(Modifier.width(3.dp))
      RollingAmount(text = yuan(totalSaved), style = Ds.display, color = Ds.headlineNavy)
    }
    Spacer(Modifier.height(8.dp))
    Text(
      text = if (count == 0) "还没有存下第一笔 · 点这里翻回账本"
      else "已存 $count 笔 · 目标达成 $pct% · 点这里翻回账本",
      style = Ds.caption,
      color = Ds.inkSoft,
    )
  }
}

@Composable
private fun GoalCard(
  savedCents: Int,
  goalCents: Int,
  goalName: String,
  onClick: () -> Unit,
) {
  val remaining = (goalCents - savedCents).coerceAtLeast(0)
  val reached = goalCents > 0 && savedCents >= goalCents
  val fraction = if (goalCents > 0) (savedCents.toFloat() / goalCents).coerceIn(0f, 1f) else 0f
  val pct = if (goalCents > 0) (savedCents * 100f / goalCents).roundToInt() else 0
  val bar by animateFloatAsState(
    targetValue = fraction,
    animationSpec = tween(560, easing = DsMotion.Emphasized),
    label = "goalBar",
  )
  val interaction = remember { MutableInteractionSource() }
  FauxGlassCard(
    modifier = Modifier
      .padding(horizontal = 24.dp)
      .pressScale(interaction, pressedScale = 0.985f)
      .fillMaxWidth(),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .clickable(interactionSource = interaction, indication = null) { onClick() }
        .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = "存钱目标 · $goalName",
          style = Ds.captionStrong,
          color = Ds.inkMuted,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Text(
          text = if (reached) "已达成" else "达成 $pct%",
          style = Ds.micro,
          color = if (reached) Ds.primary else Ds.inkSoft,
        )
        Spacer(Modifier.width(3.dp))
        DsIcon(DsIconKind.ChevronRight, Ds.inkSoft, Modifier.size(11.dp), strokeWidth = 2.0.dp)
      }
      Spacer(Modifier.height(6.dp))
      Row(verticalAlignment = Alignment.Bottom) {
        RollingAmount(
          text = "¥${yuan(remaining)}",
          style = Ds.displayMid.copy(fontSize = 30.sp, lineHeight = 36.sp),
          color = Ds.headlineNavy,
        )
        Spacer(Modifier.width(7.dp))
        Text(
          text = if (reached) "目标已达成 / 共 ¥${yuan(goalCents)}" else "还差 / 目标 ¥${yuan(goalCents)}",
          style = Ds.small,
          color = if (reached) Ds.primary else Ds.inkSoft,
          modifier = Modifier.padding(bottom = 4.dp),
        )
      }
      Spacer(Modifier.height(10.dp))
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
      Spacer(Modifier.height(6.dp))
      Row {
        Text(text = "已存 ¥${yuan(savedCents)}", style = Ds.micro, color = Ds.inkMuted)
        Spacer(Modifier.weight(1f))
        Text(text = "$pct%", style = Ds.micro, color = Ds.inkMuted)
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SaveComposer(
  wallets: List<Wallet>,
  amount: String,
  onAmountChange: (String) -> Unit,
  walletId: String,
  onWalletChange: (String) -> Unit,
  note: String,
  onNoteChange: (String) -> Unit,
  plan: SavePlan?,
  onEditPlan: () -> Unit,
  onSave: () -> Unit,
) {
  val cents = parseYuanToCents(amount) ?: 0
  val goalCents = Ledger.savingGoalCents
  val after = Ledger.totalSavedCents() + cents

  FauxGlassCard(Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
      Text(text = "存多少", style = Ds.captionStrong, color = Ds.inkMuted)
      Spacer(Modifier.height(6.dp))
      AmountField(
        value = amount,
        onValueChange = { raw -> sanitizeAmount(raw)?.let(onAmountChange) },
        modifier = Modifier.fillMaxWidth(),
        verticalPadding = 8.dp,
      )
      Spacer(Modifier.height(8.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(10, 20, 50, 100).forEach { preset ->
          DsChip(
            text = "¥$preset",
            selected = cents == preset * 100,
            onClick = { onAmountChange(preset.toString()) },
            modifier = Modifier.weight(1f),
          )
        }
      }
      Spacer(Modifier.height(10.dp))
      Text(text = "从哪个钱包省下的", style = Ds.captionStrong, color = Ds.inkMuted)
      Spacer(Modifier.height(6.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        wallets.forEach { w ->
          DsChip(text = w.name, selected = walletId == w.id, onClick = { onWalletChange(w.id) })
        }
      }
      Spacer(Modifier.height(8.dp))
      PlanStrip(
        wallet = wallets.firstOrNull { it.id == walletId },
        plan = plan,
        onClick = onEditPlan,
      )
      Spacer(Modifier.height(10.dp))
      Text(text = "为了什么（选填）", style = Ds.captionStrong, color = Ds.inkMuted)
      Spacer(Modifier.height(6.dp))
      DsTextField(
        value = note,
        onValueChange = { if (it.length <= 20) onNoteChange(it) },
        placeholder = "比如 少喝一杯奶茶、这周没打车",
        textStyle = Ds.caption,
      )
      Spacer(Modifier.height(6.dp))
      val reachedAfter = goalCents > 0 && after >= goalCents
      Text(
        text = when {
          cents <= 0 -> "填个金额，或点上面的常用数"
          reachedAfter -> "存下后累计 ¥${yuan(after)} · 目标达成"
          else -> "存下后累计 ¥${yuan(after)} · 达成 ${(after * 100f / goalCents).roundToInt()}%"
        },
        style = Ds.micro,
        color = if (reachedAfter) Ds.primary else Ds.inkSoft,
      )
      Spacer(Modifier.height(10.dp))
      DarkPill(
        text = if (cents > 0) "存下 ¥${yuan(cents)}" else "存下一笔",
        onClick = onSave,
        enabled = cents > 0,
        modifier = Modifier.fillMaxWidth(),
        height = 50.dp,
      )
    }
  }
}

/** 选中的钱包下方的定期存钱条：没设过就去设置，设过就显示周期、金额和下次结算日。 */
@Composable
private fun PlanStrip(
  wallet: Wallet?,
  plan: SavePlan?,
  onClick: () -> Unit,
) {
  val active = plan != null
  val shape = RoundedCornerShape(16.dp)
  val interaction = remember { MutableInteractionSource() }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .pressScale(interaction, pressedScale = 0.985f)
      .clip(shape)
      .background(if (active) Ds.primaryTint.copy(alpha = 0.30f) else Ds.fieldFill)
      .border(1.dp, if (active) Ds.primary.copy(alpha = 0.26f) else Ds.hairline, shape)
      .clickable(interactionSource = interaction, indication = null) { onClick() }
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(
        text = if (plan != null) "定期存钱 · ${plan.cycleLabel}" else "定期存钱",
        style = Ds.captionStrong,
        color = if (active) Ds.primary else Ds.ink,
        maxLines = 1,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = when {
          wallet == null -> "先选一个钱包"
          plan != null -> "每次 ¥${yuan(plan.amountCents)} · 下次 ${planWhenLabel(plan.nextEpochMillis)} · 到点自动从「${wallet.name}」扣款"
          else -> "给「${wallet.name}」设个每月或每 N 天的自动存钱"
        },
        style = Ds.micro,
        color = Ds.inkSoft,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(Modifier.width(8.dp))
    Text(text = if (active) "修改" else "去设置", style = Ds.micro, color = Ds.primary)
    Spacer(Modifier.width(2.dp))
    DsIcon(DsIconKind.ChevronRight, Ds.primary, Modifier.size(11.dp), strokeWidth = 2.0.dp)
  }
}

@Composable
private fun SavingRow(
  saving: Saving,
  showTopLine: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val returned = saving.returned
  val title = if (saving.auto && saving.planLabel.isNotBlank()) {
    "${saving.note.ifBlank { "定期存钱" }} · ${saving.planLabel}"
  } else {
    saving.note.ifBlank { "存下一笔" }
  }
  val flow = when {
    returned -> "已退回 ${Ledger.walletName(saving.walletId)}"
    saving.auto -> "从 ${Ledger.walletName(saving.walletId)} 自动扣款"
    else -> "从 ${Ledger.walletName(saving.walletId)} 省下"
  }
  val tagText = when {
    returned -> "已退回"
    saving.auto -> "自动存下"
    else -> "存下"
  }
  val amountColor = if (returned) Ds.inkSoft else Ds.primary
  val tagBg = if (returned) Ds.track else Ds.primaryTint.copy(alpha = 0.55f)
  val tagFg = if (returned) Ds.inkSoft else Ds.primary
  Column(modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 24.dp)) {
    if (showTopLine) Hairline()
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier
          .size(42.dp)
          .clip(RoundedCornerShape(13.dp))
          .background(if (returned) Ds.fieldFill else Ds.primaryTint.copy(alpha = 0.42f)),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = saving.initial,
          style = Ds.bodyStrong,
          color = if (returned) Ds.inkSoft else Ds.headlineNavy,
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(
          text = title,
          style = Ds.bodyStrong,
          color = if (returned) Ds.inkSoft else Ds.ink,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
          text = "${dayLabel(saving.epochMillis)} ${formatClock(saving.epochMillis)} · $flow",
          style = Ds.small,
          color = Ds.inkSoft,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(Modifier.width(10.dp))
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = "+¥${yuan(saving.amountCents)}",
          style = Ds.bodyStrong,
          color = amountColor,
          textDecoration = if (returned) TextDecoration.LineThrough else null,
        )
        Spacer(Modifier.height(4.dp))
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tagBg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
          Text(text = tagText, style = Ds.micro, color = tagFg)
        }
      }
    }
  }
}
