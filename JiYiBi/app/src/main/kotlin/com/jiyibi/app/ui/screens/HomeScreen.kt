package com.jiyibi.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.Tag
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.Wallet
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
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.txNote
import com.jiyibi.app.ui.txTitle
import com.jiyibi.app.ui.theme.Ds
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
  txs: List<Tx>,
  onTxClick: (Tx) -> Unit,
  onOpenAuto: () -> Unit,
  onBudgetClick: () -> Unit,
  onWalletClick: (Wallet?) -> Unit,
  onHeroClick: () -> Unit = {},
  islandOff: Boolean = false,
  islandAutoFix: Boolean = true,
  onFixIsland: () -> Unit = {},
  onDismissIslandHint: () -> Unit = {},
  onOpenReceipts: () -> Unit = {},
  onOpenDaybook: () -> Unit = {},
) {
  var searching by rememberSaveable { mutableStateOf(false) }
  var query by rememberSaveable { mutableStateOf("") }
  val wallets = Ledger.wallets
  val totalBalance = Ledger.totalBalanceCents()

  // Long-press drag reorder for the wallet cards: the lifted card follows the finger,
  // cross a neighbour's midpoint -> swap in Ledger so the order persists immediately.
  val walletListState = rememberLazyListState()
  var draggingWalletId by remember { mutableStateOf<String?>(null) }
  var dragOffsetX by remember { mutableFloatStateOf(0f) }
  val haptic = LocalHapticFeedback.current
  // Card width 142dp + 10dp gap = one slot pitch.
  val walletPitchPx = with(LocalDensity.current) { 152.dp.toPx() }

  val today = rememberToday()
  val thisMonth = YearMonth.from(today)
  val todayTxs = txs.filter { localDate(it.epochMillis) == today }
  val yesterdayTxs = txs.filter { localDate(it.epochMillis) == today.minusDays(1) }
  val monthTxs = txs.filter { YearMonth.from(localDate(it.epochMillis)) == thisMonth }
  val todaySum = todayTxs.filter { it.countsAsExpense }.sumOf { it.amountCents }
  val yesterdaySum = yesterdayTxs.filter { it.countsAsExpense }.sumOf { it.amountCents }
  val monthSpent = monthTxs.filter { it.countsAsExpense }.sumOf { it.amountCents }
  val todayIncome = todayTxs.filter { it.countsAsIncome }.sumOf { it.amountCents }
  val pendingCount = txs.count { it.tag == Tag.PENDING }
  val autoCount = todayTxs.count { it.tag == Tag.AUTO }

  // 收款账本模式：今日收款按自定义日切时间计算（凌晨 N 点前算前一天）。
  val receiptMode = Ledger.receiptMode
  val receiptToday = if (receiptMode) {
    val range = Ledger.dayWindow(System.currentTimeMillis())
    txs.filter { it.kind == TxKind.INCOME && it.epochMillis in range.first until range.second }
  } else emptyList()
  val receiptNet = receiptToday.sumOf { it.amountCents }
  val receiptCount = receiptToday.count { it.amountCents > 0 && !it.isRefund }

  val sorted = txs.sortedByDescending { it.epochMillis }
  val q = query.trim()
  val filtered = if (q.isEmpty()) emptyList() else sorted.filter {
    it.merchant.contains(q, ignoreCase = true) ||
      txTitle(it).contains(q, ignoreCase = true) ||
      it.category.contains(q, ignoreCase = true) ||
      it.remark.contains(q, ignoreCase = true) ||
      it.peer.contains(q, ignoreCase = true) ||
      it.payer.contains(q, ignoreCase = true) ||
      it.channelDetail.contains(q, ignoreCase = true)
  }
  // 按真实日期分组：不同年份的「1 月 1 日」不会被合并到同一组。
  val groups: List<Pair<LocalDate, List<Tx>>> =
    if (q.isEmpty()) sorted.groupBy { localDate(it.epochMillis) }.toList() else emptyList()

  LazyColumn(
    modifier = Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(bottom = 150.dp),
  ) {
    item {
      DsTopBar(
        rightLabel = if (searching) null else "搜索",
        onRightClick = { searching = true },
        trailing = if (searching) {
          {
            Text(
              text = "取消",
              style = Ds.small,
              color = Ds.inkSoft,
              modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .clickable { searching = false; query = "" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        } else null,
      )
    }
    if (islandOff) {
      item(key = "island-hint") {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(top = 4.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ds.primaryTint.copy(alpha = 0.72f))
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(text = "灵动岛掉到状态栏下面了", style = Ds.captionStrong, color = Ds.ink, maxLines = 1)
            Text(
              text = if (islandAutoFix) "系统关闭了无障碍服务，点一下自动恢复顶部位置"
              else "开启无障碍服务后才能包住前置摄像头",
              style = Ds.micro,
              color = Ds.inkSoft,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(Modifier.width(8.dp))
          Box(
            modifier = Modifier
              .height(32.dp)
              .clip(RoundedCornerShape(100.dp))
              .background(Ds.primary)
              .clickable { onFixIsland() }
              .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(text = if (islandAutoFix) "一键恢复" else "去开启", style = Ds.chip, color = Color.White)
          }
          Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).clickable { onDismissIslandHint() },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(DsIconKind.Close, Ds.inkSoft, Modifier.size(12.dp), strokeWidth = 2.dp)
          }
        }
      }
    }
    item {
      AnimatedVisibility(
        visible = searching,
        enter = expandVertically(tween(240, easing = DsMotion.Emphasized)) + fadeIn(tween(200)),
        exit = shrinkVertically(tween(180, easing = DsMotion.Exit)) + fadeOut(tween(140)),
      ) {
        DsTextField(
          value = query,
          onValueChange = { if (it.length <= 24) query = it },
          placeholder = "搜商户、分类或备注",
          textStyle = Ds.small,
          modifier = Modifier.padding(horizontal = 24.dp).padding(top = 6.dp, bottom = 4.dp).fillMaxWidth(),
        )
      }
    }
    item {
      Row(
        modifier = Modifier.fillMaxWidth().clickable { onOpenAuto() }.padding(horizontal = 24.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        DsIcon(DsIconKind.Sparkle, Ds.primary, Modifier.size(11.dp))
        Spacer(Modifier.width(8.dp))
        Text(
          text = if (pendingCount > 0) "今天已自动记下 $autoCount 笔，$pendingCount 笔等你确认" else "今天已自动记下 $autoCount 笔，全部记好了",
          style = Ds.small,
          color = Ds.inkSoft,
        )
        Spacer(Modifier.width(4.dp))
        DsIcon(DsIconKind.ChevronRight, Ds.inkSoft, Modifier.size(12.dp))
      }
    }
    if (receiptMode) {
      item(key = "receipt-today") {
        ReceiptTodayCard(
          netCents = receiptNet,
          count = receiptCount,
          onClick = onOpenDaybook,
          onReceiptsClick = onOpenReceipts,
        )
      }
    }
    item {
      HeroBlock(
        todaySum = todaySum,
        yesterdaySum = yesterdaySum,
        todayIncome = todayIncome,
        monthSpent = monthSpent,
        budgetCents = com.jiyibi.app.ui.Ledger.budgetCents,
        dateLabel = dateFullLabel(System.currentTimeMillis()),
        onClick = onHeroClick,
      )
    }
    item {
      BudgetCard(
        usedCents = monthSpent,
        totalCents = com.jiyibi.app.ui.Ledger.budgetCents,
        month = today.monthValue,
        daysLeft = today.lengthOfMonth() - today.dayOfMonth,
        onClick = onBudgetClick,
      )
    }
    item {
      SectionHeader(
        title = "钱包",
        mid = if (draggingWalletId != null) "拖到目标位置松手" else "一共还剩 ¥${yuan(totalBalance)}",
        trailing = if (draggingWalletId != null) null else "＋ 新钱包",
        onTrailingClick = { onWalletClick(null) },
      )
    }
    item {
      LazyRow(
        state = walletListState,
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(wallets, key = { it.id }) { w ->
          val isDragging = draggingWalletId == w.id
          WalletMiniCard(
            wallet = w,
            balanceCents = Ledger.balanceCents(w.id),
            dragging = isDragging,
            onClick = { if (draggingWalletId == null) onWalletClick(w) },
            modifier = Modifier
              .zIndex(if (isDragging) 1f else 0f)
              .then(
                if (isDragging) {
                  Modifier.graphicsLayer { translationX = dragOffsetX }
                } else {
                  Modifier.animateItem(
                    placementSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
                  )
                },
              )
              .pointerInput(w.id) {
                detectDragGesturesAfterLongPress(
                  onDragStart = {
                    draggingWalletId = w.id
                    dragOffsetX = 0f
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                  },
                  onDrag = { change, dragAmount ->
                    change.consume()
                    dragOffsetX += dragAmount.x
                    val id = w.id
                    var idx = Ledger.wallets.indexOfFirst { it.id == id }
                    // Keep the viewport anchored to the slot (not the key): otherwise LazyRow
                    // scrolls along with the dragged card and hides the card it just swapped with.
                    val anchorIndex = walletListState.firstVisibleItemIndex
                    val anchorOffset = walletListState.firstVisibleItemScrollOffset
                    var swapped = false
                    while (idx >= 0 && dragOffsetX > walletPitchPx * 0.5f && idx < Ledger.wallets.lastIndex) {
                      Ledger.moveWallet(idx, idx + 1)
                      idx += 1
                      dragOffsetX -= walletPitchPx
                      swapped = true
                    }
                    while (idx >= 0 && dragOffsetX < -walletPitchPx * 0.5f && idx > 0) {
                      Ledger.moveWallet(idx, idx - 1)
                      idx -= 1
                      dragOffsetX += walletPitchPx
                      swapped = true
                    }
                    if (swapped) walletListState.requestScrollToItem(anchorIndex, anchorOffset)
                  },
                  onDragEnd = {
                    draggingWalletId = null
                    dragOffsetX = 0f
                  },
                  onDragCancel = {
                    draggingWalletId = null
                    dragOffsetX = 0f
                  },
                )
              },
          )
        }
      }
    }

    if (q.isNotEmpty()) {
      item { SectionHeader(title = "搜索结果", mid = "${filtered.size} 笔") }
      if (filtered.isEmpty()) {
        item {
          Text(
            text = "没有找到和「$q」有关的记录",
            style = Ds.small,
            color = Ds.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
          )
        }
      } else {
        itemsIndexed(filtered, key = { _, t -> "s-${t.id}" }) { index, tx ->
          TxRow(
            tx = tx,
            showTopLine = index > 0,
            onClick = { onTxClick(tx) },
            modifier = Modifier.animateItem(
              fadeInSpec = tween(260),
              placementSpec = tween(300, easing = DsMotion.Emphasized),
              fadeOutSpec = tween(180),
            ),
          )
        }
      }
    } else {
      groups.forEach { (date, list) ->
        item(key = "header-$date") {
          SectionHeader(
            title = dayLabel(date),
            mid = "${list.size} 笔",
            trailing = "支出 ¥${yuan(list.filter { it.countsAsExpense }.sumOf { it.amountCents })}",
          )
        }
        if (list.isEmpty()) {
          item(key = "empty-$date") {
            Text(
              text = "这一天还没有消费记录",
              style = Ds.small,
              color = Ds.inkSoft,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            )
          }
        }
        itemsIndexed(list, key = { _, t -> t.id }) { index, tx ->
          TxRow(
            tx = tx,
            showTopLine = index > 0,
            onClick = { onTxClick(tx) },
            modifier = Modifier.animateItem(
              fadeInSpec = tween(260),
              placementSpec = tween(300, easing = DsMotion.Emphasized),
              fadeOutSpec = tween(180),
            ),
          )
        }
      }
      if (txs.isEmpty()) {
        item {
          Text(
            text = "账本还是空的，点右下角 + 记第一笔",
            style = Ds.small,
            color = Ds.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
          )
        }
      }
    }
    item {
      Text(
        text = "由通知自动记录 · 可随时修改",
        style = Ds.micro,
        color = Ds.inkSoft,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 28.dp),
      )
    }
  }
}

@Composable
private fun HeroBlock(
  todaySum: Int,
  yesterdaySum: Int,
  todayIncome: Int,
  monthSpent: Int,
  budgetCents: Int,
  dateLabel: String,
  onClick: () -> Unit,
) {
  val usedPct = if (budgetCents > 0) (monthSpent * 100f / budgetCents).roundToInt() else 0
  val interaction = remember { MutableInteractionSource() }
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp)
      .pressScale(interaction, pressedScale = 0.975f)
      .clip(RoundedCornerShape(28.dp))
      .clickable(interactionSource = interaction, indication = null) { onClick() }
      .padding(top = 14.dp, bottom = 22.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(text = "今日支出 · $dateLabel", style = Ds.eyebrow, color = Ds.inkMuted)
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
      RollingAmount(
        text = yuan(todaySum),
        style = Ds.display,
        color = Ds.headlineNavy,
      )
    }
    Spacer(Modifier.height(8.dp))
    val caption = buildString {
      if (todayIncome > 0) append("今日收入 +¥${yuan(todayIncome)} · ")
      append("昨天 ¥${yuan(yesterdaySum)} · 本月已用 $usedPct%")
    }
    Text(text = caption, style = Ds.caption, color = Ds.inkSoft)
  }
}

