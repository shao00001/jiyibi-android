package com.jiyibi.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Categories
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.ManualEntry
import com.jiyibi.app.ui.PlanSettlement
import com.jiyibi.app.ui.Rule
import com.jiyibi.app.ui.SaveCycle
import com.jiyibi.app.ui.SavePlan
import com.jiyibi.app.ui.Saving
import com.jiyibi.app.ui.Tag
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.Wallet
import com.jiyibi.app.ui.WalletKind
import com.jiyibi.app.ui.nextPlanEpoch
import com.jiyibi.app.ui.txTitle
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsMotion
import com.jiyibi.app.ui.components.DsSwitch
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.components.HoldToConfirmPill
import com.jiyibi.app.ui.components.dsGlass
import com.jiyibi.app.ui.theme.Ds
import com.jiyibi.app.ui.dateFullLabel
import com.jiyibi.app.ui.dayLabel
import com.jiyibi.app.ui.formatClock
import com.jiyibi.app.ui.parseYuanToCents
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Shared Haze glass bottom sheet. Every sheet in the app (add / detail / rules / budget)
 * sits on this scaffold so radius, handle, spacing, buttons and motion stay identical:
 * soft spring rise from the bottom, scrim fade, and a quick 200ms accelerated drop on close.
 */
@Composable
internal fun GlassSheet(
  haze: HazeState,
  onDismiss: () -> Unit,
  content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
  var shown by remember { mutableStateOf(false) }
  var closing by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val close: () -> Unit = {
    if (!closing) {
      closing = true
      shown = false
      scope.launch {
        delay(220)
        onDismiss()
      }
    }
  }
  LaunchedEffect(Unit) { shown = true }
  BackHandler(onBack = close)

  Box(Modifier.fillMaxSize()) {
    AnimatedVisibility(
      visible = shown,
      enter = fadeIn(tween(DsMotion.FAST_MS + 40)),
      exit = fadeOut(tween(DsMotion.FAST_MS)),
    ) {
      Box(
        Modifier
          .fillMaxSize()
          .background(Color(0x33101820))
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) { close() },
      )
    }
    AnimatedVisibility(
      visible = shown,
      // 内容比屏幕高的面板（表单类）最高只到状态栏下方，标题不会被时钟盖住。
      modifier = Modifier.align(Alignment.BottomCenter).statusBarsPadding(),
      enter = slideInVertically(
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 380f),
        initialOffsetY = { it },
      ) + fadeIn(tween(160)),
      exit = slideOutVertically(
        animationSpec = tween(200, easing = DsMotion.Exit),
        targetOffsetY = { it },
      ) + fadeOut(tween(140)),
    ) {
      Column(
        modifier = Modifier
          .imePadding()
          .padding(horizontal = 10.dp)
          .padding(bottom = 14.dp)
          .fillMaxWidth()
          .dsGlass(haze, RoundedCornerShape(30.dp), fill = Color.White.copy(alpha = 0.84f))
          .padding(horizontal = 18.dp)
          .padding(top = 10.dp, bottom = 16.dp)
          .verticalScroll(rememberScrollState()),
      ) {
        Box(
          Modifier
            .align(Alignment.CenterHorizontally)
            .size(36.dp, 4.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0xFFD5DDE9)),
        )
        Spacer(Modifier.height(12.dp))
        content(close)
      }
    }
  }
}

@Composable
internal fun SheetHeader(title: String, subtitle: String? = null, onClose: (() -> Unit)? = null) {
  Row(verticalAlignment = Alignment.Top) {
    Column(Modifier.weight(1f)) {
      Text(text = title, style = Ds.title, color = Ds.ink)
      if (subtitle != null) {
        Spacer(Modifier.height(2.dp))
        Text(text = subtitle, style = Ds.small, color = Ds.inkSoft)
      }
    }
    if (onClose != null) {
      Box(
        Modifier
          .size(32.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.fieldFill)
          .clickable { onClose() },
        contentAlignment = Alignment.Center,
      ) {
        DsIcon(DsIconKind.Close, Ds.inkMuted, Modifier.size(14.dp), strokeWidth = 2.0.dp)
      }
    }
  }
  Spacer(Modifier.height(14.dp))
}

@Composable
internal fun SheetLabel(text: String, modifier: Modifier = Modifier) {
  Text(text = text, style = Ds.captionStrong, color = Ds.inkMuted, modifier = modifier.padding(bottom = 8.dp))
}

/** Keep only a sane decimal amount while typing. */
private val amountPattern = Regex("""\d{0,7}(\.\d{0,2})?""")

internal fun sanitizeAmount(raw: String): String? {
  if (raw.isEmpty()) return ""
  if (!amountPattern.matches(raw)) return null
  return raw
}

@Composable
internal fun SwitchLine(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 14.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(text = title, style = Ds.captionStrong, color = Ds.ink)
      Spacer(Modifier.height(2.dp))
      Text(text = subtitle, style = Ds.micro, color = Ds.inkSoft)
    }
    Spacer(Modifier.width(10.dp))
    DsSwitch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

// ---------- 单笔详情 ----------

