package com.jiyibi.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.shizuku.isIslandAccessibilityOn
import com.jiyibi.app.shizuku.readPerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.SkyBackdrop
import com.jiyibi.app.ui.components.dsGlass
import com.jiyibi.app.ui.components.pressScale
import com.jiyibi.app.ui.screens.AddTxSheet
import com.jiyibi.app.ui.screens.AutoScreen
import com.jiyibi.app.ui.screens.BudgetSheet
import com.jiyibi.app.ui.screens.CategorySheet
import com.jiyibi.app.ui.screens.CustomersReceiptsSheet
import com.jiyibi.app.ui.screens.DaybookSheet
import com.jiyibi.app.ui.screens.GuideScreen
import com.jiyibi.app.ui.screens.HomeScreen
import com.jiyibi.app.ui.screens.MonthCalendarPopup
import com.jiyibi.app.ui.screens.PendingCategorySheet
import com.jiyibi.app.ui.screens.PlanSettlementSheet
import com.jiyibi.app.ui.screens.QuickReceiptSheet
import com.jiyibi.app.ui.screens.RuleEditorSheet
import com.jiyibi.app.ui.screens.SavePlanSheet
import com.jiyibi.app.ui.screens.SaveScreen
import com.jiyibi.app.ui.screens.SaveStatsScreen
import com.jiyibi.app.ui.screens.SavingDetailSheet
import com.jiyibi.app.ui.screens.SavingGoalSheet
import com.jiyibi.app.ui.screens.StatsScreen
import com.jiyibi.app.ui.screens.StatsDateState
import com.jiyibi.app.ui.screens.SubscriptionSheet
import com.jiyibi.app.ui.screens.TxDetailSheet
import com.jiyibi.app.ui.screens.WalletEditorSheet
import com.jiyibi.app.ui.theme.Ds
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.sin

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun JiYiBiApp() {
  val ctx = LocalContext.current
  val haptic = LocalHapticFeedback.current
  remember(ctx) { Ledger.init(ctx) }
  val haze = rememberHazeState()
  var tab by rememberSaveable { mutableStateOf(Tab.Home) }
  val txs = Ledger.txs
  val rules = Ledger.rules
  var showAdd by rememberSaveable { mutableStateOf(false) }
  var showSubscriptions by rememberSaveable { mutableStateOf(false) }
  var showReceipts by rememberSaveable { mutableStateOf(false) }
  var receiptsTab by rememberSaveable { mutableStateOf(0) }
  var showDaybook by rememberSaveable { mutableStateOf(false) }
  var showQuickReceipt by rememberSaveable { mutableStateOf(false) }
  var fabMenuOpen by remember { mutableStateOf(false) }
  var showBudget by rememberSaveable { mutableStateOf(false) }
  var showCategories by rememberSaveable { mutableStateOf(false) }
  val statsDateState = remember { StatsDateState() }
  var statsCalendarOpen by rememberSaveable { mutableStateOf(false) }
  var detailTx by remember { mutableStateOf<Tx?>(null) }
  var pickTx by remember { mutableStateOf<Tx?>(null) }
  var ruleEditorOpen by rememberSaveable { mutableStateOf(false) }
  var editingRule by remember { mutableStateOf<Rule?>(null) }
  var walletEditorOpen by rememberSaveable { mutableStateOf(false) }
  var editingWallet by remember { mutableStateOf<Wallet?>(null) }
  // 账本首页翻到背面（存一笔页）。只属于 Home tab，离开 Home 时会在退场后悄悄翻回正面。
  var savingSide by rememberSaveable { mutableStateOf(false) }
  var goalSheetOpen by rememberSaveable { mutableStateOf(false) }
  var detailSaving by remember { mutableStateOf<Saving?>(null) }
  // 正在设置定期存钱计划的钱包（null 表示面板没开）。
  var planWalletId by remember { mutableStateOf<String?>(null) }
  // 到点自动扣款过、还没点「知道了」的定期存钱：Ledger 里持久化，界面弹提醒并允许逐笔退回。
  // 系统闹钟在后台扣款也会写进这里，所以回到前台/重开 App 时提醒不会丢。
  val settlements = Ledger.notices
  val collectSettlements: () -> Unit = {
    Ledger.settleDuePlans()
  }

  // HyperOS drops our accessibility service on updates / force-stops, which makes the
  // island fall back below the status bar. MainActivity + IslandService restore it via
  // Shizuku automatically; this state only drives the one-tap fallback hint on Home.
  val scope = rememberCoroutineScope()
  var islandA11yOn by remember { mutableStateOf(isIslandAccessibilityOn(ctx)) }
  // False until the first check / auto-heal settles, so the hint never flashes on launch.
  var islandA11yChecked by remember { mutableStateOf(islandA11yOn) }
  var islandHealing by remember { mutableStateOf(false) }
  var islandHintClosed by rememberSaveable { mutableStateOf(false) }
  val islandAutoFix = remember(islandA11yOn, tab) {
    readPerms(ctx).let { it.shizukuRunning && it.shizukuGranted }
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val obs = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        islandA11yOn = isIslandAccessibilityOn(ctx)
        islandA11yChecked = true
        // 每次回到前台先结清到点的定期存钱：到点自动从钱包扣款并存进存钱罐，再弹提醒。
        Ledger.settleDuePlans()
        // 自动续费到点：自动补记一笔支出（同钱包同金额已记过则不重复记）。
        Ledger.settleDueSubscriptions()
      }
    }
    lifecycleOwner.lifecycle.addObserver(obs)
    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
  }
  // 应用一直开着跨过结算时间也能自己发现：每 20 秒看一次有没有到点的定期存钱 / 自动续费。
  LaunchedEffect(Unit) {
    while (true) {
      collectSettlements()
      Ledger.settleDueSubscriptions()
      delay(20_000L)
    }
  }
  // 主键损坏、从备份恢复后短暂提示用户；几秒后自动收起，点一下也可关掉。
  LaunchedEffect(Ledger.restoreWarning) {
    if (Ledger.restoreWarning != null) {
      delay(3600)
      Ledger.dismissRestoreWarning()
    }
  }
  // 切页、翻面、关面板时收起 + 号快捷菜单。
  LaunchedEffect(tab, savingSide, showAdd, showSubscriptions) {
    fabMenuOpen = false
  }
  LaunchedEffect(Unit) {
    repeat(10) {
      islandA11yOn = isIslandAccessibilityOn(ctx)
      if (islandA11yOn) {
        islandA11yChecked = true
        return@LaunchedEffect
      }
      delay(400)
    }
    islandA11yChecked = true
  }
  LaunchedEffect(tab) {
    statsCalendarOpen = false
    islandA11yOn = isIslandAccessibilityOn(ctx)
    islandA11yChecked = true
  }
  // 存一笔模式是账本页的「背面」，一经翻开就留在这一面：切去统计再回来还是存一笔；
  // 只有点英雄区、左上角返回或系统返回键才翻回「记一笔」。
  BackHandler(enabled = savingSide) {
    if (tab == Tab.Stats) tab = Tab.Home else savingSide = false
  }

  Box(Modifier.fillMaxSize().background(Ds.canvas)) {
    // Everything the glass can sample: sky + the current tab's scrolling content.
    Box(Modifier.fillMaxSize().hazeSource(haze)) {
      SkyBackdrop()
      // Calm shared-axis slide between tabs: direction follows the dock order,
      // 10% travel + fade with the emphasized curve, so pages glide instead of swap.
      AnimatedContent(
        targetState = tab,
        transitionSpec = {
          val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
          (slideInHorizontally(tween(300, easing = DsMotion.Emphasized)) { it * dir / 10 } +
            fadeIn(tween(220, delayMillis = 30)))
            .togetherWith(
              slideOutHorizontally(tween(210, easing = DsMotion.Exit)) { -it * dir / 14 } +
                fadeOut(tween(160)),
            )
        },
        label = "tabContent",
      ) { current ->
        when (current) {
          Tab.Home -> HomeFlip(
            flipped = savingSide,
            front = {
              HomeScreen(
                txs = txs,
                onTxClick = { detailTx = it },
                onOpenAuto = { tab = Tab.Auto },
                onBudgetClick = { showBudget = true },
                onWalletClick = { w ->
                  editingWallet = w
                  walletEditorOpen = true
                },
                onHeroClick = { savingSide = true },
                islandOff = islandA11yChecked && !islandA11yOn && !islandHintClosed,
                islandAutoFix = islandAutoFix,
                onFixIsland = {
                  if (!islandHealing) {
                    islandHealing = true
                    scope.launch {
                      val ok = withContext(Dispatchers.IO) {
                        runCatching { ShizukuGrant.healAccessibility(ctx) }.getOrDefault(false)
                      }
                      islandA11yOn = isIslandAccessibilityOn(ctx)
                      islandA11yChecked = true
                      islandHealing = false
                      // Could not restore automatically (Shizuku not granted / unavailable):
                      // send the user to the permissions page where the manual steps live.
                      if (!ok) tab = Tab.Guide
                    }
                  }
                },
                onDismissIslandHint = { islandHintClosed = true },
                onOpenReceipts = { receiptsTab = 0; showReceipts = true },
                onOpenDaybook = { showDaybook = true },
              )
            },
            back = {
              SaveScreen(
                onFlipBack = { savingSide = false },
                onEditGoal = { goalSheetOpen = true },
                onSavingClick = { detailSaving = it },
                onEditPlan = { walletId -> planWalletId = walletId },
              )
            },
          )
          Tab.Stats -> if (savingSide) {
            SaveStatsScreen(
              onExit = {
                // 明确退出存一笔模式：直接翻回记一笔的正面。
                savingSide = false
                tab = Tab.Home
              },
            )
          } else {
            StatsScreen(
              txs = txs,
              onManageRules = { tab = Tab.Auto },
              dateState = statsDateState,
              calendarOpen = statsCalendarOpen,
              onToggleCalendar = { statsCalendarOpen = !statsCalendarOpen },
            )
          }
          Tab.Auto -> AutoScreen(
            txs = txs,
            rules = rules,
            onNewRule = {
              editingRule = null
              ruleEditorOpen = true
            },
            onConfirmPending = { tx ->
              Ledger.confirmPending(tx.id, tx.category, tx.canRemember)
            },
            onPickCategory = { pickTx = it },
            onToggleRule = { rule, enabled -> Ledger.setRuleEnabled(rule.merchant, enabled, rule.income) },
            onRuleClick = { rule ->
              editingRule = rule
              ruleEditorOpen = true
            },
            onOpenReceipts = { receiptsTab = 0; showReceipts = true },
            onOpenDaybook = { showDaybook = true },
            onOpenQuickReceipt = { showQuickReceipt = true },
          )
          Tab.Guide -> GuideScreen(
            onDone = {
              tab = Tab.Home
              showAdd = true
            },
            onOpenCategories = { showCategories = true },
          )
        }
      }
    }

    // 备份恢复提示：深色胶囊挂在顶部，自动 / 点击收起。
    AnimatedVisibility(
      visible = Ledger.restoreWarning != null,
      enter = fadeIn(tween(200)),
      exit = fadeOut(tween(180)),
      modifier = Modifier.align(Alignment.TopCenter),
    ) {
      Box(
        Modifier
          .statusBarsPadding()
          .padding(top = 12.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.buttonDark.copy(alpha = 0.92f))
          .clickable { Ledger.dismissRestoreWarning() }
          .padding(horizontal = 16.dp, vertical = 9.dp),
      ) {
        Text(text = Ledger.restoreWarning ?: "", style = Ds.navLink, color = Color.White)
      }
    }

    GlassBottomBar(
      selected = tab,
      compact = savingSide,
      onSelect = { target ->
        // 存一笔模式下 dock 只剩账本 / 统计：账本回到存一笔页，统计看存钱统计。
        if (savingSide) {
          if (target == Tab.Home || target == Tab.Stats) tab = target
        } else {
          tab = target
        }
      },
      haze = haze,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .navigationBarsPadding()
        .padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
        .fillMaxWidth()
        .height(62.dp),
    )

    // 长按 + 号弹出快捷菜单时的透明遮罩：点屏幕任意别处收起菜单（盖在底栏/内容之上，FAB 与菜单之下）。
    if (fabMenuOpen && tab == Tab.Home && !savingSide) {
      Box(
        Modifier
          .fillMaxSize()
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) { fabMenuOpen = false },
      )
    }

    // Cobalt "send" circle: the only saturated fill on the screen, used for 手动记一笔.
    // Springs in on Home and shrinks away on other tabs / the 存一笔 back side.
    // 短按记一笔；长按在按钮上方弹出快捷菜单（记一笔 / 自动续费）。
    AnimatedVisibility(
      visible = tab == Tab.Home && !savingSide,
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .navigationBarsPadding()
        .padding(end = 24.dp, bottom = 84.dp),
      enter = scaleIn(
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        initialScale = 0.8f,
      ) + fadeIn(tween(200)),
      exit = scaleOut(animationSpec = tween(160, easing = DsMotion.Exit), targetScale = 0.85f) +
        fadeOut(tween(140)),
    ) {
      Column(horizontalAlignment = Alignment.End) {
        AnimatedVisibility(
          visible = fabMenuOpen,
          enter = fadeIn(tween(150)) + scaleIn(
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 460f),
            initialScale = 0.82f,
            transformOrigin = TransformOrigin(1f, 1f),
          ),
          exit = fadeOut(tween(110)) + scaleOut(
            animationSpec = tween(140, easing = DsMotion.Exit),
            targetScale = 0.88f,
            transformOrigin = TransformOrigin(1f, 1f),
          ),
        ) {
          FabQuickMenu(
            subscriptionCount = Ledger.subscriptions.size,
            onAddTx = {
              fabMenuOpen = false
              showAdd = true
            },
            onOpenSubscriptions = {
              fabMenuOpen = false
              showSubscriptions = true
            },
          )
        }
        Spacer(Modifier.height(10.dp))
        val fabInteraction = remember { MutableInteractionSource() }
        Box(
          modifier = Modifier
            .size(52.dp)
            .pressScale(fabInteraction, 0.93f)
            .clip(CircleShape)
            .background(Ds.primary)
            .combinedClickable(
              interactionSource = fabInteraction,
              indication = null,
              onClickLabel = "记一笔",
              onLongClickLabel = "自动续费",
              onClick = {
                fabMenuOpen = false
                showAdd = true
              },
              onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                fabMenuOpen = !fabMenuOpen
              },
            ),
          contentAlignment = Alignment.Center,
        ) {
          DsIcon(DsIconKind.Plus, Color.White, Modifier.size(22.dp), strokeWidth = 2.2.dp)
        }
      }
    }

    // Sheets render above the dock/FAB and sample the same backdrop through Haze.
    // Each sheet owns its exit animation via close(); onDismiss clears the state afterwards.
    detailTx?.let { tx ->
      TxDetailSheet(
        tx = tx,
        haze = haze,
        onDismiss = { detailTx = null },
        onSave = { draft, ruleOn, confirmPending ->
          val canRule = draft.canRemember && draft.kind == TxKind.EXPENSE
          if (confirmPending) {
            val confirmed = Ledger.confirmPending(tx.id, draft.category, ruleOn && canRule)
            if (confirmed != null) {
              Ledger.updateTx(draft.copy(tag = confirmed.tag, confidence = confirmed.confidence))
            }
          } else {
            Ledger.updateTx(draft)
            if (canRule) {
              if (ruleOn) {
                Ledger.saveRule(Ledger.findRule(tx.merchant)?.merchant, tx.merchant, draft.category)
              } else {
                Ledger.findRule(tx.merchant)?.let { Ledger.setRuleEnabled(it.merchant, false) }
              }
            }
          }
        },
        onDelete = { Ledger.deleteTx(tx.id) },
      )
    }

    pickTx?.let { tx ->
      PendingCategorySheet(
        tx = tx,
        haze = haze,
        onDismiss = { pickTx = null },
        onConfirm = { category, remember ->
          Ledger.confirmPending(tx.id, category, remember)
        },
      )
    }

    if (showAdd) {
      AddTxSheet(
        haze = haze,
        onDismiss = { showAdd = false },
        onSave = { entry ->
          Ledger.addManual(entry)
          tab = Tab.Home
        },
      )
    }

    if (showSubscriptions) {
      SubscriptionSheet(
        subscriptions = Ledger.subscriptions,
        wallets = Ledger.wallets,
        haze = haze,
        onDismiss = { showSubscriptions = false },
        onSave = { id, name, cents, cycle, anchor, walletId, category, note, enabled ->
          Ledger.saveSubscription(id, name, cents, cycle, anchor, walletId, category, note, enabled)
        },
        onDelete = { id -> Ledger.deleteSubscription(id) },
      )
    }

    if (walletEditorOpen) {
      val editing = editingWallet
      val inUse = editing != null && Ledger.walletInUse(editing.id)
      val onlyOne = Ledger.wallets.size <= 1
      WalletEditorSheet(
        wallet = editing,
        haze = haze,
        onDismiss = {
          walletEditorOpen = false
          editingWallet = null
        },
        onSave = { name, kind, balanceCents ->
          if (editing == null) {
            Ledger.addWallet(name, kind, balanceCents ?: 0)
          } else {
            Ledger.updateWallet(editing.id, name, kind)
            // balanceCents == null 表示用户没动余额输入框：保持原余额，不做校准。
            if (balanceCents != null) Ledger.calibrateWallet(editing.id, balanceCents)
          }
        },
        onDelete = if (editing != null && !inUse && !onlyOne) {
          { Ledger.deleteWallet(editing.id) }
        } else null,
        deleteBlockedHint = when {
          editing == null -> null
          onlyOne -> "至少要留一个钱包"
          inUse -> "还有账目、存钱记录、定期存钱计划或自动续费在用这个钱包，先处理掉才能删"
          else -> null
        },
      )
    }

    if (showBudget) {
      BudgetSheet(
        currentCents = Ledger.budgetCents,
        haze = haze,
        onDismiss = { showBudget = false },
        onSave = { cents -> Ledger.setBudget(cents) },
      )
    }

    if (showCategories) {
      CategorySheet(
        haze = haze,
        onDismiss = { showCategories = false },
      )
    }

    if (goalSheetOpen) {
      SavingGoalSheet(
        currentName = Ledger.savingGoalName,
        currentCents = Ledger.savingGoalCents,
        haze = haze,
        onDismiss = { goalSheetOpen = false },
        onSave = { name, cents -> Ledger.setSavingGoal(name, cents) },
      )
    }

    detailSaving?.let { picked ->
      val live = Ledger.savings.firstOrNull { it.id == picked.id }
      if (live != null) {
        SavingDetailSheet(
          saving = live,
          haze = haze,
          onDismiss = { detailSaving = null },
          onDelete = { Ledger.deleteSaving(live.id) },
          onReturn = { Ledger.returnSaving(live.id) },
          onRedeposit = { Ledger.redepositSaving(live.id) },
        )
      }
    }

    planWalletId?.let { wid ->
      val wallet = Ledger.walletById(wid)
      if (wallet != null) {
        SavePlanSheet(
          wallet = wallet,
          plan = Ledger.planFor(wid),
          haze = haze,
          onDismiss = { planWalletId = null },
          onSave = { cents, cycle, monthDay, intervalDays ->
            Ledger.setSavePlan(wid, cents, cycle, monthDay, intervalDays)
          },
          onDelete = { Ledger.deleteSavePlan(wid) },
        )
      }
    }

    if (settlements.isNotEmpty()) {
      PlanSettlementSheet(
        settlements = settlements,
        haze = haze,
        onReturn = { savingId -> Ledger.returnSaving(savingId) },
        onDismiss = { Ledger.dismissNotices() },
      )
    }

    if (ruleEditorOpen) {
      val editing = editingRule
      RuleEditorSheet(
        initial = editing,
        haze = haze,
        onDismiss = {
          ruleEditorOpen = false
          editingRule = null
        },
        onSave = { merchant, category, income ->
          Ledger.saveRule(editing?.merchant, merchant, category, income)
        },
        onDelete = if (editing != null) {
          { Ledger.deleteRule(editing.merchant, editing.income) }
        } else null,
      )
    }

    if (showReceipts) {
      CustomersReceiptsSheet(
        haze = haze,
        initialTab = receiptsTab,
        onDismiss = { showReceipts = false },
      )
    }

    if (showDaybook) {
      DaybookSheet(
        haze = haze,
        onDismiss = { showDaybook = false },
        onQuickReceipt = {
          showDaybook = false
          showQuickReceipt = true
        },
      )
    }

    if (showQuickReceipt) {
      QuickReceiptSheet(
        haze = haze,
        onDismiss = { showQuickReceipt = false },
      )
    }

    if (statsCalendarOpen) {
      MonthCalendarPopup(
        txs = txs,
        haze = haze,
        dateState = statsDateState,
        onDismiss = { statsCalendarOpen = false },
      )
    }
  }
}