@Composable
private fun WalletMiniCard(
  wallet: Wallet,
  balanceCents: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  dragging: Boolean = false,
) {
  val interaction = remember { MutableInteractionSource() }
  val lift by animateFloatAsState(
    targetValue = if (dragging) 1.05f else 1f,
    animationSpec = spring(dampingRatio = 0.72f, stiffness = 600f),
    label = "walletLift",
  )
  val liftShadow by animateDpAsState(
    targetValue = if (dragging) 16.dp else 0.dp,
    animationSpec = tween(160),
    label = "walletLiftShadow",
  )
  FauxGlassCard(
    modifier = modifier
      .width(142.dp)
      .graphicsLayer {
        scaleX = lift
        scaleY = lift
      }
      .shadow(
        elevation = liftShadow,
        shape = RoundedCornerShape(24.dp),
        clip = false,
        ambientColor = Color(0x33121C31),
        spotColor = Color(0x40121C31),
      )
      .pressScale(interaction, pressedScale = 0.97f),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(interactionSource = interaction, indication = null) { onClick() }
        .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(walletKindColor(wallet.kind)))
        Spacer(Modifier.width(6.dp))
        Text(text = wallet.kind.label, style = Ds.micro, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        DsIcon(DsIconKind.ChevronRight, Ds.inkSoft, Modifier.size(10.dp), strokeWidth = 1.8.dp)
      }
      Spacer(Modifier.height(6.dp))
      Text(text = wallet.name, style = Ds.caption, color = Ds.inkMuted, maxLines = 1)
      Spacer(Modifier.height(2.dp))
      Text(
        text = (if (balanceCents < 0) "-¥" else "¥") + yuan(balanceCents),
        style = Ds.title.copy(fontSize = 21.sp, lineHeight = 27.sp),
        color = if (balanceCents < 0) Ds.danger else Ds.headlineNavy,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun BudgetCard(usedCents: Int, totalCents: Int, month: Int, daysLeft: Int, onClick: () -> Unit) {
  val over = usedCents > totalCents
  val remaining = totalCents - usedCents
  val fraction = if (totalCents > 0) (usedCents.toFloat() / totalCents.toFloat()).coerceIn(0f, 1f) else 0f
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
        .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "$month 月预算", style = Ds.captionStrong, color = Ds.inkMuted)
        Spacer(Modifier.weight(1f))
        Text(
          text = if (daysLeft > 0) "还剩 $daysLeft 天" else "本月最后一天",
          style = Ds.micro,
          color = Ds.inkSoft,
        )
        Spacer(Modifier.width(3.dp))
        DsIcon(DsIconKind.ChevronRight, Ds.inkSoft, Modifier.size(11.dp), strokeWidth = 2.0.dp)
      }
      Spacer(Modifier.height(7.dp))
      Row(verticalAlignment = Alignment.Bottom) {
        RollingAmount(
          text = if (over) "-¥${yuan(-remaining)}" else "¥${yuan(remaining)}",
          style = Ds.displayMid.copy(fontSize = 30.sp, lineHeight = 36.sp),
          color = if (over) Ds.danger else Ds.headlineNavy,
        )
        Spacer(Modifier.width(7.dp))
        Text(
          text = if (over) "已超支 / 共 ¥${yuan(totalCents)}" else "还可用 / 共 ¥${yuan(totalCents)}",
          style = Ds.small,
          color = if (over) Ds.danger else Ds.inkSoft,
          modifier = Modifier.padding(bottom = 4.dp),
        )
      }
      Spacer(Modifier.height(13.dp))
      Box(
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(100.dp)).background(Ds.trackBar),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(fraction)
            .height(6.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(if (over) Ds.danger else Ds.inkStrong),
        )
      }
      Spacer(Modifier.height(8.dp))
      Row {
        Text(text = "已用 ¥${yuan(usedCents)}", style = Ds.micro, color = Ds.inkMuted)
        Spacer(Modifier.weight(1f))
        Text(text = "${(fraction * 100).roundToInt()}%", style = Ds.micro, color = Ds.inkMuted)
      }
    }
  }
}

