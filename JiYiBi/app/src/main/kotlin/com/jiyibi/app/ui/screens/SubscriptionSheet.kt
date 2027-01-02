package com.jiyibi.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Categories
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.SubCycle
import com.jiyibi.app.ui.Subscription
import com.jiyibi.app.ui.Wallet
import com.jiyibi.app.ui.WalletKind
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.components.Hairline
import com.jiyibi.app.ui.components.HoldToConfirmPill
import com.jiyibi.app.ui.components.dsGlass
import com.jiyibi.app.ui.components.pressScale
import com.jiyibi.app.ui.dateFullLabel
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.parseYuanToCents
import com.jiyibi.app.ui.planWhenLabel
import com.jiyibi.app.ui.subFirstEpoch
import com.jiyibi.app.ui.subMonthlyCents
import com.jiyibi.app.ui.theme.Ds
import com.jiyibi.app.ui.weekdayName
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 自动续费（用户自己添加）：列表 + 编辑器共用一个玻璃面板。
 * 入口在首页右下角 + 号的长按快捷菜单里。
 */
@Composable
fun SubscriptionSheet(
  subscriptions: List<Subscription>,
  wallets: List<Wallet>,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (
    id: String?,
    name: String,
    amountCents: Int,
    cycle: SubCycle,
    anchorEpochMillis: Long,
    walletId: String,
    category: String,
    note: String,
    enabled: Boolean,
  ) -> Unit,
  onDelete: (String) -> Unit,
) {
  var editorOpen by remember { mutableStateOf(false) }
  var editingId by remember { mutableStateOf<String?>(null) }
  // 日历浮层：和面板共用 haze，卡片是同一套液态玻璃，盖在整个面板上方。
  var dateRequest by remember { mutableStateOf<SubDateRequest?>(null) }
  val editing = editingId?.let { id -> subscriptions.firstOrNull { it.id == id } }

  Box(Modifier.fillMaxSize()) {
    GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
      if (editorOpen) {
        // 编辑页里按返回键先回列表，而不是直接关掉整个面板。
        BackHandler {
          editorOpen = false
          editingId = null
        }
        SubEditor(
          initial = editing,
          wallets = wallets,
          onCancel = {
            editorOpen = false
            editingId = null
          },
          onSave = { id, name, cents, cycle, anchor, walletId, category, note, enabled ->
            onSave(id, name, cents, cycle, anchor, walletId, category, note, enabled)
            editorOpen = false
            editingId = null
          },
          onDelete = { id ->
            onDelete(id)
            editorOpen = false
            editingId = null
          },
          onOpenCalendar = { initial, cycle, onPick ->
            dateRequest = SubDateRequest(initial, cycle, onPick)
          },
          close = close,
        )
      } else {
        SubList(
          subscriptions = subscriptions,
          onAdd = {
            editingId = null
            editorOpen = true
          },
          onEdit = { sub ->
            editingId = sub.id
            editorOpen = true
          },
          close = close,
        )
      }
    }

    dateRequest?.let { req ->
      SubDateCalendarOverlay(
        initial = req.initial,
        cycle = req.cycle,
        haze = haze,
        onDismiss = { dateRequest = null },
        onPick = { picked ->
          req.onPick(picked)
          dateRequest = null
        },
      )
    }
  }
}

/** 打开「下次扣费日」日历的请求：起始日期、当前周期、选中后的回调。 */
private data class SubDateRequest(
  val initial: LocalDate,
  val cycle: SubCycle,
  val onPick: (LocalDate) -> Unit,
)