@Composable
fun TxDetailSheet(
  tx: Tx,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (draft: Tx, ruleOn: Boolean, confirmPending: Boolean) -> Unit,
  onDelete: () -> Unit,
) {
  val wallets = Ledger.wallets
  var category by remember(tx.id) { mutableStateOf(tx.category) }
  var walletId by remember(tx.id) {
    mutableStateOf(tx.walletId.ifEmpty { Ledger.defaultWalletId(tx.channel) })
  }
  var toWalletId by remember(tx.id) { mutableStateOf(tx.toWalletId) }
  var peer by remember(tx.id) { mutableStateOf(tx.peer) }
  var remark by remember(tx.id) { mutableStateOf(tx.remark) }
  var ruleOn by remember(tx.id) {
    val existing = Ledger.findRule(tx.merchant)
    mutableStateOf(existing?.enabled ?: false)
  }
  val ruleAllowed = tx.canRemember
  val pending = tx.tag == Tag.PENDING
  val internal = tx.isInternalTransfer
  val external = tx.isExternalTransfer
  val transferOk = !internal || (toWalletId.isNotEmpty() && toWalletId != walletId)
  val amountText = when {
    tx.kind == TxKind.INCOME -> (if (tx.amountCents < 0) "-" else "+") + yuan(kotlin.math.abs(tx.amountCents))
    internal -> "¥${yuan(tx.amountCents)}"
    else -> "-${yuan(kotlin.math.abs(tx.amountCents))}"
  }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Ds.glass),
        contentAlignment = Alignment.Center,
      ) {
        Text(text = tx.initial, style = Ds.title, color = Ds.ink)
      }
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(
          text = amountText,
          style = Ds.displayMid.copy(fontSize = 30.sp, lineHeight = 36.sp),
          color = if (tx.kind == TxKind.INCOME) Ds.primary else Ds.headlineNavy,
        )
        Text(
          text = if (internal) "钱包互转 · ${dateFullLabel(tx.epochMillis)} ${formatClock(tx.epochMillis)}"
          else "${txTitle(tx)} · ${dateFullLabel(tx.epochMillis)} ${formatClock(tx.epochMillis)}",
          style = Ds.small,
          color = Ds.inkSoft,
          maxLines = 1,
        )
      }
    }
    Spacer(Modifier.height(16.dp))

    if (internal) {
      SheetLabel("转出钱包")
      WalletChipGrid(
        wallets = wallets,
        selectedId = walletId,
        onSelect = { picked ->
          walletId = picked
          if (toWalletId == picked) {
            toWalletId = wallets.firstOrNull { it.id != picked }?.id ?: ""
          }
        },
      )
      Spacer(Modifier.height(14.dp))
      SheetLabel("转入钱包")
      WalletChipGrid(
        wallets = wallets.filter { it.id != walletId },
        selectedId = toWalletId,
        onSelect = { toWalletId = it },
      )
      Spacer(Modifier.height(14.dp))
    } else {
      if (external) {
        SheetLabel("转给谁")
        DsTextField(
          value = peer,
          onValueChange = { if (it.length <= 12) peer = it },
          placeholder = "对方名字，比如 张三",
        )
        Spacer(Modifier.height(14.dp))
      } else {
        SheetLabel("分类")
        CategoryChipGrid(
          selected = category,
          onSelect = { category = it },
          categories = if (tx.kind == TxKind.INCOME) Ledger.incomeCategories else Ledger.expenseCategories,
        )
        Spacer(Modifier.height(14.dp))
      }

      SheetLabel(if (external) "转出钱包" else "钱包")
      WalletChipGrid(wallets, walletId, { picked ->
        walletId = picked
        if (external && toWalletId == picked) toWalletId = ""
      })
      Spacer(Modifier.height(14.dp))
    }

    SheetLabel("备注")
    DsTextField(
      value = remark,
      onValueChange = { if (it.length <= 40) remark = it },
      placeholder = "加一句话，比如和谁一起吃的",
      textStyle = Ds.caption,
    )
    Spacer(Modifier.height(14.dp))

    if (!internal && !external && ruleAllowed && tx.kind == TxKind.EXPENSE) {
      val existing = Ledger.findRule(tx.merchant)
      SwitchLine(
        title = "同商户都这样记",
        subtitle = if (ruleOn) "${tx.merchant} → $category"
        else if (existing != null) "规则已暂停，打开后恢复自动入账" else "打开后记住这个商户",
        checked = ruleOn,
        onCheckedChange = { ruleOn = it },
      )
      Spacer(Modifier.height(12.dp))
    }

    Text(
      text = "来源：${tx.source} · 置信度 ${tx.confidence}%",
      style = Ds.micro,
      color = Ds.inkSoft,
      modifier = Modifier.padding(bottom = 12.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      HoldToConfirmPill(
        text = "按住删除",
        holdingText = "继续按住…",
        onConfirm = {
          onDelete()
          close()
        },
        modifier = Modifier.weight(0.8f),
        height = 48.dp,
      )
      DarkPill(
        text = if (pending) "确认入账" else "保存",
        enabled = transferOk,
        onClick = {
          val picked = Ledger.walletById(walletId)
          val cleanPeer = peer.trim()
          val draft = tx.copy(
            category = if (internal || external) Categories.TRANSFER else category,
            walletId = walletId,
            toWalletId = if (internal) toWalletId else "",
            peer = if (external) cleanPeer else tx.peer,
            account = picked?.name ?: tx.account,
            channel = picked?.kind?.channel ?: tx.channel,
            merchant = if (external && cleanPeer.isNotEmpty()) "转给 $cleanPeer" else tx.merchant,
            remark = remark.trim(),
          )
          onSave(draft, ruleAllowed && ruleOn, pending)
          close()
        },
        modifier = Modifier.weight(1.3f),
        height = 48.dp,
      )
    }
  }
}