@Composable
private fun TxRow(tx: Tx, showTopLine: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val income = tx.kind == TxKind.INCOME
  val internal = tx.isInternalTransfer
  val sign = when {
    income -> if (tx.amountCents < 0) "-" else "+"
    internal -> "¥"
    else -> "-"
  }
  val amountColor = when {
    income -> Ds.primary
    internal -> Ds.inkMuted
    else -> Ds.inkStrong
  }
  val avatarBg = when {
    tx.tag == Tag.PENDING -> Ds.primaryTint.copy(alpha = 0.55f)
    tx.kind == TxKind.TRANSFER -> Ds.fieldFill
    income -> Ds.primaryTint.copy(alpha = 0.45f)
    else -> Ds.glass
  }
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
          .background(avatarBg),
        contentAlignment = Alignment.Center,
      ) {
        Text(text = tx.initial, style = Ds.bodyStrong, color = Ds.ink)
      }
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(text = txTitle(tx), style = Ds.bodyStrong, color = Ds.ink, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(text = txNote(tx), style = Ds.small, color = Ds.inkSoft, maxLines = 1)
      }
      Spacer(Modifier.width(10.dp))
      Column(horizontalAlignment = Alignment.End) {
        Text(text = "$sign${yuan(kotlin.math.abs(tx.amountCents))}", style = Ds.bodyStrong, color = amountColor)
        Spacer(Modifier.height(4.dp))
        KindPill(tx)
      }
    }
  }
}