@Composable
private fun SubList(
  subscriptions: List<Subscription>,
  onAdd: () -> Unit,
  onEdit: (Subscription) -> Unit,
  close: () -> Unit,
) {
  SheetHeader(
    title = "自动续费",
    subtitle = "到扣费日自动记一笔支出，可随时修改或删除",
    onClose = close,
  )
  if (subscriptions.isEmpty()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(Ds.fieldFill)
        .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
      Text(text = "还没有添加自动续费", style = Ds.bodyStrong, color = Ds.ink)
      Spacer(Modifier.height(4.dp))
      Text(
        text = "例如视频会员、网盘、校园网等每月固定扣费。",
        style = Ds.small,
        color = Ds.inkSoft,
      )
    }
    Spacer(Modifier.height(16.dp))
    DarkPill(text = "＋ 添加自动续费", onClick = onAdd, modifier = Modifier.fillMaxWidth(), height = 50.dp)
    return
  }

  val active = subscriptions.filter { it.enabled }
  val monthly = active.sumOf { subMonthlyCents(it) }
  val soon = active.minByOrNull { it.nextEpochMillis }
  val sorted = subscriptions.sortedWith(
    compareBy<Subscription> { !it.enabled }.thenBy { it.cycle.ordinal }.thenBy { it.nextEpochMillis },
  )

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(Ds.harnessCard)
      .padding(horizontal = 18.dp, vertical = 16.dp),
  ) {
    Row(verticalAlignment = Alignment.Bottom) {
      Column(Modifier.weight(1f)) {
        Text(text = "每月大约", style = Ds.micro, color = Ds.onDarkMuted)
        Spacer(Modifier.height(4.dp))
        Text(
          text = "¥${yuan(monthly)}",
          style = Ds.displayMid.copy(fontSize = 32.sp, lineHeight = 36.sp),
          color = Color.White,
        )
      }
      Column(horizontalAlignment = Alignment.End) {
        Text(text = "${subscriptions.size} 项", style = Ds.captionStrong, color = Color.White)
        Spacer(Modifier.height(3.dp))
        Text(
          text = if (soon == null) "全部已停用" else "下次 ${planWhenLabel(soon.nextEpochMillis)}扣费",
          style = Ds.small,
          color = Ds.onDarkMuted,
        )
      }
    }
  }
  Spacer(Modifier.height(12.dp))
  Row(
    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = "已添加的自动续费", style = Ds.captionStrong, color = Ds.inkMuted)
    Spacer(Modifier.weight(1f))
    Text(text = "点一条可修改或删除", style = Ds.micro, color = Ds.inkSoft)
  }
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(Ds.fieldFill),
  ) {
    sorted.forEachIndexed { index, sub ->
      if (index > 0) Hairline(Modifier.padding(horizontal = 12.dp))
      SubRow(sub = sub, onClick = { onEdit(sub) })
    }
  }
  Spacer(Modifier.height(16.dp))
  DarkPill(text = "＋ 添加自动续费", onClick = onAdd, modifier = Modifier.fillMaxWidth(), height = 50.dp)
}