/**
 * 账本页 ↔ 存一笔页的 3D 翻面：同一张玻璃卡片绕 Y 轴翻 180°。
 * 前半程只画正面、后半程只画背面（90° 处切换）；翻面途中垫一层随角度淡入淡出的磨砂纸面，
 * 让页面读起来像一张被翻过去的卡片，而不是两组文字交叉淡化。
 * 角度只在 graphicsLayer 里读取，翻面动画不会逐帧重组页面内容。
 */
@Composable
private fun HomeFlip(
  flipped: Boolean,
  front: @Composable () -> Unit,
  back: @Composable () -> Unit,
) {
  val rotation = animateFloatAsState(
    targetValue = if (flipped) 180f else 0f,
    animationSpec = tween(640, easing = CubicBezierEasing(0.5f, 0f, 0.2f, 1f)),
    label = "homeFlip",
  )
  val showBack by remember { derivedStateOf { rotation.value >= 90f } }
  val sheetBrush = Brush.verticalGradient(
    listOf(Color(0xFFD7E3F7), Color(0xFFEEF4FC), Ds.canvas),
  )
  Box(Modifier.fillMaxSize()) {
    val renderingBack = showBack
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          val p = (rotation.value / 180f).coerceIn(0f, 1f)
          val dip = sin(p * Math.PI).toFloat()
          rotationY = if (renderingBack) rotation.value - 180f else rotation.value
          cameraDistance = 16f * density
          scaleX = 1f - 0.06f * dip
          scaleY = 1f - 0.06f * dip
        },
    ) {
      // 只在翻面过程中可见的磨砂纸面（落定后 alpha 为 0）。
      Box(
        Modifier
          .matchParentSize()
          .graphicsLayer {
            val p = (rotation.value / 180f).coerceIn(0f, 1f)
            alpha = (sin(p * Math.PI) * 0.94f).toFloat()
          }
          .background(sheetBrush),
      )
      // 正反两面始终保持组合，只把不显示的一面 alpha 置 0：翻面时输入框内容、滚动位置
      // 和搜索词都不会被销毁重建。显示中的一面吃掉触摸，隐藏的一面从无障碍树里移除。
      FlipFace(active = !renderingBack) { front() }
      FlipFace(active = renderingBack) { back() }
    }
  }
}