@Composable
private fun KindPill(tx: Tx) {
  val label: String
  val bg: Color
  val fg: Color
  when {
    tx.kind == TxKind.INCOME -> { label = "收入"; bg = Ds.primaryTint.copy(alpha = 0.6f); fg = Ds.primary }
    tx.kind == TxKind.TRANSFER -> { label = "转账"; bg = Color(0xFFEEF1F6); fg = Ds.inkMuted }
    tx.tag == Tag.AUTO -> { label = "自动"; bg = Color(0xFFEEF1F6); fg = Ds.inkMuted }
    tx.tag == Tag.PENDING -> { label = "待确认"; bg = Ds.primaryTint; fg = Ds.primary }
    else -> { label = "手动"; bg = Color.Transparent; fg = Ds.inkSoft }
  }
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(100.dp))
      .background(bg)
      .then(if (tx.kind == TxKind.EXPENSE && tx.tag == Tag.MANUAL) Modifier.border(1.dp, Ds.hairline, RoundedCornerShape(100.dp)) else Modifier)
      .padding(horizontal = 7.dp, vertical = 2.dp),
  ) {
    Text(text = label, style = Ds.micro, color = fg)
  }
}

/** 收款账本模式下的「今日收款」摘要卡：点卡片进日结，点下方进客户与应收。 */
@Composable
private fun ReceiptTodayCard(
  netCents: Int,
  count: Int,
  onClick: () -> Unit,
  onReceiptsClick: () -> Unit,
) {
  val outstanding = Ledger.outstandingCents()
  Column(Modifier.padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 8.dp)) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(Ds.harnessCard)
        .clickable { onClick() }
        .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
      Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(text = "今日收款", style = Ds.micro, color = Ds.onDarkMuted)
          Spacer(Modifier.weight(1f))
          Text(text = "日结 ›", style = Ds.micro, color = Ds.onDarkMuted)
        }
        Spacer(Modifier.height(6.dp))
        Text(
          text = (if (netCents < 0) "-¥" else "¥") + yuan(kotlin.math.abs(netCents)),
          style = Ds.displayMid.copy(fontSize = 38.sp, lineHeight = 42.sp),
          color = Color.White,
          maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = if (count > 0) "$count 笔 · 客单价 ¥${yuan((netCents / count).coerceAtLeast(0))}" else "今天还没有收款",
          style = Ds.small,
          color = Ds.onDarkMuted,
        )
      }
    }
    Spacer(Modifier.height(8.dp))
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .clickable { onReceiptsClick() }
        .padding(horizontal = 4.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text = "客户与应收", style = Ds.small, color = Ds.ink)
      Spacer(Modifier.weight(1f))
      Text(
        text = if (outstanding > 0) "待收 ¥${yuan(outstanding)} ›" else "客户 / 应收 ›",
        style = Ds.small,
        color = if (outstanding > 0) Ds.primary else Ds.inkSoft,
      )
    }
  }
}