@Composable
private fun SubRow(sub: Subscription, onClick: () -> Unit) {
  val days = subDaysUntil(sub.nextEpochMillis)
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable { onClick() }
      .padding(horizontal = 12.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier
        .size(40.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(if (sub.enabled) Ds.primaryTint.copy(alpha = 0.55f) else Ds.track),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = sub.initial,
        style = Ds.bodyStrong,
        color = if (sub.enabled) Ds.headlineNavy else Ds.inkSoft,
      )
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(
        text = sub.name,
        style = Ds.captionStrong,
        color = if (sub.enabled) Ds.ink else Ds.inkSoft,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = buildString {
          append(sub.cycle.label)
          append(" · ")
          append(if (sub.enabled) "下次 ${planWhenLabel(sub.nextEpochMillis)}" else "已停用")
          append(" · ")
          append(Ledger.walletName(sub.walletId))
        },
        style = Ds.micro,
        color = Ds.inkSoft,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Spacer(Modifier.width(8.dp))
    Column(horizontalAlignment = Alignment.End) {
      Text(
        text = "¥${yuan(sub.amountCents)}",
        style = Ds.captionStrong,
        color = if (sub.enabled) Ds.headlineNavy else Ds.inkSoft,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = when {
          !sub.enabled -> "已停用"
          days <= 0 -> "今天扣费"
          days == 1 -> "明天扣费"
          else -> "$days 天后"
        },
        style = Ds.micro,
        color = if (sub.enabled && days <= 1) Ds.primary else Ds.inkSoft,
      )
    }
  }
}

@Composable
private fun SubEditor(
  initial: Subscription?,
  wallets: List<Wallet>,
  onCancel: () -> Unit,
  onSave: (
    id: String?,
    name: String,
    amountCents: Int,
    cycle: SubCycle,
    anchorEpochMillis: Long,
    walletId: String,
    category: String,
    note: String,
    enabled: Boolean,
  ) -> Unit,
  onDelete: (String) -> Unit,
  onOpenCalendar: (initial: LocalDate, cycle: SubCycle, onPick: (LocalDate) -> Unit) -> Unit,
  close: () -> Unit,
) {
  val focus = LocalFocusManager.current
  val key = initial?.id
  var name by remember(key) { mutableStateOf(initial?.name ?: "") }
  var amount by remember(key) { mutableStateOf(initial?.let { centsToPlain(it.amountCents) } ?: "") }
  var cycle by remember(key) { mutableStateOf(initial?.cycle ?: SubCycle.MONTHLY) }
  var pickedDate by remember(key) {
    mutableStateOf(initial?.let { localDate(it.nextEpochMillis) } ?: LocalDate.now().plusMonths(1))
  }
  var dateTouched by remember(key) { mutableStateOf(false) }
  var walletId by remember(key) {
    mutableStateOf(
      initial?.walletId?.takeIf { id -> wallets.any { it.id == id } }
        ?: wallets.firstOrNull { it.kind == WalletKind.WECHAT }?.id
        ?: wallets.firstOrNull()?.id.orEmpty(),
    )
  }
  var category by remember(key) { mutableStateOf(initial?.category ?: "其他") }
  var categoryTouched by remember(key) { mutableStateOf(initial != null) }
  var note by remember(key) { mutableStateOf(initial?.note ?: "") }
  var enabled by remember(key) { mutableStateOf(initial?.enabled ?: true) }

  val cents = parseYuanToCents(amount) ?: 0
  val valid = name.trim().isNotEmpty() && cents > 0 && walletId.isNotEmpty()
  // 没动过日期就沿用原来的排期锚点：改金额不会把 31 号的锚点改成 28 号。
  val anchorEpoch = if (initial != null && !dateTouched) initial.anchorEpochMillis else localDateMidnight(pickedDate)
  val previewNext = if (initial != null && !dateTouched && initial.cycle == cycle) {
    initial.nextEpochMillis
  } else {
    subFirstEpoch(anchorEpoch, cycle, System.currentTimeMillis())
  }

  SheetHeader(
    title = if (initial == null) "添加自动续费" else "编辑自动续费",
    subtitle = "到扣费日自动从钱包记一笔支出",
    onClose = close,
  )
  SheetLabel("名称")
  DsTextField(
    value = name,
    onValueChange = { v ->
      if (v.length <= 20) {
        name = v
        if (!categoryTouched) {
          val guess = Categories.guess(v)
          if (guess != "其他") category = guess
        }
      }
    },
    placeholder = "例如 视频会员、iCloud、校园网",
  )
  Spacer(Modifier.height(14.dp))
  SheetLabel("每次扣多少")
  AmountField(value = amount, onValueChange = { raw -> sanitizeAmount(raw)?.let { amount = it } })
  Spacer(Modifier.height(10.dp))
  PresetAmountRow(
    presets = listOf(6, 15, 25, 30),
    selectedCents = cents,
    onPick = { amount = it.toString() },
  )
  Spacer(Modifier.height(14.dp))
  SheetLabel("多久扣一次")
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    SubCycle.entries.forEach { c ->
      DsChip(
        text = c.label,
        selected = cycle == c,
        onClick = { cycle = c },
        modifier = Modifier.weight(1f),
      )
    }
  }
  Spacer(Modifier.height(14.dp))
  SheetLabel("下次扣费日")
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .clickable {
        focus.clearFocus()
        onOpenCalendar(pickedDate, cycle) { picked ->
          pickedDate = picked
          dateTouched = true
        }
      }
      .padding(horizontal = 14.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(
        text = "${pickedDate.monthValue} 月 ${pickedDate.dayOfMonth} 日 ${weekdayName(pickedDate)} · 点这里改日期",
        style = Ds.captionStrong,
        color = Ds.ink,
      )
    }
    Spacer(Modifier.width(8.dp))
    Text(text = subDueWord(previewNext), style = Ds.chip, color = Ds.primary)
  }
  Spacer(Modifier.height(14.dp))
  SheetLabel("从哪个钱包扣")
  WalletChipGrid(wallets = wallets, selectedId = walletId, onSelect = { walletId = it })
  Spacer(Modifier.height(14.dp))
  SheetLabel("分类")
  CategoryChipGrid(
    selected = category,
    onSelect = {
      category = it
      categoryTouched = true
    },
  )
  Spacer(Modifier.height(14.dp))
  SwitchLine(
    title = "到期自动记账",
    subtitle = "关掉后到点也不自动记，错过的周期不补记",
    checked = enabled,
    onCheckedChange = { enabled = it },
  )
  Spacer(Modifier.height(14.dp))
  SheetLabel("备注（可选）")
  DsTextField(
    value = note,
    onValueChange = { if (it.length <= 40) note = it },
    placeholder = "例如 自动续费，忘了取消",
    textStyle = Ds.caption,
  )
  Spacer(Modifier.height(12.dp))
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 14.dp, vertical = 11.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(text = "下次扣费", style = Ds.small, color = Ds.inkSoft)
      Spacer(Modifier.weight(1f))
      Text(
        text = "${dateFullLabel(previewNext)} · ${subDueWord(previewNext)}",
        style = Ds.captionStrong,
        color = Ds.ink,
      )
    }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(text = "扣费后自动记", style = Ds.small, color = Ds.inkSoft)
      Spacer(Modifier.weight(1f))
      Text(
        text = if (cents > 0) {
          "−¥${yuan(cents)} · ${Ledger.walletName(walletId, "钱包")} · ${Categories.short(category)}"
        } else {
          "先填金额"
        },
        style = Ds.captionStrong,
        color = if (cents > 0) Ds.ink else Ds.inkSoft,
      )
    }
  }
  Spacer(Modifier.height(16.dp))
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    if (initial != null) {
      HoldToConfirmPill(
        text = "按住删除",
        holdingText = "继续按住…",
        onConfirm = { onDelete(initial.id) },
        modifier = Modifier.weight(0.8f),
        height = 50.dp,
      )
    } else {
      GhostPill("取消", onClick = onCancel, modifier = Modifier.weight(0.75f), height = 50.dp)
    }
    DarkPill(
      text = if (initial == null) "添加" else "保存",
      onClick = {
        if (valid) {
          onSave(initial?.id, name.trim(), cents, cycle, anchorEpoch, walletId, category, note.trim(), enabled)
        }
      },
      modifier = Modifier.weight(1.25f),
      height = 50.dp,
      enabled = valid,
    )
  }
}

