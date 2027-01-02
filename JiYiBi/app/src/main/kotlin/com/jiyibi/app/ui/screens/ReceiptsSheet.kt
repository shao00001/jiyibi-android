package com.jiyibi.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jiyibi.app.ui.Customer
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.ManualEntry
import com.jiyibi.app.ui.Receivable
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.WalletKind
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.dateFullLabel
import com.jiyibi.app.ui.dayLabel
import com.jiyibi.app.ui.formatClock
import com.jiyibi.app.ui.localDate
import com.jiyibi.app.ui.parseYuanToCents
import com.jiyibi.app.ui.theme.Ds
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay

/**
 * 收款场景的三个玻璃弹层（供 ui/JiYiBiApp.kt 调用）：
 * 1. [CustomersReceiptsSheet]：客户档案 + 应收 / 赊账（新增、核销、删除）。
 * 2. [DaybookSheet]：今日收款 / 日结（净收款、渠道分布、今日流水、现金盘点、存钱罐、复制日结单）。
 * 3. [QuickReceiptSheet]：快捷收款（金额 + 类型 + 钱包 + 付款方 + 项目，一步记一笔收入）。
 *
 * 复用了 Overlays.kt / Common.kt 里的 GlassSheet、SheetHeader、SheetLabel、AmountField、
 * PresetAmountRow、CategoryChipGrid、WalletChipGrid、sanitizeAmount、centsToPlain、yuan。
 */

// ---------- 客户 / 应收 ----------