@Composable
private fun FlipFace(active: Boolean, content: @Composable () -> Unit) {
  Box(
    Modifier
      .fillMaxSize()
      .zIndex(if (active) 1f else 0f)
      .graphicsLayer { alpha = if (active) 1f else 0f }
      .then(
        if (active) {
          Modifier.pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent() } }
          }
        } else {
          Modifier.clearAndSetSemantics {}
        },
      ),
  ) { content() }
}

@Composable
private fun GlassBottomBar(
  selected: Tab,
  compact: Boolean,
  onSelect: (Tab) -> Unit,
  haze: HazeState,
  modifier: Modifier = Modifier,
) {
  val tabs = Tab.entries
  val pillShape = RoundedCornerShape(100.dp)
  // One shared spring drives both the slot widths and the sliding capsule, so the
  // cobalt pill glides between tabs while the old one collapses and the new one grows.
  val glide = spring<Float>(dampingRatio = 0.72f, stiffness = 360f)
  val glideDp = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.72f, stiffness = 360f)
  val stretch = remember { Animatable(1f) }
  var firstPass by remember { mutableStateOf(true) }
  LaunchedEffect(selected) {
    if (firstPass) {
      firstPass = false
      return@LaunchedEffect
    }
    stretch.animateTo(1.07f, tween(130, easing = FastOutSlowInEasing))
    stretch.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 320f))
  }
  // 存一笔页：自动 / 权限两个入口被往右「挤开」并收成 0 宽，dock 只剩账本和统计。
  val extra = animateFloatAsState(
    targetValue = if (compact) 0f else 1f,
    animationSpec = spring(dampingRatio = 0.84f, stiffness = 360f),
    label = "dockExtra",
  )

  Box(
    modifier = modifier
      .dsGlass(haze, pillShape, fill = Color.White.copy(alpha = 0.66f))
      .clip(pillShape)
      .padding(6.dp),
    contentAlignment = Alignment.Center,
  ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
      val gap = 2.dp
      val extraValue = extra.value.coerceIn(0f, 1f)
      // 4 个槽位的权重：折叠时两个入口收成 0（2.9），展开时 4 个全开（1.9 + 3 = 4.9）；
      // 中间值随 extra 线性插值。行内始终有 tabs.size - 1 个 gap。
      val totalWeight = 2.9f + 2f * extraValue
      val unit = (maxWidth - gap * (tabs.size - 1)) / totalWeight
      val active = selected.ordinal
      val pillLeft by animateDpAsState(
        targetValue = (unit + gap) * active,
        animationSpec = glideDp,
        label = "dockPillLeft",
      )
      val pillWidth by animateDpAsState(
        targetValue = unit * 1.9f,
        animationSpec = glideDp,
        label = "dockPillWidth",
      )

      // Sliding cobalt capsule — the only saturated element in the dock.
      Box(
        Modifier
          .offset(x = pillLeft)
          .size(pillWidth, maxHeight)
          .graphicsLayer {
            scaleX = stretch.value
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
          }
          .shadow(
            elevation = 9.dp,
            shape = pillShape,
            ambientColor = Ds.primary.copy(alpha = 0.5f),
            spotColor = Ds.primary.copy(alpha = 0.45f),
          )
          .clip(pillShape)
          .background(Ds.primary)
          .border(1.dp, Color.White.copy(alpha = 0.18f), pillShape),
      )

      Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
      ) {
        tabs.forEachIndexed { idx, t ->
          val isActive = t == selected
          val squeezed = compact && idx >= 2
          // iOS-style compact tab: unselected items are just an icon, the active one
          // stretches into the capsule that carries its label.
          val weight by animateFloatAsState(
            targetValue = if (squeezed) 0f else if (isActive) 1.9f else 1f,
            animationSpec = glide,
            label = "dockWeight$idx",
          )
          // 额外入口被挤出去：往右滑、收窄并淡出（父级圆角裁切，像被推进口袋边缘）。
          val push by animateFloatAsState(
            targetValue = if (squeezed) 1f else 0f,
            animationSpec = tween(300, easing = DsMotion.Emphasized),
            label = "dockPush$idx",
          )
          val contentColor by animateColorAsState(
            targetValue = if (isActive) Color.White else Ds.inkSoft,
            animationSpec = tween(if (isActive) 200 else 150),
            label = "dockTint",
          )
          val iconScale by animateFloatAsState(
            targetValue = if (isActive) 1.06f else 1f,
            animationSpec = spring(dampingRatio = 0.5f, stiffness = 380f),
            label = "dockIconScale",
          )

          Row(
            modifier = Modifier
              .weight(weight.coerceAtLeast(0.001f))
              .fillMaxHeight()
              .graphicsLayer {
                translationX = push * 46.dp.toPx()
                alpha = 1f - push
              }
              .clip(pillShape)
              .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !squeezed,
              ) { onSelect(t) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            DsIcon(
              kind = t.icon,
              tint = contentColor,
              modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                  scaleX = iconScale
                  scaleY = iconScale
                },
              strokeWidth = if (isActive) 2.0.dp else 1.7.dp,
            )
            AnimatedVisibility(
              visible = isActive,
              enter = fadeIn(tween(220, delayMillis = 80)) +
                expandHorizontally(tween(240), expandFrom = Alignment.Start),
              exit = fadeOut(tween(80)) + shrinkHorizontally(tween(140)),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(6.dp))
                Text(
                  text = t.label,
                  style = Ds.chip,
                  color = contentColor,
                  maxLines = 1,
                  softWrap = false,
                )
              }
            }
          }
        }
      }
    }
  }
}