private fun localDateMidnight(date: LocalDate): Long =
  date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun subDaysUntil(epoch: Long): Int {
  val today = LocalDate.now()
  return ChronoUnit.DAYS.between(today, localDate(epoch)).coerceAtLeast(0L).toInt()
}

/** 今天 / 明天 / 还有 N 天。 */
private fun subDueWord(epoch: Long): String {
  val d = subDaysUntil(epoch)
  return when {
    d <= 0 -> "今天"
    d == 1 -> "明天"
    else -> "还有 $d 天"
  }
}

/**
 * 「下次扣费日」日历浮层：和面板共用同一层 haze 的液态玻璃卡片，沿用统计页小日历的
 * 切月动效与配色（钴蓝选中、今天细环、小月落到月底）；只能选今天及以后，
 * 底部给「今天」和按当前周期顺延的快捷日期。
 */
@Composable
private fun SubDateCalendarOverlay(
  initial: LocalDate,
  cycle: SubCycle,
  haze: HazeState,
  onDismiss: () -> Unit,
  onPick: (LocalDate) -> Unit,
) {
  val today = LocalDate.now()
  val thisMonth = YearMonth.from(today)
  val selectedDate = initial.takeIf { !it.isBefore(today) }
  var month by remember { mutableStateOf(YearMonth.from(selectedDate ?: today)) }
  var shown by remember { mutableStateOf(false) }
  var closing by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(Unit) { shown = true }

  fun closeThen(after: () -> Unit) {
    if (closing) return
    closing = true
    shown = false
    scope.launch {
      delay(170)
      after()
    }
  }

  BackHandler { closeThen(onDismiss) }

  Box(Modifier.fillMaxSize()) {
    AnimatedVisibility(
      visible = shown,
      enter = fadeIn(tween(160, easing = DsMotion.Emphasized)),
      exit = fadeOut(tween(130, easing = DsMotion.Exit)),
    ) {
      Box(
        Modifier
          .fillMaxSize()
          .background(Color(0x33101820))
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) { closeThen(onDismiss) },
      )
    }

    val shape = RoundedCornerShape(28.dp)
    AnimatedVisibility(
      visible = shown,
      modifier = Modifier.align(Alignment.Center).padding(horizontal = 22.dp),
      enter = scaleIn(
        initialScale = 0.86f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
      ) + fadeIn(tween(160, easing = DsMotion.Emphasized)),
      exit = scaleOut(
        targetScale = 0.92f,
        animationSpec = tween(150, easing = DsMotion.Exit),
      ) + fadeOut(tween(110)),
    ) {
      Column(
        modifier = Modifier
          .width(318.dp)
          .shadow(
            elevation = 24.dp,
            shape = shape,
            ambientColor = Color(0x33244B8E),
            spotColor = Color(0x38244B8E),
          )
          .dsGlass(haze, shape, fill = Color.White.copy(alpha = 0.86f))
          .clip(shape)
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) {}
          .padding(bottom = 12.dp),
      ) {
        // 标题 + 关闭（和 SheetHeader 同款的圆形关闭钮）
        Row(
          modifier = Modifier.padding(start = 18.dp, end = 12.dp).padding(top = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(text = "选择下次扣费日", style = Ds.title, color = Ds.ink)
            Spacer(Modifier.height(1.dp))
            Text(text = "只选今天或以后 · 选完自动回到表单", style = Ds.micro, color = Ds.inkSoft)
          }
          Box(
            modifier = Modifier
              .size(32.dp)
              .clip(CircleShape)
              .background(Ds.fieldFill)
              .clickable { closeThen(onDismiss) },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(DsIconKind.Close, Ds.inkMuted, Modifier.size(14.dp), strokeWidth = 2.0.dp)
          }
        }

        // 月份切换：不能翻到本月之前，最多往后翻 10 年。
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp)
            .padding(top = 6.dp, bottom = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val canPrev = month > thisMonth
          Box(
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .clickable(enabled = canPrev) { month = month.minusMonths(1) },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(
              DsIconKind.ChevronLeft,
              if (canPrev) Ds.inkMuted else Ds.inkSoft.copy(alpha = 0.35f),
              Modifier.size(13.dp),
              strokeWidth = 2.0.dp,
            )
          }
          Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            AnimatedContent(
              targetState = month,
              transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(tween(180, easing = DsMotion.Emphasized)) + slideInVertically { it * dir / 3 })
                  .togetherWith(fadeOut(tween(120)) + slideOutVertically { -it * dir / 3 })
              },
              label = "subCalHeader",
            ) { m ->
              Text(
                text = "${m.year} 年 ${m.monthValue} 月",
                style = Ds.captionStrong.copy(fontSize = 15.sp),
                color = Ds.inkStrong,
                maxLines = 1,
              )
            }
          }
          val canNext = month < thisMonth.plusYears(10)
          Box(
            modifier = Modifier
              .size(36.dp)
              .clip(CircleShape)
              .clickable(enabled = canNext) { month = month.plusMonths(1) },
            contentAlignment = Alignment.Center,
          ) {
            DsIcon(
              DsIconKind.ChevronRight,
              if (canNext) Ds.inkMuted else Ds.inkSoft.copy(alpha = 0.35f),
              Modifier.size(13.dp),
              strokeWidth = 2.0.dp,
            )
          }
        }

        // 周一 ~ 周日表头
        Row(modifier = Modifier.padding(horizontal = 14.dp).padding(vertical = 4.dp)) {
          listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
            Box(Modifier.weight(1f).height(22.dp), contentAlignment = Alignment.Center) {
              Text(text = label, style = Ds.micro, color = Ds.inkSoft)
            }
          }
        }

        // 日期网格：切月时按方向同轴滑入滑出。
        Box(Modifier.padding(horizontal = 14.dp)) {
          AnimatedContent(
            targetState = month,
            transitionSpec = {
              val dir = if (targetState > initialState) 1 else -1
              (slideInHorizontally(tween(260, easing = DsMotion.Emphasized)) { it * dir / 3 } +
                fadeIn(tween(180, delayMillis = 30, easing = DsMotion.Emphasized)))
                .togetherWith(
                  slideOutHorizontally(tween(190, easing = DsMotion.Emphasized)) { -it * dir / 3 } +
                    fadeOut(tween(120)),
                )
            },
            label = "subCalGrid",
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
                      SubCalendarDay(
                        date = date,
                        today = today,
                        selected = date == selectedDate,
                        modifier = Modifier.weight(1f),
                        onClick = { closeThen { onPick(date) } },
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
          modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val quick = cycleQuickDate(today, cycle)
          SubQuickChip(
            text = "今天",
            selected = selectedDate == today,
            onClick = { closeThen { onPick(today) } },
          )
          Spacer(Modifier.width(8.dp))
          SubQuickChip(
            text = cycleQuickLabel(cycle),
            selected = selectedDate == quick,
            onClick = { closeThen { onPick(quick) } },
          )
          Spacer(Modifier.weight(1f))
          if (selectedDate != null) {
            Text(
              text = "${selectedDate.monthValue} 月 ${selectedDate.dayOfMonth} 日",
              style = Ds.micro,
              color = Ds.inkSoft,
            )
          }
        }
      }
    }
  }
}