@Composable
fun CustomersReceiptsSheet(haze: HazeState, onDismiss: () -> Unit, initialTab: Int = 0) {
  val customers = Ledger.customers
  val receivables = Ledger.receivables
  val txs = Ledger.txs

  var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab.coerceIn(0, 1)) }
  var message by remember { mutableStateOf("") }

  // 客户 tab：新增客户的小表单
  var addingCustomer by rememberSaveable { mutableStateOf(false) }
  var customerName by rememberSaveable { mutableStateOf("") }
  var customerNote by rememberSaveable { mutableStateOf("") }

  // 应收 tab：新增应收的小表单 + 某个单据的核销输入 + 已结清折叠
  var addingReceivable by rememberSaveable { mutableStateOf(false) }
  var recName by rememberSaveable { mutableStateOf("") }
  var recAmount by rememberSaveable { mutableStateOf("") }
  var recNote by rememberSaveable { mutableStateOf("") }
  var payingId by rememberSaveable { mutableStateOf("") }
  var payAmount by rememberSaveable { mutableStateOf("") }
  var showClosed by rememberSaveable { mutableStateOf(false) }

  // 操作提示自动消失，避免一直挂在弹层顶部
  LaunchedEffect(message) {
    if (message.isNotEmpty()) {
      delay(2400)
      message = ""
    }
  }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "客户与应收",
      subtitle = "常客自动建档，赊出去的账记成应收",
      onClose = close,
    )
    ReceiptSegment(
      tabs = listOf("客户", "应收"),
      selected = tab,
      onSelect = { tab = it },
    )
    if (message.isNotEmpty()) {
      Spacer(Modifier.height(8.dp))
      Text(text = message, style = Ds.micro, color = Ds.primary)
    }
    Spacer(Modifier.height(14.dp))

    if (tab == 0) {
      // ---------- 客户 ----------
      if (customers.isEmpty() && !addingCustomer) {
        ReceiptEmptyCard("还没有客户，收到带名字的收款会自动建档")
        Spacer(Modifier.height(10.dp))
      }
      customers.forEach { c ->
        // 累计收款：优先按 customerId 匹配，其次按付款方名字匹配
        val mine = txs.filter { tx ->
          tx.kind == TxKind.INCOME && tx.amountCents > 0 &&
            (tx.customerId == c.id ||
              (tx.customerId.isBlank() && tx.payer.trim().equals(c.name, ignoreCase = true)))
        }
        val total = mine.sumOf { it.amountCents }
        val lastAt = mine.maxOfOrNull { it.epochMillis } ?: c.lastAt
        ReceiptCustomerRow(
          customer = c,
          totalCents = total,
          lastAt = lastAt,
          onDelete = {
            Ledger.deleteCustomer(c.id)
            message = "已删除客户「${c.name}」"
          },
        )
        Spacer(Modifier.height(8.dp))
      }

      Spacer(Modifier.height(4.dp))
      if (addingCustomer) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.72f))
            .border(1.dp, Ds.hairline, RoundedCornerShape(18.dp))
            .padding(12.dp),
        ) {
          SheetLabel("客户名字")
          DsTextField(
            value = customerName,
            onValueChange = { if (it.length <= 12) customerName = it },
            placeholder = "比如 张姐、3 号桌常客",
          )
          Spacer(Modifier.height(10.dp))
          SheetLabel("备注（选填）")
          DsTextField(
            value = customerNote,
            onValueChange = { if (it.length <= 20) customerNote = it },
            placeholder = "比如 常来洗车、月底一起结",
            textStyle = Ds.caption,
          )
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill(
              text = "取消",
              onClick = {
                addingCustomer = false
                customerName = ""
                customerNote = ""
              },
              modifier = Modifier.weight(0.75f),
              height = 44.dp,
            )
            DarkPill(
              text = "保存客户",
              enabled = customerName.trim().isNotEmpty(),
              onClick = {
                val name = customerName.trim()
                if (name.isNotEmpty()) {
                  val existed = customers.any { it.name.equals(name, ignoreCase = true) }
                  val added = Ledger.addCustomer(name, customerNote.trim())
                  if (added != null) {
                    message = if (existed) "客户「${added.name}」已在名单里" else "已添加客户「${added.name}」"
                    addingCustomer = false
                    customerName = ""
                    customerNote = ""
                  }
                }
              },
              modifier = Modifier.weight(1.25f),
              height = 44.dp,
            )
          }
        }
      } else {
        GhostPill(
          text = "+ 添加客户",
          onClick = { addingCustomer = true },
          modifier = Modifier.fillMaxWidth(),
          height = 46.dp,
          textColor = Ds.primary,
        )
      }
      Spacer(Modifier.height(4.dp))
    } else {
      // ---------- 应收 ----------
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(20.dp))
          .background(Ds.fieldFill)
          .padding(horizontal = 14.dp, vertical = 12.dp),
      ) {
        Text(text = "待收合计", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
          Text(
            text = "¥${yuan(Ledger.outstandingCents())}",
            style = Ds.displayMid.copy(fontSize = 30.sp, lineHeight = 36.sp),
            color = Ds.headlineNavy,
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = "${receivables.count { !it.closed }} 笔未结",
            style = Ds.micro,
            color = Ds.inkSoft,
            modifier = Modifier.padding(bottom = 5.dp),
          )
        }
      }
      Spacer(Modifier.height(12.dp))

      val open = receivables.filter { !it.closed }
      if (open.isEmpty()) {
        ReceiptEmptyCard("没有待收的账，赊出去的记在这里")
        Spacer(Modifier.height(10.dp))
      }
      open.forEach { rec ->
        val paying = payingId == rec.id
        ReceiptReceivableCard(
          rec = rec,
          paying = paying,
          payAmount = if (paying) payAmount else "",
          onPayAmountChange = { raw -> sanitizeAmount(raw)?.let { payAmount = it } },
          onOpenPay = {
            payingId = rec.id
            payAmount = centsToPlain(rec.outstandingCents)
          },
          onCancelPay = {
            payingId = ""
            payAmount = ""
          },
          onConfirmPay = {
            val cents = parseYuanToCents(payAmount) ?: 0
            val wallet = Ledger.wallets.firstOrNull { it.kind == WalletKind.CASH }
              ?: Ledger.wallets.firstOrNull()
            val tx = Ledger.settleReceivable(rec.id, cents, wallet?.id ?: "", "转账收入")
            if (tx != null) {
              message = "已收「${rec.customerName}」¥${yuan(tx.amountCents)}"
              payingId = ""
              payAmount = ""
            } else {
              message = "这笔没收成，检查一下金额再试"
            }
          },
          onDelete = {
            Ledger.deleteReceivable(rec.id)
            if (payingId == rec.id) {
              payingId = ""
              payAmount = ""
            }
            message = "已删除一笔应收"
          },
        )
        Spacer(Modifier.height(8.dp))
      }

      // 已结清的折叠在底部，不占待收列表的地方
      val closedList = receivables.filter { it.closed }
      if (closedList.isNotEmpty()) {
        Spacer(Modifier.height(2.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { showClosed = !showClosed }
            .padding(vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(text = "已结清 ${closedList.size} 笔", style = Ds.caption, color = Ds.inkSoft)
          Spacer(Modifier.weight(1f))
          Text(text = if (showClosed) "收起" else "展开", style = Ds.caption, color = Ds.primary)
        }
        if (showClosed) {
          closedList.forEach { rec ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Ds.fieldFill.copy(alpha = 0.7f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(Modifier.weight(1f)) {
                Text(
                  text = rec.customerName,
                  style = Ds.captionStrong,
                  color = Ds.inkSoft,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                  text = "已收清 ¥${yuan(rec.amountCents)}" +
                    if (rec.note.isNotBlank()) " · ${rec.note}" else "",
                  style = Ds.micro,
                  color = Ds.inkSoft,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(Modifier.width(8.dp))
              ReceiptDeleteButton {
                Ledger.deleteReceivable(rec.id)
                message = "已删除一笔已结应收"
              }
            }
            Spacer(Modifier.height(6.dp))
          }
        }
        Spacer(Modifier.height(6.dp))
      }

      // 新增应收
      if (addingReceivable) {
        val amountCents = parseYuanToCents(recAmount) ?: 0
        val canSave = recName.trim().isNotEmpty() && amountCents > 0
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.72f))
            .border(1.dp, Ds.hairline, RoundedCornerShape(18.dp))
            .padding(12.dp),
        ) {
          SheetLabel("客户名字")
          DsTextField(
            value = recName,
            onValueChange = { if (it.length <= 12) recName = it },
            placeholder = "比如 张姐、3 号桌",
          )
          val names = customers.map { it.name }.take(6)
          if (names.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              names.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  row.forEach { n ->
                    DsChip(
                      text = n,
                      selected = recName == n,
                      onClick = { recName = n },
                      modifier = Modifier.weight(1f),
                    )
                  }
                  repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
              }
            }
          }
          Spacer(Modifier.height(12.dp))
          SheetLabel("欠款金额")
          AmountField(
            value = recAmount,
            onValueChange = { raw -> sanitizeAmount(raw)?.let { recAmount = it } },
            verticalPadding = 8.dp,
          )
          Spacer(Modifier.height(10.dp))
          SheetLabel("备注（选填）")
          DsTextField(
            value = recNote,
            onValueChange = { if (it.length <= 24) recNote = it },
            placeholder = "比如 洗车 3 次、月底一起结",
            textStyle = Ds.caption,
          )
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill(
              text = "取消",
              onClick = {
                addingReceivable = false
                recName = ""
                recAmount = ""
                recNote = ""
              },
              modifier = Modifier.weight(0.75f),
              height = 44.dp,
            )
            DarkPill(
              text = "保存应收",
              enabled = canSave,
              onClick = {
                if (canSave) {
                  val rec = Ledger.addReceivable(
                    customerId = "",
                    customerName = recName.trim(),
                    amountCents = amountCents,
                    note = recNote.trim(),
                  )
                  if (rec != null) {
                    message = "已记下「${rec.customerName}」应收 ¥${yuan(rec.amountCents)}"
                    addingReceivable = false
                    recName = ""
                    recAmount = ""
                    recNote = ""
                  }
                }
              },
              modifier = Modifier.weight(1.25f),
              height = 44.dp,
            )
          }
        }
      } else {
        GhostPill(
          text = "+ 新增应收",
          onClick = { addingReceivable = true },
          modifier = Modifier.fillMaxWidth(),
          height = 46.dp,
          textColor = Ds.primary,
        )
      }
      Spacer(Modifier.height(4.dp))
    }
  }
}