/**
 * 长按首页 + 号弹出的快捷菜单：短按 + 已经是「记一笔」，长按把「记一笔」和「自动续费」摆出来，
 * 用户自己添加会员 / 订阅，到扣费日自动记一笔。
 */
@Composable
private fun FabQuickMenu(
  subscriptionCount: Int,
  onAddTx: () -> Unit,
  onOpenSubscriptions: () -> Unit,
) {
  Column(
    modifier = Modifier
      .width(276.dp)
      .shadow(
        elevation = 18.dp,
        shape = RoundedCornerShape(22.dp),
        ambientColor = Color(0x33121C31),
        spotColor = Color(0x40121C31),
      )
      .clip(RoundedCornerShape(22.dp))
      .background(Color.White.copy(alpha = 0.96f))
      .border(1.dp, Color.White, RoundedCornerShape(22.dp))
      .padding(6.dp),
  ) {
    FabMenuItem(
      title = "记一笔",
      subtitle = "支出 / 收入 / 转账",
      badge = null,
      isSubscription = false,
      onClick = onAddTx,
    )
    Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(1.dp).background(Ds.hairline))
    FabMenuItem(
      title = "自动续费",
      subtitle = "会员 / 订阅，到期自动记账",
      badge = if (subscriptionCount > 0) "$subscriptionCount 项" else null,
      isSubscription = true,
      onClick = onOpenSubscriptions,
    )
  }
}