// ---------- 手动记一笔 ----------

@Composable
fun AddTxSheet(
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (ManualEntry) -> Unit,
) {
  val wallets = Ledger.wallets
  val firstWallet = wallets.firstOrNull()?.id ?: ""
  var kind by remember { mutableStateOf(TxKind.EXPENSE) }
  var amount by remember { mutableStateOf("") }
  var merchant by remember { mutableStateOf("") }
  var category by remember { mutableStateOf(Ledger.expenseCategories.firstOrNull() ?: "其他") }
  var incomeCategory by remember { mutableStateOf(Ledger.incomeCategories.firstOrNull() ?: "其他") }
  var walletId by remember {
    mutableStateOf(wallets.firstOrNull { it.kind == WalletKind.WECHAT }?.id ?: firstWallet)
  }
  var toWalletId by remember { mutableStateOf(wallets.firstOrNull { it.id != walletId }?.id ?: "") }
  var targetPerson by remember { mutableStateOf(false) }
  var peer by remember { mutableStateOf("") }
  var remark by remember { mutableStateOf("") }
  var categoryTouched by remember { mutableStateOf(false) }
  val cents = parseYuanToCents(amount) ?: 0
  val transferOk = targetPerson || (toWalletId.isNotEmpty() && toWalletId != walletId)
  val valid = cents > 0 && (kind != TxKind.TRANSFER || transferOk)

  fun switchKind(next: TxKind) {
    if (next == kind) return
    kind = next
    merchant = ""
    categoryTouched = false
    if (next == TxKind.TRANSFER && toWalletId == walletId) {
      toWalletId = wallets.firstOrNull { it.id != walletId }?.id ?: ""
    }
  }

  val fromWallet = wallets.firstOrNull { it.id == walletId }
  val afterCents = when (kind) {
    TxKind.INCOME -> Ledger.balanceCents(walletId) + cents
    else -> Ledger.balanceCents(walletId) - cents
  }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "记一笔",
      subtitle = when (kind) {
        TxKind.EXPENSE -> "手动补一笔"
        TxKind.INCOME -> "收到的钱记这里"
        TxKind.TRANSFER -> "钱包互转不算支出，转给别人算"
      },
      onClose = close,
    )
    KindTabs(selected = kind, onSelect = { switchKind(it) })
    Spacer(Modifier.height(12.dp))
    AmountField(value = amount, onValueChange = { raw ->
      sanitizeAmount(raw)?.let { amount = it }
    })
    if (cents > 0 && fromWallet != null) {
      Spacer(Modifier.height(8.dp))
      Text(
        text = when (kind) {
          TxKind.INCOME -> "${fromWallet.name} 入账后还剩 ¥${yuan(afterCents)}"
          else -> "${fromWallet.name} 这笔之后还剩 ¥${yuan(afterCents)}"
        },
        style = Ds.micro,
        color = if (afterCents < 0) Ds.danger else Ds.inkSoft,
      )
    }
    Spacer(Modifier.height(14.dp))

    when (kind) {
      TxKind.TRANSFER -> {
        SheetLabel("从")
        WalletChipGrid(
          wallets = wallets,
          selectedId = walletId,
          onSelect = { picked ->
            walletId = picked
            if (toWalletId == picked) toWalletId = wallets.firstOrNull { it.id != picked }?.id ?: ""
          },
        )
        Spacer(Modifier.height(14.dp))
        SheetLabel("到")
        WalletChipGrid(
          wallets = wallets.filter { it.id != walletId },
          selectedId = if (targetPerson) "__person__" else toWalletId,
          onSelect = { picked ->
            if (picked == "__person__") {
              targetPerson = true
            } else {
              targetPerson = false
              toWalletId = picked
            }
          },
          extraOption = "__person__" to "其他人",
        )
        if (targetPerson) {
          Spacer(Modifier.height(12.dp))
          SheetLabel("转给谁")
          DsTextField(
            value = peer,
            onValueChange = { if (it.length <= 12) peer = it },
            placeholder = "对方名字，比如 张三",
          )
        }
        Spacer(Modifier.height(14.dp))
        SheetLabel("备注（可选）")
        DsTextField(
          value = remark,
          onValueChange = { if (it.length <= 40) remark = it },
          placeholder = "例如 这周零花、AA 火锅",
          textStyle = Ds.caption,
        )
      }
      TxKind.EXPENSE, TxKind.INCOME -> {
        SheetLabel(if (kind == TxKind.INCOME) "来源 / 名字" else "商户 / 用途")
        DsTextField(
          value = merchant,
          onValueChange = { v ->
            if (v.length <= 20) {
              merchant = v
              if (kind == TxKind.EXPENSE && !categoryTouched) {
                val guess = Categories.guess(v)
                if (guess != "其他") category = guess
              }
            }
          },
          placeholder = if (kind == TxKind.INCOME) "例如 爸妈转的生活费、家教兼职" else "例如 老三食堂、地铁",
        )
        Spacer(Modifier.height(14.dp))
        SheetLabel("分类")
        if (kind == TxKind.INCOME) {
          CategoryChipGrid(
            selected = incomeCategory,
            onSelect = { incomeCategory = it },
            categories = Ledger.incomeCategories,
          )
        } else {
          CategoryChipGrid(
            selected = category,
            onSelect = { category = it; categoryTouched = true },
            categories = Ledger.expenseCategories,
          )
        }
        Spacer(Modifier.height(14.dp))
        SheetLabel("钱包")
        WalletChipGrid(wallets, walletId, { walletId = it })
        Spacer(Modifier.height(14.dp))
        SheetLabel("备注（可选）")
        DsTextField(
          value = remark,
          onValueChange = { if (it.length <= 40) remark = it },
          placeholder = "加一句话",
          textStyle = Ds.caption,
        )
      }
    }
    Spacer(Modifier.height(16.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      DarkPill(
        text = "记下来",
        onClick = {
          if (valid) {
            val entry = when (kind) {
              TxKind.EXPENSE -> ManualEntry(
                kind = TxKind.EXPENSE,
                amountCents = cents,
                merchant = merchant.trim(),
                category = category,
                walletId = walletId,
                remark = remark.trim(),
              )
              TxKind.INCOME -> ManualEntry(
                kind = TxKind.INCOME,
                amountCents = cents,
                merchant = merchant.trim(),
                category = incomeCategory,
                walletId = walletId,
                remark = remark.trim(),
              )
              TxKind.TRANSFER -> if (targetPerson) ManualEntry(
                kind = TxKind.TRANSFER,
                amountCents = cents,
                merchant = "",
                category = Categories.TRANSFER,
                walletId = walletId,
                toWalletId = "",
                peer = peer.trim(),
                remark = remark.trim(),
              ) else ManualEntry(
                kind = TxKind.TRANSFER,
                amountCents = cents,
                merchant = "",
                category = Categories.TRANSFER,
                walletId = walletId,
                toWalletId = toWalletId,
                remark = remark.trim(),
              )
            }
            onSave(entry)
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

// ---------- 钱包编辑 / 新钱包 ----------

@Composable
fun WalletEditorSheet(
  wallet: Wallet?,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (name: String, kind: WalletKind, balanceCents: Int?) -> Unit,
  onDelete: (() -> Unit)? = null,
  deleteBlockedHint: String? = null,
) {
  val existing = wallet != null
  val currentBalance = wallet?.let { Ledger.balanceCents(it.id) } ?: 0
  val txCount = wallet?.let { w ->
    Ledger.txs.count { it.walletId == w.id || it.toWalletId == w.id } +
      Ledger.savings.count { it.walletId == w.id }
  } ?: 0
  var name by remember(wallet?.id) { mutableStateOf(wallet?.name ?: "") }
  var kind by remember(wallet?.id) { mutableStateOf(wallet?.kind ?: WalletKind.OTHER) }
  // 编辑已有钱包时，只有用户真的改了余额输入框才重新校准；否则只改名/类型不会碰余额
  // （透支钱包余额本来是负数，输入框里显示不出来，不能被当成 0 校准掉）。
  var balanceTouched by remember(wallet?.id) { mutableStateOf(false) }
  var balance by remember(wallet?.id) {
    mutableStateOf(if (existing && currentBalance >= 0) centsToPlain(currentBalance) else "")
  }
  val balanceCents = if (balance.isBlank()) 0 else (parseYuanToCents(balance) ?: 0)
  val nameTaken = Ledger.wallets.any { it.id != wallet?.id && it.name.equals(name.trim(), ignoreCase = true) }
  val valid = name.trim().isNotEmpty() && !nameTaken

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = if (existing) "编辑钱包" else "新钱包",
      subtitle = if (existing) "这个钱包有 $txCount 笔记录，现在还剩 ¥${yuan(currentBalance)}"
      else "起个名字并选择类型",
      onClose = close,
    )
    SheetLabel("名字")
    DsTextField(
      value = name,
      onValueChange = { if (it.length <= 12) name = it },
      placeholder = "例如 微信零钱、招行卡、校园卡",
      trailing = if (nameTaken) {
        { Text("重名了", style = Ds.micro, color = Ds.danger) }
      } else null,
    )
    Spacer(Modifier.height(14.dp))
    SheetLabel("类型")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      WalletKind.entries.toList().chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          row.forEach { k -> DsChip(k.label, kind == k, { kind = k }, Modifier.weight(1f)) }
          repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
    Spacer(Modifier.height(14.dp))
    SheetLabel(if (existing) "现在还剩多少" else "里面有多少钱（选填）")
    AmountField(value = balance, onValueChange = { raw ->
      sanitizeAmount(raw)?.let {
        balance = it
        balanceTouched = true
      }
    })
    Spacer(Modifier.height(8.dp))
    Text(
      text = if (existing) {
        if (currentBalance < 0) "现在透支 ¥${yuan(currentBalance)}，按实际余额填一下就能校准。"
        else "按实际余额校准，之前记的账不动。"
      } else "钱包里现在有多少钱（选填）。",
      style = Ds.micro,
      color = Ds.inkSoft,
    )
    Spacer(Modifier.height(16.dp))
    if (deleteBlockedHint != null) {
      Text(
        text = deleteBlockedHint,
        style = Ds.micro,
        color = Ds.inkSoft,
        modifier = Modifier.padding(bottom = 10.dp),
      )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (onDelete != null) {
        HoldToConfirmPill(
          text = "按住删除",
          holdingText = "继续按住…",
          onConfirm = {
            onDelete()
            close()
          },
          modifier = Modifier.weight(0.8f),
          height = 50.dp,
        )
      } else {
        GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      }
      DarkPill(
        text = if (existing) "保存" else "添加钱包",
        onClick = {
          if (valid) {
            onSave(name.trim(), kind, when {
              existing -> if (balanceTouched) balanceCents else null
              else -> balanceCents
            })
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

// ---------- 待确认交易改分类 ----------

@Composable
fun PendingCategorySheet(
  tx: Tx,
  haze: HazeState,
  onDismiss: () -> Unit,
  onConfirm: (category: String, remember: Boolean) -> Unit,
) {
  var category by remember(tx.id) { mutableStateOf(tx.category) }
  val ruleAllowed = tx.canRemember
  var rememberRule by remember(tx.id) { mutableStateOf(ruleAllowed) }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "改一下分类",
      subtitle = "${tx.merchant} · ¥${yuan(kotlin.math.abs(tx.amountCents))} · ${dayLabel(tx.epochMillis)} ${formatClock(tx.epochMillis)}",
      onClose = close,
    )
    SheetLabel("这笔算作什么")
    CategoryChipGrid(
      selected = category,
      onSelect = { category = it },
      categories = if (tx.kind == TxKind.INCOME) Ledger.incomeCategories else Ledger.expenseCategories,
    )
    Spacer(Modifier.height(14.dp))
    if (ruleAllowed) {
      SwitchLine(
        title = "记住「${tx.merchant}」",
        subtitle = "以后直接记到 ${Categories.short(category)}，不再弹窗",
        checked = rememberRule,
        onCheckedChange = { rememberRule = it },
      )
      Spacer(Modifier.height(14.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill("先不记", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      DarkPill(
        text = "确认入账",
        onClick = {
          onConfirm(category, ruleAllowed && rememberRule)
          close()
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
      )
    }
  }
}

// ---------- 新规则 / 编辑规则 ----------

@Composable
fun RuleEditorSheet(
  initial: Rule?,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (merchant: String, category: String, income: Boolean) -> Unit,
  onDelete: (() -> Unit)? = null,
  defaultIncome: Boolean = false,
) {
  var income by remember(initial?.merchant, defaultIncome) {
    mutableStateOf(initial?.income ?: defaultIncome)
  }
  var merchant by remember(initial?.merchant) { mutableStateOf(initial?.merchant ?: "") }
  var category by remember(initial?.merchant, defaultIncome) {
    mutableStateOf(
      initial?.category ?: if (initial?.income == true || defaultIncome) {
        Ledger.incomeCategories.firstOrNull() ?: "其他"
      } else {
        Ledger.expenseCategories.firstOrNull() ?: "其他"
      },
    )
  }
  val valid = merchant.trim().isNotEmpty()

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = if (initial == null) "新规则" else "编辑规则",
      subtitle = if (initial == null) "告诉记一笔：这个商户以后怎么记"
      else "已自动入账 ${initial.hits} 次",
      onClose = close,
    )
    if (initial == null) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DsChip(
          text = "支出规则",
          selected = !income,
          onClick = {
            income = false
            category = Ledger.expenseCategories.firstOrNull() ?: "其他"
          },
          modifier = Modifier.weight(1f),
        )
        DsChip(
          text = "收入规则",
          selected = income,
          onClick = {
            income = true
            category = Ledger.incomeCategories.firstOrNull() ?: "其他"
          },
          modifier = Modifier.weight(1f),
        )
      }
      Spacer(Modifier.height(12.dp))
    }
    SheetLabel(if (income) "付款方 / 触发词" else "商户名")
    DsTextField(
      value = merchant,
      onValueChange = { if (it.length <= 20) merchant = it },
      placeholder = if (income) "收到款时显示的对方名字，如 张三" else "和付款通知里显示的一致，如 蜜雪冰城",
    )
    Spacer(Modifier.height(14.dp))
    SheetLabel("自动记到")
    CategoryChipGrid(
      selected = category,
      onSelect = { category = it },
      categories = if (income) Ledger.incomeCategories else Ledger.expenseCategories,
    )
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (onDelete != null) {
        HoldToConfirmPill(
          text = "按住删除",
          holdingText = "继续按住…",
          onConfirm = {
            onDelete()
            close()
          },
          modifier = Modifier.weight(0.75f),
          height = 50.dp,
        )
      } else {
        GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      }
      DarkPill(
        text = if (initial == null) "添加规则" else "保存",
        onClick = {
          if (valid) {
            onSave(merchant.trim(), category, income)
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

// ---------- 预算 ----------

@Composable
fun BudgetSheet(
  currentCents: Int,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (cents: Int) -> Unit,
) {
  var amount by remember { mutableStateOf(if (currentCents > 0) centsToPlain(currentCents) else "") }
  val cents = parseYuanToCents(amount) ?: 0
  val valid = cents > 0

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "本月预算",
      subtitle = "每月支出参考线",
      onClose = close,
    )
    AmountField(value = amount, onValueChange = { raw -> sanitizeAmount(raw)?.let { amount = it } })
    Spacer(Modifier.height(12.dp))
    PresetAmountRow(presets = listOf(1000, 1500, 2000, 3000), selectedCents = cents, onPick = { amount = it.toString() })
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      DarkPill(
        text = "保存预算",
        onClick = {
          if (valid) {
            onSave(cents)
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

// ---------- 存钱目标 ----------

@Composable
fun SavingGoalSheet(
  currentName: String,
  currentCents: Int,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (name: String, cents: Int) -> Unit,
) {
  var name by remember(currentName, currentCents) { mutableStateOf(currentName) }
  var amount by remember(currentName, currentCents) {
    mutableStateOf(if (currentCents > 0) centsToPlain(currentCents) else "")
  }
  val cents = parseYuanToCents(amount) ?: 0
  val valid = cents > 0

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "存钱目标",
      subtitle = "进度会显示在「存一笔」页",
      onClose = close,
    )
    SheetLabel("目标名字")
    DsTextField(
      value = name,
      onValueChange = { if (it.length <= 12) name = it },
      placeholder = "比如 换一副降噪耳机",
    )
    Spacer(Modifier.height(14.dp))
    SheetLabel("目标金额")
    AmountField(value = amount, onValueChange = { raw -> sanitizeAmount(raw)?.let { amount = it } })
    Spacer(Modifier.height(12.dp))
    PresetAmountRow(presets = listOf(500, 1000, 2000, 5000), selectedCents = cents, onPick = { amount = it.toString() })
    Spacer(Modifier.height(14.dp))
    Text(
      text = "手动存下的只记存钱罐；定期存钱从钱包自动扣款，可随时退回。",
      style = Ds.micro,
      color = Ds.inkSoft,
    )
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      DarkPill(
        text = "保存目标",
        onClick = {
          if (valid) {
            onSave(name.trim(), cents)
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

// ---------- 一笔存款的详情 ----------

@Composable
fun SavingDetailSheet(
  saving: Saving,
  haze: HazeState,
  onDismiss: () -> Unit,
  onDelete: () -> Unit,
  onReturn: () -> Unit = {},
  onRedeposit: () -> Unit = {},
) {
  val walletName = Ledger.walletName(saving.walletId)
  val canReturn = saving.deducted && !saving.returned
  val returned = saving.returned
  val canRedeposit = returned && saving.deducted && Ledger.walletById(saving.walletId) != null
  val title = if (saving.auto && saving.planLabel.isNotBlank()) {
    "${saving.note.ifBlank { "定期存钱" }} · ${saving.planLabel}"
  } else {
    saving.note.ifBlank { "存下一笔" }
  }
  val method = when {
    saving.auto -> "定期存钱 · ${saving.planLabel.ifBlank { "自动扣款" }}"
    saving.deducted -> "已从钱包扣款"
    else -> "手动存入（只记存钱罐）"
  }
  val explain = when {
    returned -> "已退回「$walletName」，可点「重新存下」再扣一次。"
    canReturn -> "已从「$walletName」自动扣款存入存钱罐，可点「退回」放回钱包。"
    else -> "手动存入，不动钱包余额。"
  }
  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(if (returned) Ds.fieldFill else Ds.glass),
        contentAlignment = Alignment.Center,
      ) {
        Text(text = saving.initial, style = Ds.title, color = if (returned) Ds.inkSoft else Ds.ink)
      }
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(
          text = "+¥${yuan(saving.amountCents)}",
          style = Ds.displayMid.copy(fontSize = 30.sp, lineHeight = 36.sp),
          color = if (returned) Ds.inkSoft else Ds.primary,
          textDecoration = if (returned) TextDecoration.LineThrough else null,
        )
        Text(
          text = "$title · ${dateFullLabel(saving.epochMillis)} ${formatClock(saving.epochMillis)}",
          style = Ds.small,
          color = Ds.inkSoft,
          maxLines = 1,
        )
      }
    }
    Spacer(Modifier.height(16.dp))
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .background(Ds.fieldFill)
        .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "来源钱包", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(text = walletName, style = Ds.captionStrong, color = Ds.ink)
      }
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "方式", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(text = method, style = Ds.captionStrong, color = Ds.ink)
      }
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "存于", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(
          text = "${dateFullLabel(saving.epochMillis)} ${formatClock(saving.epochMillis)}",
          style = Ds.captionStrong,
          color = Ds.ink,
        )
      }
      if (returned) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(text = "状态", style = Ds.small, color = Ds.inkSoft)
          Spacer(Modifier.weight(1f))
          Text(text = "已退回 $walletName", style = Ds.captionStrong, color = Ds.primary)
        }
      }
    }
    Spacer(Modifier.height(10.dp))
    Text(
      text = explain,
      style = Ds.micro,
      color = if (returned) Ds.primary else Ds.inkSoft,
    )
    Spacer(Modifier.height(14.dp))
    if (canReturn) {
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostPill("关闭", onClick = close, modifier = Modifier.weight(0.75f), height = 48.dp)
        DarkPill(
          text = if (walletName.length <= 4) "退回$walletName" else "退回原钱包",
          onClick = onReturn,
          modifier = Modifier.weight(1.25f),
          height = 48.dp,
        )
      }
    } else {
      if (canRedeposit) {
        DarkPill(
          text = "重新存下 ¥${yuan(saving.amountCents)}",
          onClick = onRedeposit,
          modifier = Modifier.fillMaxWidth(),
          height = 48.dp,
        )
        Spacer(Modifier.height(10.dp))
      }
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HoldToConfirmPill(
          text = "按住删除",
          holdingText = "继续按住…",
          onConfirm = {
            onDelete()
            close()
          },
          modifier = Modifier.weight(0.9f),
          height = 48.dp,
        )
        GhostPill("关闭", onClick = close, modifier = Modifier.weight(1.1f), height = 48.dp)
      }
    }
  }
}

// ---------- 定期存钱计划（某个钱包：每月固定日 / 每 N 天，每次固定金额） ----------

@Composable
fun SavePlanSheet(
  wallet: Wallet,
  plan: SavePlan?,
  haze: HazeState,
  onDismiss: () -> Unit,
  onSave: (amountCents: Int, cycle: SaveCycle, monthDay: Int, intervalDays: Int) -> Unit,
  onDelete: () -> Unit,
) {
  var amount by remember(wallet.id, plan) {
    mutableStateOf(plan?.let { centsToPlain(it.amountCents) } ?: "")
  }
  var cycle by remember(wallet.id, plan) { mutableStateOf(plan?.cycle ?: SaveCycle.MONTHLY_DAY) }
  var monthDay by remember(wallet.id, plan) { mutableStateOf(plan?.monthDay ?: 1) }
  var intervalDays by remember(wallet.id, plan) { mutableStateOf(plan?.intervalDays ?: 30) }
  val cents = parseYuanToCents(amount) ?: 0
  val valid = cents > 0
  val draft = SavePlan(
    walletId = wallet.id,
    amountCents = cents,
    cycle = cycle,
    monthDay = monthDay,
    intervalDays = intervalDays,
  )
  val nextEpoch = remember(cycle, monthDay, intervalDays) { nextPlanEpoch(draft, System.currentTimeMillis()) }
  val balance = Ledger.balanceCents(wallet.id)
  val afterBalance = balance - cents

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "定期存钱 · ${wallet.name}",
      subtitle = "到点自动从「${wallet.name}」扣款存入存钱罐，可随时退回",
      onClose = close,
    )
    SheetLabel("每次存多少")
    AmountField(value = amount, onValueChange = { raw -> sanitizeAmount(raw)?.let { amount = it } })
    Spacer(Modifier.height(10.dp))
    PresetAmountRow(
      presets = listOf(100, 200, 300, 500),
      selectedCents = cents,
      onPick = { amount = it.toString() },
    )
    Spacer(Modifier.height(14.dp))
    SheetLabel("多久结算一次")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      SaveCycle.entries.forEach { c ->
        DsChip(text = c.label, selected = cycle == c, onClick = { cycle = c }, modifier = Modifier.weight(1f))
      }
    }
    Spacer(Modifier.height(10.dp))
    if (cycle == SaveCycle.MONTHLY_DAY) {
      NumberStepper(
        prefix = "每月",
        valueText = "$monthDay 日",
        onMinus = { monthDay = if (monthDay <= 1) 31 else monthDay - 1 },
        onPlus = { monthDay = if (monthDay >= 31) 1 else monthDay + 1 },
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = "每月一次，小月自动落到月末。",
        style = Ds.micro,
        color = Ds.inkSoft,
      )
    } else {
      IntervalDaysStepper(days = intervalDays, onChange = { intervalDays = it })
      Spacer(Modifier.height(8.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(7, 14, 30, 60).forEach { d ->
          DsChip(
            text = "$d 天",
            selected = intervalDays == d,
            onClick = { intervalDays = d },
            modifier = Modifier.weight(1f),
          )
        }
      }
      Spacer(Modifier.height(6.dp))
      Text(
        text = "点数字可直接输入天数（1–365），满 $intervalDays 天自动扣款。",
        style = Ds.micro,
        color = Ds.inkSoft,
      )
    }
    Spacer(Modifier.height(12.dp))
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(16.dp))
        .background(Ds.fieldFill)
        .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "下次结算", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(text = dateFullLabel(nextEpoch), style = Ds.captionStrong, color = Ds.ink)
      }
      Spacer(Modifier.height(6.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "「${wallet.name}」现在", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(text = "¥${yuan(balance)}", style = Ds.captionStrong, color = Ds.ink)
      }
      if (valid) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = if (afterBalance >= 0) "扣完一次后还剩" else "扣完一次后会透支",
            style = Ds.small,
            color = Ds.inkSoft,
          )
          Spacer(Modifier.weight(1f))
          Text(
            text = "¥${yuan(afterBalance)}",
            style = Ds.captionStrong,
            color = if (afterBalance >= 0) Ds.ink else Ds.danger,
          )
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (plan != null) {
        HoldToConfirmPill(
          text = "按住取消",
          holdingText = "继续按住…",
          onConfirm = {
            onDelete()
            close()
          },
          modifier = Modifier.weight(0.8f),
          height = 50.dp,
        )
      } else {
        GhostPill("取消", onClick = close, modifier = Modifier.weight(0.75f), height = 50.dp)
      }
      DarkPill(
        text = if (plan != null) "保存计划" else "开启定期存钱",
        onClick = {
          if (valid) {
            onSave(cents, cycle, monthDay, intervalDays)
            close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
        enabled = valid,
      )
    }
  }
}

@Composable
private fun NumberStepper(
  prefix: String,
  valueText: String,
  onMinus: () -> Unit,
  onPlus: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = prefix, style = Ds.caption, color = Ds.inkMuted)
    Spacer(Modifier.weight(1f))
    StepButton("−", onMinus)
    Text(
      text = valueText,
      style = Ds.captionStrong,
      color = Ds.ink,
      textAlign = TextAlign.Center,
      modifier = Modifier.width(72.dp),
    )
    StepButton("+", onPlus)
  }
}

/** 「每 N 天」的步进条：中间的 N 可以直接点进去改数字，两边保留 − / + 微调。 */
@Composable
private fun IntervalDaysStepper(days: Int, onChange: (Int) -> Unit) {
  var text by remember { mutableStateOf(days.toString()) }
  LaunchedEffect(days) {
    if (text.toIntOrNull() != days) text = days.toString()
  }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = "每", style = Ds.caption, color = Ds.inkMuted)
    Spacer(Modifier.weight(1f))
    StepButton("−", onClick = { onChange((days - 1).coerceAtLeast(1)) })
    BasicTextField(
      value = text,
      onValueChange = { raw ->
        val digits = raw.filter { it.isDigit() }.take(3)
        if (digits.isEmpty()) {
          text = ""
          return@BasicTextField
        }
        val n = digits.toIntOrNull() ?: return@BasicTextField
        if (n < 1) return@BasicTextField
        val clamped = n.coerceAtMost(365)
        text = if (clamped != n) clamped.toString() else digits
        if (clamped != days) onChange(clamped)
      },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      textStyle = Ds.captionStrong.copy(color = Ds.primary, textAlign = TextAlign.Center),
      modifier = Modifier.width(62.dp).padding(horizontal = 4.dp),
      decorationBox = { inner ->
        Box(
          modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.85f))
            .border(1.dp, Ds.primary.copy(alpha = 0.28f), RoundedCornerShape(10.dp)),
          contentAlignment = Alignment.Center,
        ) { inner() }
      },
    )
    Text(
      text = "天",
      style = Ds.caption,
      color = Ds.inkMuted,
      modifier = Modifier.padding(start = 6.dp, end = 2.dp),
    )
    StepButton("+", onClick = { onChange((days + 1).coerceAtMost(365)) })
  }
}