/** 客户与应收弹层顶部的两段切换（客户 / 应收），样式和首页的支出 / 收入 / 转账切换一致。 */
@Composable
private fun ReceiptSegment(
  tabs: List<String>,
  selected: Int,
  onSelect: (Int) -> Unit,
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
    tabs.forEachIndexed { index, label ->
      val active = index == selected
      Box(
        modifier = Modifier
          .weight(1f)
          .height(36.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(if (active) Ds.surface else Color.Transparent)
          .border(1.dp, if (active) Ds.primary.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(100.dp))
          .clickable { onSelect(index) },
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = label,
          style = Ds.chip,
          color = if (active) Ds.primary else Ds.inkMuted,
        )
      }
    }
  }
}

@Composable
private fun ReceiptEmptyCard(text: String) {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 14.dp, vertical = 18.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = Ds.small, color = Ds.inkSoft, textAlign = TextAlign.Center)
  }
}

@Composable
private fun ReceiptAvatar(text: String) {
  Box(
    modifier = Modifier
      .size(38.dp)
      .clip(RoundedCornerShape(12.dp))
      .background(Ds.glass),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = Ds.captionStrong, color = Ds.ink)
  }
}

/** 行右侧的小删除按钮：点一下直接删，不弹确认。 */
@Composable
private fun ReceiptDeleteButton(onClick: () -> Unit) {
  Box(
    modifier = Modifier
      .size(28.dp)
      .clip(CircleShape)
      .background(Color.White.copy(alpha = 0.7f))
      .clickable { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    DsIcon(DsIconKind.Close, Ds.inkSoft, Modifier.size(12.dp), strokeWidth = 2.0.dp)
  }
}

@Composable
private fun ReceiptCustomerRow(
  customer: Customer,
  totalCents: Int,
  lastAt: Long,
  onDelete: () -> Unit,
) {
  val summary = when {
    totalCents > 0 && lastAt > 0 ->
      "累计收款 ¥${yuan(totalCents)} · 最近 ${dayLabel(lastAt)} ${formatClock(lastAt)}"
    totalCents > 0 -> "累计收款 ¥${yuan(totalCents)}"
    else -> "还没收过款"
  }
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .background(Ds.fieldFill)
      .padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ReceiptAvatar(customer.name.trim().take(1).ifEmpty { "客" })
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(
        text = customer.name,
        style = Ds.captionStrong,
        color = Ds.ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = summary,
        style = Ds.micro,
        color = Ds.inkSoft,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (customer.note.isNotBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(
          text = customer.note,
          style = Ds.micro,
          color = Ds.inkSoft,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(Modifier.width(8.dp))
    ReceiptDeleteButton(onClick = onDelete)
  }
}

/** 一笔未结应收：上面是客户 / 金额 / 备注，下面是「收款」入口；点开后展开金额输入和确认按钮。 */
@Composable
private fun ReceiptReceivableCard(
  rec: Receivable,
  paying: Boolean,
  payAmount: String,
  onPayAmountChange: (String) -> Unit,
  onOpenPay: () -> Unit,
  onCancelPay: () -> Unit,
  onConfirmPay: () -> Unit,
  onDelete: () -> Unit,
) {
  val shape = RoundedCornerShape(18.dp)
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .clip(shape)
      .background(Color.White.copy(alpha = 0.72f))
      .border(1.dp, Ds.hairline, shape)
      .padding(horizontal = 12.dp, vertical = 10.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      ReceiptAvatar(rec.initial)
      Spacer(Modifier.width(10.dp))
      Column(Modifier.weight(1f)) {
        Text(
          text = rec.customerName,
          style = Ds.captionStrong,
          color = Ds.ink,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        val detail = buildString {
          append("原 ¥${yuan(rec.amountCents)}")
          if (rec.paidCents > 0) append(" · 已收 ¥${yuan(rec.paidCents)}")
          if (rec.dueAt > 0) append(" · 到期 ${dayLabel(rec.dueAt)}")
        }
        Text(
          text = detail,
          style = Ds.micro,
          color = Ds.inkSoft,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (rec.note.isNotBlank()) {
          Spacer(Modifier.height(2.dp))
          Text(
            text = rec.note,
            style = Ds.micro,
            color = Ds.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(Modifier.width(8.dp))
      Text(
        text = "待收 ¥${yuan(rec.outstandingCents)}",
        style = Ds.captionStrong,
        color = Ds.headlineNavy,
      )
      Spacer(Modifier.width(6.dp))
      ReceiptDeleteButton(onClick = onDelete)
    }
    Spacer(Modifier.height(8.dp))
    val wallet = Ledger.wallets.firstOrNull { it.kind == WalletKind.CASH }
      ?: Ledger.wallets.firstOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = if (wallet != null) "收款记到「${wallet.name}」" else "还没有钱包，先去建一个钱包",
        style = Ds.micro,
        color = Ds.inkSoft,
        modifier = Modifier.weight(1f),
      )
      if (!paying) {
        GhostPill(text = "收款", onClick = onOpenPay, height = 34.dp, textColor = Ds.primary)
      }
    }
    if (paying) {
      val payCents = parseYuanToCents(payAmount) ?: 0
      Spacer(Modifier.height(8.dp))
      AmountField(
        value = payAmount,
        onValueChange = onPayAmountChange,
        verticalPadding = 8.dp,
      )
      Spacer(Modifier.height(8.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostPill(
          text = "取消",
          onClick = onCancelPay,
          modifier = Modifier.weight(0.75f),
          height = 40.dp,
        )
        DarkPill(
          text = "确认收款 ¥${yuan(payCents)}",
          enabled = payCents > 0,
          onClick = onConfirmPay,
          modifier = Modifier.weight(1.25f),
          height = 40.dp,
        )
      }
    }
  }
}

// ---------- 今日收款 / 日结 ----------

@Composable
fun DaybookSheet(haze: HazeState, onDismiss: () -> Unit, onQuickReceipt: () -> Unit = {}) {
  val context = LocalContext.current
  // 每次重组取当前时间，营业日窗口跟着日切走
  val now = System.currentTimeMillis()
  val (start, end) = Ledger.dayWindow(now)

  val todayTxs = Ledger.txs.filter { it.kind == TxKind.INCOME && it.epochMillis >= start && it.epochMillis < end }
  val netCents = todayTxs.sumOf { it.amountCents }
  val receiptCount = todayTxs.count { it.amountCents > 0 && !it.isRefund }
  val avgCents = if (receiptCount > 0) netCents / receiptCount else 0
  val refundCents = todayTxs.filter { it.amountCents < 0 }.sumOf { -it.amountCents }
  val channels = todayTxs.filter { it.amountCents > 0 }
    .groupBy { it.channel.ifBlank { "其他" } }
    .map { (channel, rows) -> Triple(channel, rows.sumOf { it.amountCents }, rows.size) }
    .sortedByDescending { it.second }

  // 昨日同期：昨天的营业日窗口里，截到与现在同一时刻（按 24 小时对齐）
  val yStart = start - 86_400_000L
  val yCut = now - 86_400_000L
  val yesterdayNet = Ledger.txs
    .filter { it.kind == TxKind.INCOME && it.epochMillis >= yStart && it.epochMillis < yCut }
    .sumOf { it.amountCents }
  val delta = netCents - yesterdayNet

  // 现金钱包与盘点
  val cash = Ledger.wallets.firstOrNull { it.kind == WalletKind.CASH }
  val cashBalance = cash?.let { Ledger.balanceCents(it.id) } ?: 0
  var actualCash by rememberSaveable { mutableStateOf("") }
  val actualCents = if (actualCash.isNotBlank()) parseYuanToCents(actualCash) else null
  val diffCents = if (actualCents != null) actualCents - cashBalance else 0

  // 存钱罐：已经存过当前这个净收款金额就不再重复入账（净收款变了可以再存）
  var savedNet by rememberSaveable { mutableStateOf(-1) }
  var message by remember { mutableStateOf("") }

  LaunchedEffect(message) {
    if (message.isNotEmpty()) {
      delay(2400)
      message = ""
    }
  }

  fun buildDaybookText(): String {
    val d = localDate(start)
    val sb = StringBuilder()
    sb.appendLine("日结单 · ${d.year} 年 ${d.monthValue} 月 ${d.dayOfMonth} 日")
    sb.appendLine("净收款：¥${yuan(netCents)}")
    sb.appendLine(
      "笔数：$receiptCount 笔" + if (receiptCount > 0) "，客单价 ¥${yuan(avgCents)}" else "",
    )
    if (refundCents > 0) sb.appendLine("退款：¥${yuan(refundCents)}")
    if (channels.isNotEmpty()) {
      sb.appendLine("渠道：")
      channels.forEach { (channel, sum, count) ->
        sb.appendLine("  $channel ¥${yuan(sum)}（$count 笔）")
      }
    }
    sb.appendLine(
      "较昨日同期：" + when {
        delta > 0 -> "+¥${yuan(delta)}"
        delta < 0 -> "−¥${yuan(delta)}"
        else -> "持平"
      },
    )
    if (cash != null) {
      sb.appendLine("应有现金（${cash.name}）：¥${yuan(cashBalance)}")
      if (actualCents != null) {
        sb.appendLine("实盘现金：¥${yuan(actualCents)}")
        sb.appendLine(
          "差额：" + when {
            diffCents > 0 -> "盘盈 ¥${yuan(diffCents)}"
            diffCents < 0 -> "盘亏 ¥${yuan(diffCents)}"
            else -> "账实一致"
          },
        )
      } else {
        sb.appendLine("实盘现金：未盘点")
      }
    }
    return sb.toString().trimEnd()
  }

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "今日收款 / 日结",
      subtitle = "日切 ${daybookCutHourText(Ledger.dayCutHour)} · ${dateFullLabel(now)}",
      onClose = close,
    )

    // 主卡：净收款 + 笔数 / 客单价 / 退款 + 较昨日同期
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(22.dp))
        .background(Ds.fieldFill)
        .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
      Text(text = "今日净收款", style = Ds.small, color = Ds.inkSoft)
      Spacer(Modifier.height(2.dp))
      Text(
        text = "¥${yuan(netCents)}",
        style = Ds.displayMid.copy(fontSize = 34.sp, lineHeight = 40.sp),
        color = when {
          netCents < 0 -> Ds.danger
          netCents > 0 -> Ds.primary
          else -> Ds.headlineNavy
        },
      )
      Spacer(Modifier.height(10.dp))
      Row(Modifier.fillMaxWidth()) {
        DaybookStat("笔数", if (receiptCount > 0) "$receiptCount 笔" else "—", Modifier.weight(1f))
        DaybookStat("客单价", if (receiptCount > 0) "¥${yuan(avgCents)}" else "—", Modifier.weight(1f))
        DaybookStat("退款", "¥${yuan(refundCents)}", Modifier.weight(1f))
      }
      Spacer(Modifier.height(8.dp))
      Text(
        text = when {
          delta > 0 -> "较昨日同期 +¥${yuan(delta)}"
          delta < 0 -> "较昨日同期 −¥${yuan(delta)}"
          else -> "较昨日同期 持平"
        },
        style = Ds.micro,
        color = when {
          delta > 0 -> Ds.primary
          delta < 0 -> Ds.danger
          else -> Ds.inkSoft
        },
      )
    }

    if (message.isNotEmpty()) {
      Spacer(Modifier.height(8.dp))
      Text(text = message, style = Ds.micro, color = Ds.primary)
    }
    Spacer(Modifier.height(14.dp))

    // 渠道分布
    if (channels.isNotEmpty()) {
      SheetLabel("渠道分布")
      val maxSum = channels.maxOf { it.second }.coerceAtLeast(1)
      channels.forEach { (channel, sum, count) ->
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = channel, style = Ds.small, color = Ds.inkMuted)
            Spacer(Modifier.weight(1f))
            Text(text = "¥${yuan(sum)}", style = Ds.captionStrong, color = Ds.ink)
            Spacer(Modifier.width(6.dp))
            Text(text = "$count 笔", style = Ds.micro, color = Ds.inkSoft)
          }
          Spacer(Modifier.height(4.dp))
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(6.dp)
              .clip(RoundedCornerShape(100.dp))
              .background(Ds.track),
          ) {
            Box(
              modifier = Modifier
                .fillMaxWidth((sum.toFloat() / maxSum).coerceIn(0.04f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Ds.primary),
            )
          }
        }
      }
      Spacer(Modifier.height(4.dp))
    }

    // 今日流水（最多最近 6 条）
    SheetLabel("今日流水")
    if (todayTxs.isEmpty()) {
      Text(
        text = "今天还没有收款，点下面「快捷收款」记一笔。",
        style = Ds.small,
        color = Ds.inkSoft,
        modifier = Modifier.padding(bottom = 8.dp),
      )
    } else {
      val sorted = todayTxs.sortedByDescending { it.epochMillis }
      sorted.take(6).forEach { tx ->
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = formatClock(tx.epochMillis),
            style = Ds.micro,
            color = Ds.inkSoft,
            modifier = Modifier.width(38.dp),
          )
          Column(Modifier.weight(1f)) {
            Text(
              text = tx.payer.ifBlank { tx.merchant }.ifBlank { if (tx.isRefund) "退款" else "一笔收款" },
              style = Ds.captionStrong,
              color = Ds.ink,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            val sub = listOf(tx.category, tx.channelDetail)
              .filter { it.isNotBlank() }
              .joinToString(" · ")
            if (sub.isNotEmpty()) {
              Text(
                text = sub,
                style = Ds.micro,
                color = Ds.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(Modifier.width(8.dp))
          Text(
            text = if (tx.amountCents >= 0) "+¥${yuan(tx.amountCents)}" else "−¥${yuan(tx.amountCents)}",
            style = Ds.captionStrong,
            color = if (tx.amountCents >= 0) Ds.primary else Ds.danger,
          )
        }
      }
      if (sorted.size > 6) {
        Text(
          text = "等 ${sorted.size} 笔",
          style = Ds.micro,
          color = Ds.inkSoft,
          modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
        )
      }
      Spacer(Modifier.height(8.dp))
    }

    // 现金盘点
    SheetLabel("现金盘点")
    if (cash == null) {
      Text(
        text = "还没有现金钱包，先在「钱包」里加一个现金钱包再来盘点。",
        style = Ds.small,
        color = Ds.inkSoft,
        modifier = Modifier.padding(bottom = 8.dp),
      )
    } else {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text = "应有现金（${cash.name}）", style = Ds.small, color = Ds.inkSoft)
        Spacer(Modifier.weight(1f))
        Text(text = "¥${yuan(cashBalance)}", style = Ds.captionStrong, color = Ds.headlineNavy)
      }
      Spacer(Modifier.height(8.dp))
      DsTextField(
        value = actualCash,
        onValueChange = { raw -> sanitizeAmount(raw)?.let { actualCash = it } },
        placeholder = "实盘现金（数一数钱箱里有多少）",
        keyboardType = KeyboardType.Decimal,
        leading = { Text(text = "¥", style = Ds.caption, color = Ds.inkMuted) },
      )
      if (actualCents != null && diffCents != 0) {
        Spacer(Modifier.height(10.dp))
        Text(
          text = if (diffCents > 0) "盘盈 ¥${yuan(diffCents)}（实盘比账上多）"
          else "盘亏 ¥${yuan(diffCents)}（实盘比账上少）",
          style = Ds.captionStrong,
          color = if (diffCents > 0) Ds.primary else Ds.danger,
        )
        Spacer(Modifier.height(8.dp))
        DarkPill(
          text = if (diffCents > 0) "记为盘盈 ¥${yuan(diffCents)}" else "记为盘亏 ¥${yuan(diffCents)}",
          onClick = {
            if (diffCents > 0) {
              // 盘盈：记一笔「其他」收入进现金钱包（project 带上盘盈标记）
              Ledger.addQuickReceipt(
                amountCents = diffCents,
                category = "其他",
                walletId = cash.id,
                payer = "",
                project = "现金盘盈",
                channelDetail = "现金",
                remark = "日结现金盘点",
              )
              message = "已记盘盈 ¥${yuan(diffCents)}，现金余额已对上"
            } else {
              // 盘亏：记一笔「其他」支出从现金钱包扣掉
              val loss = -diffCents
              Ledger.addManual(
                ManualEntry(
                  kind = TxKind.EXPENSE,
                  amountCents = loss,
                  merchant = "现金盘亏",
                  category = "其他",
                  walletId = cash.id,
                  remark = "日结现金盘点",
                ),
              )
              message = "已记盘亏 ¥${yuan(loss)}，现金余额已对上"
            }
            actualCash = ""
          },
          modifier = Modifier.fillMaxWidth(),
          height = 44.dp,
        )
      } else if (actualCents != null) {
        Spacer(Modifier.height(8.dp))
        Text(text = "实盘和账上一致，不用调整。", style = Ds.micro, color = Ds.primary)
      }
      Spacer(Modifier.height(12.dp))
    }

    // 存钱罐：只记攒钱进度，不动钱包余额
    if (netCents > 0) {
      val alreadySaved = savedNet == netCents
      DarkPill(
        text = if (alreadySaved) "今日净收款已存入存钱罐"
        else "把今日净收款 ¥${yuan(netCents)} 存进存钱罐",
        onClick = {
          if (!alreadySaved) {
            val wid = cash?.id ?: Ledger.wallets.firstOrNull()?.id ?: ""
            val d = localDate(start)
            val saving = Ledger.addSaving(netCents, "今日收款 · ${d.monthValue} 月 ${d.dayOfMonth} 日", wid)
            if (saving != null) {
              savedNet = netCents
              message = "已把 ¥${yuan(netCents)} 存进存钱罐（只记账，不动钱包余额）"
            }
          }
        },
        modifier = Modifier.fillMaxWidth(),
        height = 44.dp,
        enabled = !alreadySaved,
      )
      Spacer(Modifier.height(12.dp))
    }

    // 底部：快捷收款 / 复制日结单
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill(
        text = "快捷收款",
        onClick = {
          onQuickReceipt()
          close()
        },
        modifier = Modifier.weight(0.85f),
        height = 50.dp,
        textColor = Ds.primary,
      )
      DarkPill(
        text = "复制日结单",
        onClick = {
          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("日结单", buildDaybookText()))
            message = "日结单已复制"
            Toast.makeText(context, "日结单已复制", Toast.LENGTH_SHORT).show()
          } else {
            message = "复制失败：系统剪贴板不可用"
          }
        },
        modifier = Modifier.weight(1.15f),
        height = 50.dp,
      )
    }
  }
}