@Composable
private fun FabMenuItem(
  title: String,
  subtitle: String,
  badge: String?,
  isSubscription: Boolean,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .clickable { onClick() }
      .padding(horizontal = 10.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(34.dp)
        .clip(RoundedCornerShape(11.dp))
        .background(Ds.primaryTint.copy(alpha = 0.55f)),
      contentAlignment = Alignment.Center,
    ) {
      DsIcon(
        kind = if (isSubscription) DsIconKind.Sparkle else DsIconKind.Plus,
        tint = Ds.primary,
        modifier = Modifier.size(15.dp),
        strokeWidth = 2.0.dp,
      )
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(text = title, style = Ds.captionStrong, color = Ds.ink, maxLines = 1)
      Spacer(Modifier.height(1.dp))
      Text(text = subtitle, style = Ds.micro, color = Ds.inkSoft, maxLines = 1)
    }
    if (badge != null) {
      Text(
        text = badge,
        style = Ds.micro,
        color = Ds.primary,
        modifier = Modifier
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.primaryTint.copy(alpha = 0.65f))
          .padding(horizontal = 7.dp, vertical = 2.dp),
      )
      Spacer(Modifier.width(4.dp))
    }
    DsIcon(DsIconKind.ChevronRight, Ds.inkSoft, Modifier.size(11.dp), strokeWidth = 1.9.dp)
  }
}