@Composable
private fun StepButton(symbol: String, onClick: () -> Unit) {
  Box(
    modifier = Modifier
      .size(34.dp)
      .clip(RoundedCornerShape(100.dp))
      .background(Color.White.copy(alpha = 0.8f))
      .border(1.dp, Ds.chipBorder, RoundedCornerShape(100.dp))
      .clickable { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Text(text = symbol, style = Ds.title, color = Ds.ink)
  }
}

// ---------- 定期存钱到点提醒（已经自动扣款，可以手动退回原钱包） ----------

@Composable
fun PlanSettlementSheet(
  settlements: List<PlanSettlement>,
  haze: HazeState,
  onReturn: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val live = Ledger.savings
  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "定期存钱到点了",
      subtitle = "已按计划从钱包扣款存入存钱罐，可点「退回」放回原钱包",
      onClose = close,
    )
    settlements.forEachIndexed { index, item ->
      val saving = live.firstOrNull { it.id == item.savingId } ?: return@forEachIndexed
      val returned = saving.returned
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = if (index == 0) 0.dp else 8.dp)
          .clip(RoundedCornerShape(18.dp))
          .background(Ds.fieldFill)
          .padding(horizontal = 12.dp, vertical = 11.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier = Modifier
              .size(38.dp)
              .clip(RoundedCornerShape(12.dp))
              .background(if (returned) Ds.track else Ds.primaryTint.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
          ) {
            Text(text = "定", style = Ds.bodyStrong, color = if (returned) Ds.inkSoft else Ds.headlineNavy)
          }
          Spacer(Modifier.width(10.dp))
          Column(Modifier.weight(1f)) {
            Text(
              text = "${item.walletName} · ${item.planLabel}",
              style = Ds.captionStrong,
              color = if (returned) Ds.inkSoft else Ds.ink,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = if (returned) "已退回 ${item.walletName}，不再计入存钱罐" else "已从 ${item.walletName} 扣款，存入存钱罐",
              style = Ds.micro,
              color = if (returned) Ds.primary else Ds.inkSoft,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Spacer(Modifier.width(8.dp))
          Text(
            text = "−¥${yuan(item.amountCents)}",
            style = Ds.captionStrong,
            color = if (returned) Ds.inkSoft else Ds.headlineNavy,
            textDecoration = if (returned) TextDecoration.LineThrough else null,
          )
        }
        if (!returned) {
          val left = Ledger.balanceCents(item.walletId)
          if (left < 0) {
            Spacer(Modifier.height(6.dp))
            Text(
              text = "「${item.walletName}」已透支 ¥${yuan(-left)}，点退回可补回",
              style = Ds.micro,
              color = Ds.danger,
            )
          }
          Spacer(Modifier.height(8.dp))
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GhostPill(
              text = if (item.walletName.length <= 4) "退回${item.walletName}" else "退回原钱包",
              onClick = { onReturn(item.savingId) },
              height = 34.dp,
              textColor = Ds.primary,
            )
          }
        }
      }
    }
    Spacer(Modifier.height(16.dp))
    DarkPill(text = "知道了", onClick = close, modifier = Modifier.fillMaxWidth(), height = 50.dp)
  }
}

/** 预算 / 存钱目标共用的一行常用金额 chip。presets 单位是元。 */
@Composable
internal fun PresetAmountRow(
  presets: List<Int>,
  selectedCents: Int,
  onPick: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    presets.forEach { preset ->
      val selected = selectedCents == preset * 100
      Box(
        modifier = Modifier
          .weight(1f)
          .height(38.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(if (selected) Ds.primaryTint else Ds.fieldFill)
          .border(1.dp, if (selected) Ds.primary.copy(alpha = 0.32f) else Ds.chipBorder, RoundedCornerShape(100.dp))
          .clickable { onPick(preset) },
        contentAlignment = Alignment.Center,
      ) {
        Text(text = "¥$preset", style = Ds.chip, color = if (selected) Ds.primary else Ds.ink)
      }
    }
  }
}

internal fun centsToPlain(cents: Int): String {
  val yuan = cents / 100
  val fen = cents % 100
  return if (fen == 0) yuan.toString() else String.format(Locale.US, "%d.%02d", yuan, fen)
}