@Composable
private fun DaybookStat(label: String, value: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier) {
    Text(text = label, style = Ds.micro, color = Ds.inkSoft)
    Spacer(Modifier.height(2.dp))
    Text(text = value, style = Ds.captionStrong, color = Ds.ink)
  }
}

private fun daybookCutHourText(hour: Int): String = "${hour.coerceIn(0, 23).toString().padStart(2, '0')}:00"

// ---------- 快捷收款 ----------

private val QUICK_INCOME_CATEGORIES =
  listOf("经营收款", "红包", "AA 代收", "转账收入", "报销", "其他")

@Composable
fun QuickReceiptSheet(haze: HazeState, onDismiss: () -> Unit) {
  val wallets = Ledger.wallets
  // 默认落到现金钱包，没有就用第一个钱包
  val defaultWalletId = wallets.firstOrNull { it.kind == WalletKind.CASH }?.id
    ?: wallets.firstOrNull()?.id
    ?: ""
  var amount by rememberSaveable { mutableStateOf("") }
  var category by rememberSaveable { mutableStateOf(QUICK_INCOME_CATEGORIES.first()) }
  var walletId by remember { mutableStateOf(defaultWalletId) }
  var payer by rememberSaveable { mutableStateOf("") }
  var project by rememberSaveable { mutableStateOf("") }

  val cents = parseYuanToCents(amount) ?: 0
  val valid = cents > 0
  // 选中的钱包如果被删了，退回现金钱包 / 第一个钱包
  val pickedWallet = wallets.firstOrNull { it.id == walletId }
    ?: wallets.firstOrNull { it.kind == WalletKind.CASH }
    ?: wallets.firstOrNull()

  GlassSheet(haze = haze, onDismiss = onDismiss) { close ->
    SheetHeader(
      title = "快捷收款",
      subtitle = "金额 + 收款方式，两步记下",
      onClose = close,
    )
    AmountField(
      value = amount,
      onValueChange = { raw -> sanitizeAmount(raw)?.let { amount = it } },
    )
    Spacer(Modifier.height(10.dp))
    PresetAmountRow(
      presets = listOf(10, 20, 50, 100),
      selectedCents = cents,
      onPick = { amount = it.toString() },
    )
    Spacer(Modifier.height(14.dp))

    SheetLabel("收款类型")
    CategoryChipGrid(
      selected = category,
      onSelect = { category = it },
      categories = QUICK_INCOME_CATEGORIES,
    )
    Spacer(Modifier.height(14.dp))

    SheetLabel("收款钱包")
    if (wallets.isEmpty()) {
      Text(
        text = "还没有钱包，先去「钱包」里建一个再收款。",
        style = Ds.caption,
        color = Ds.danger,
      )
    } else {
      WalletChipGrid(
        wallets = wallets,
        selectedId = pickedWallet?.id ?: "",
        onSelect = { walletId = it },
      )
    }
    Spacer(Modifier.height(14.dp))

    SheetLabel("付款方 / 客户（选填）")
    DsTextField(
      value = payer,
      onValueChange = { if (it.length <= 12) payer = it },
      placeholder = "比如 张姐、3 号桌",
    )
    val names = Ledger.customers.map { it.name }.take(6)
    if (names.isNotEmpty()) {
      Spacer(Modifier.height(8.dp))
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        names.chunked(3).forEach { row ->
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { n ->
              DsChip(
                text = n,
                selected = payer.trim() == n,
                onClick = { payer = n },
                modifier = Modifier.weight(1f),
              )
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
          }
        }
      }
    }
    Spacer(Modifier.height(14.dp))

    SheetLabel("项目 / 服务（选填）")
    DsTextField(
      value = project,
      onValueChange = { if (it.length <= 16) project = it },
      placeholder = "比如 洗车、剪发、3 号桌",
      textStyle = Ds.caption,
    )

    if (valid) {
      Spacer(Modifier.height(10.dp))
      Text(
        text = "记到「${pickedWallet?.name ?: "默认钱包"}」· $category",
        style = Ds.micro,
        color = Ds.inkSoft,
      )
    }
    Spacer(Modifier.height(16.dp))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostPill(
        text = "取消",
        onClick = { close() },
        modifier = Modifier.weight(0.75f),
        height = 50.dp,
      )
      DarkPill(
        text = if (valid) "记下这笔收款 ¥${yuan(cents)}" else "记下这笔收款",
        enabled = valid,
        onClick = {
          if (valid) {
            val wallet = pickedWallet
            val detail = if (wallet?.kind == WalletKind.CASH) "现金" else "扫码收款"
            val tx = Ledger.addQuickReceipt(
              amountCents = cents,
              category = category,
              walletId = wallet?.id ?: "",
              payer = payer.trim(),
              project = project.trim(),
              channelDetail = detail,
              remark = "",
            )
            if (tx != null) close()
          }
        },
        modifier = Modifier.weight(1.25f),
        height = 50.dp,
      )
    }
  }
}