/** 按当前扣费周期从今天顺延的下一个快捷日期。 */
private fun cycleQuickDate(today: LocalDate, cycle: SubCycle): LocalDate = when (cycle) {
  SubCycle.WEEKLY -> today.plusWeeks(1)
  SubCycle.MONTHLY -> today.plusMonths(1)
  SubCycle.QUARTERLY -> today.plusMonths(3)
  SubCycle.YEARLY -> today.plusYears(1)
}

private fun cycleQuickLabel(cycle: SubCycle): String = when (cycle) {
  SubCycle.WEEKLY -> "一周后"
  SubCycle.MONTHLY -> "下月今天"
  SubCycle.QUARTERLY -> "3 个月后"
  SubCycle.YEARLY -> "明年今天"
}

@Composable
private fun SubQuickChip(text: String, selected: Boolean, onClick: () -> Unit) {
  Box(
    modifier = Modifier
      .height(30.dp)
      .clip(RoundedCornerShape(100.dp))
      .background(if (selected) Ds.primary else Ds.primaryTint.copy(alpha = 0.55f))
      .clickable { onClick() }
      .padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = Ds.chip, color = if (selected) Color.White else Ds.primary)
  }
}

@Composable
private fun SubCalendarDay(
  date: LocalDate,
  today: LocalDate,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val enabled = !date.isBefore(today)
  val isSelected = selected && enabled
  val isToday = date == today
  val bg by animateColorAsState(
    targetValue = if (isSelected) Ds.primary else Color.Transparent,
    animationSpec = tween(DsMotion.FAST_MS),
    label = "subDayBg",
  )
  val fg by animateColorAsState(
    targetValue = when {
      isSelected -> Color.White
      !enabled -> Ds.inkSoft.copy(alpha = 0.3f)
      isToday -> Ds.primary
      else -> Ds.ink
    },
    animationSpec = tween(DsMotion.FAST_MS),
    label = "subDayFg",
  )
  val interaction = remember { MutableInteractionSource() }
  Box(
    modifier.height(40.dp),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .size(31.dp)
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
  }
}
