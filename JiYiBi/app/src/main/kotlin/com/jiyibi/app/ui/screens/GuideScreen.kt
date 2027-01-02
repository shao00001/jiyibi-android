package com.jiyibi.app.ui.screens

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jiyibi.app.R
import com.jiyibi.app.data.BillCsv
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandLook
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.service.QuickCaptureTile
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.shizuku.readPerms
import com.jiyibi.app.ui.BillImportPlan
import com.jiyibi.app.ui.BillMapper
import com.jiyibi.app.ui.ExportData
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.Tx
import com.jiyibi.app.ui.TxKind
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsChip
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.DsSwitch
import com.jiyibi.app.ui.components.DsTextField
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.components.HoldToConfirmPill
import com.jiyibi.app.ui.dayLabel
import com.jiyibi.app.ui.formatClock
import com.jiyibi.app.ui.theme.Ds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class PermStep(
  val title: String,
  val path: String,
  val done: Boolean,
  val action: () -> Unit,
)

/** 导出文件名的日期后缀：yyyyMMdd。 */
private fun todayStamp(): String {
  val d = LocalDate.now()
  val month = d.monthValue.toString().padStart(2, '0')
  val day = d.dayOfMonth.toString().padStart(2, '0')
  return "${d.year}$month$day"
}

/** 「收款必看」里的一条设置路径：粗体小标题 + 灰色说明。 */
@Composable
private fun ReceiptTip(title: String, body: String) {
  Column(Modifier.padding(bottom = 10.dp)) {
    Text(text = title, style = Ds.bodyStrong, color = Ds.ink)
    Spacer(Modifier.height(2.dp))
    Text(text = body, style = Ds.small, color = Ds.inkSoft)
  }
}

/** 「最近捕获」里的一行收入（含退款）：时间 + 金额 + 渠道与来源。 */
@Composable
private fun CapturedIncomeRow(tx: Tx) {
  val refund = tx.isRefund
  val amount = if (refund) "−¥${yuan(tx.amountCents)}" else "+¥${yuan(tx.amountCents)}"
  Row(
    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(
        text = "${dayLabel(tx.epochMillis)} ${formatClock(tx.epochMillis)}",
        style = Ds.small,
        color = Ds.ink,
      )
      Spacer(Modifier.height(2.dp))
      Text(
        text = "${tx.channel} · ${tx.source}",
        style = Ds.micro,
        color = Ds.inkSoft,
      )
    }
    Spacer(Modifier.width(8.dp))
    Text(
      text = amount,
      style = Ds.chip,
      color = if (refund) Ds.danger else Ds.primary,
    )
  }
}

@Composable
fun GuideScreen(onDone: () -> Unit, onOpenCategories: () -> Unit = {}) {
  val ctx = LocalContext.current
  var refresh by remember { mutableStateOf(0) }
  var dataMsg by remember { mutableStateOf<String?>(null) }
  var dataMsgTick by remember { mutableIntStateOf(0) }
  // 操作提示几秒后自动收起，避免一直挂在卡片里。
  LaunchedEffect(dataMsgTick) {
    if (dataMsg == null) return@LaunchedEffect
    delay(3200)
    dataMsg = null
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val obs = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) refresh += 1
    }
    lifecycleOwner.lifecycle.addObserver(obs)
    onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
  }

  IslandPrefs.init(ctx)
  val perms = remember(refresh) { readPerms(ctx) }
  val look = IslandPrefs.look.value
  val scope = rememberCoroutineScope()
  // Entering this page with Shizuku ready is a clear "I want it fixed" signal: restore
  // the top-edge accessibility host quietly instead of asking for another tap.
  LaunchedEffect(refresh == 0) {
    if (refresh == 0 && perms.shizukuRunning && perms.shizukuGranted && !perms.accessibility) {
      val ok = withContext(Dispatchers.IO) {
        runCatching { com.jiyibi.app.shizuku.ShizukuGrant.healAccessibility(ctx) }.getOrDefault(false)
      }
      if (ok) refresh += 1
    }
  }
  var shizukuBusy by remember { mutableStateOf(false) }
  var shizukuMsg by remember { mutableStateOf<String?>(null) }
  var shizukuOk by remember { mutableStateOf<Boolean?>(null) }

  // 账单导入：选账单文件（微信 XLSX/CSV、支付宝 CSV）→ 后台解析 → 先给出预演（可导入 / 重复 / 忽略），确认后才写进账本。
  var billPlan by remember { mutableStateOf<BillImportPlan?>(null) }
  var billMsg by remember { mutableStateOf<String?>(null) }
  var billBusy by remember { mutableStateOf(false) }
  val billPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      billBusy = true
      billPlan = null
      billMsg = "正在读账单…"
      val result = withContext(Dispatchers.IO) {
        runCatching {
          val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("读不到所选文件")
          if (bytes.size > 20 * 1024 * 1024) error("文件超过 20MB，不像账单文件")
          BillCsv.parse(bytes) ?: error("没认出这份账单：支持微信账单 XLSX / CSV 与支付宝流水 CSV（压缩包请先解压）")
        }
      }
      val file = result.getOrNull()
      if (file == null) {
        billBusy = false
        billMsg = result.exceptionOrNull()?.message ?: "读取失败"
        return@launch
      }
      val walletsSnapshot = Ledger.wallets.toList()
      val txsSnapshot = Ledger.txs.toList()
      val plan = withContext(Dispatchers.Default) {
        BillMapper.plan(file, walletsSnapshot, txsSnapshot)
      }
      billBusy = false
      billPlan = plan
      billMsg = if (plan.total == 0) "账单里没有可读取的交易行" else null
    }
  }

  // 导出与备份：备份口令；点「导出备份」时把手边的口令记进 pendingBackupPass，回调里按它加密。
  var backupPass by remember { mutableStateOf("") }
  var pendingBackupPass by remember { mutableStateOf("") }
  val csvSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      val txsSnapshot = Ledger.txs.toList()
      val walletsSnapshot = Ledger.wallets.toList()
      val res = withContext(Dispatchers.IO) {
        runCatching {
          val csv = ExportData.ledgerCsv(txsSnapshot, walletsSnapshot)
          ctx.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            ?: error("写不进所选文件")
        }
      }
      dataMsg = if (res.isSuccess) "已导出 CSV：${txsSnapshot.size} 笔" else "导出失败"
      dataMsgTick += 1
    }
  }
  val backupSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    val pass = pendingBackupPass
    scope.launch {
      val json = Ledger.backupJson()
      val res = withContext(Dispatchers.IO) {
        runCatching {
          val text = ExportData.encryptBackup(json, pass)
          ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("写不进所选文件")
        }
      }
      dataMsg = when {
        !res.isSuccess -> "导出失败"
        pass.isEmpty() -> "已导出备份（未加密）"
        else -> "已导出备份（已加密）"
      }
      dataMsgTick += 1
    }
  }
  val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    val pass = backupPass
    scope.launch {
      val read = withContext(Dispatchers.IO) {
        runCatching {
          val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("读不到所选文件")
          if (bytes.size > 20 * 1024 * 1024) error("文件超过 20MB，不像备份文件")
          String(bytes, Charsets.UTF_8)
        }
      }
      val text = read.getOrNull()
      if (text == null) {
        dataMsg = "恢复失败：${read.exceptionOrNull()?.message ?: "读不到所选文件"}"
        dataMsgTick += 1
        return@launch
      }
      val encrypted = ExportData.isEncrypted(text)
      val json = if (encrypted) {
        withContext(Dispatchers.IO) { runCatching { ExportData.decryptBackup(text, pass) }.getOrNull() }
      } else {
        text.trim().removePrefix("\uFEFF").trim()
      }
      if (encrypted && json.isNullOrBlank()) {
        dataMsg = "需要正确的备份口令"
        dataMsgTick += 1
        return@launch
      }
      val ok = runCatching { Ledger.restoreBackup(json.orEmpty()) }.getOrDefault(false)
      dataMsg = if (ok) "已恢复备份：${Ledger.txs.size} 笔" else "恢复失败：文件不是有效备份"
      dataMsgTick += 1
    }
  }

  val steps = listOf(
    PermStep(
      title = "通知使用权",
      path = "读出微信 / 支付宝的付款通知（核心权限）",
      done = perms.listener,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
    PermStep(
      title = "悬浮窗权限",
      path = "设置 › 应用设置 › 授权管理 › 显示悬浮窗 › 允许",
      done = perms.overlay,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
    PermStep(
      title = "省电策略与自启动",
      path = "应用管理 › 记一笔 › 省电策略 › 无限制；自启动 › 允许",
      done = perms.battery,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
    PermStep(
      title = "通知权限",
      path = "常驻守护通知（Android 13+ 需要）",
      done = perms.notif,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
    PermStep(
      title = "顶部灵动岛 · 无障碍",
      path = "让灵动岛顶到状态栏最上方，并避让通知栏",
      done = perms.accessibility,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
  )
  val doneCount = steps.count { it.done }

  // 设置页收纳：后台权限默认展开，其余分组折叠，点分组头展开。
  var permOpen by rememberSaveable { mutableStateOf(doneCount < steps.size) }
  var islandOpen by rememberSaveable { mutableStateOf(false) }
  var receiptOpen by rememberSaveable { mutableStateOf(false) }
  var dataOpen by rememberSaveable { mutableStateOf(false) }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 150.dp),
  ) {
    DsTopBar(rightLabel = "小米 · HyperOS 4", onRightClick = {})
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp, bottom = 4.dp)) {
      Text(text = "设置", style = Ds.heading, color = Ds.inkStrong)
      Spacer(Modifier.height(4.dp))
      Text(text = "权限、收款与账本数据", style = Ds.caption, color = Ds.inkSoft)
    }

    SettingsGroupHeader(
      title = "后台权限",
      summary = "$doneCount / ${steps.size} 已开启",
      expanded = permOpen,
      onToggle = { permOpen = !permOpen },
    )
    AnimatedVisibility(
      visible = permOpen,
      enter = expandVertically(tween(240)) + fadeIn(tween(200)),
      exit = shrinkVertically(tween(190)) + fadeOut(tween(140)),
    ) {
      Column {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            Modifier
              .weight(1f)
              .height(5.dp)
              .clip(RoundedCornerShape(100.dp))
              .background(Ds.track),
          ) {
            Box(
              Modifier
                .fillMaxWidth(doneCount.toFloat() / steps.size)
                .height(5.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(Ds.inkStrong),
            )
          }
          Spacer(Modifier.width(12.dp))
          Text(text = "$doneCount / ${steps.size}", style = Ds.micro, color = Ds.inkMuted)
        }

        Column(Modifier.padding(horizontal = 24.dp).padding(top = 18.dp)) {
          steps.forEachIndexed { index, step ->
            SurfaceCard(Modifier.padding(bottom = 10.dp)) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Box(
                  modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (step.done) Ds.primaryTint else Color(0xFFEEF1F6)),
                  contentAlignment = Alignment.Center,
                ) {
                  if (step.done) {
                    DsIcon(DsIconKind.Check, Ds.primary, Modifier.size(12.dp), strokeWidth = 2.4.dp)
                  } else {
                    Text(text = "${index + 1}", style = Ds.micro, color = Ds.inkMuted)
                  }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                  Text(text = step.title, style = Ds.bodyStrong, color = Ds.ink)
                  Spacer(Modifier.height(4.dp))
                  Text(text = step.path, style = Ds.small, color = Ds.inkSoft)
                }
                Spacer(Modifier.width(8.dp))
                if (step.done) {
                  Box(
                    Modifier
                      .clip(RoundedCornerShape(100.dp))
                      .background(Ds.primaryTint)
                      .padding(horizontal = 9.dp, vertical = 4.dp),
                  ) {
                    Text(text = "已开启", style = Ds.micro, color = Ds.primary)
                  }
                } else {
                  DarkPill(
                    text = "去开启",
                    onClick = { step.action(); refresh += 1 },
                    height = 30.dp,
                    compact = true,
                    modifier = Modifier.border(0.dp, Color.Transparent, RoundedCornerShape(100.dp)),
                  )
                }
              }
            }
          }
        }

        // Shizuku one-tap grant
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp)) {
          Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Column(Modifier.weight(1f)) {
                Text(text = "用 Shizuku 一键授权", style = Ds.bodyStrong, color = Ds.ink)
                Spacer(Modifier.height(4.dp))
                Text(
                  text = when {
                    !perms.shizukuRunning -> "Shizuku 未运行。安装 Shizuku 后按提示用无线调试启动"
                    !perms.shizukuGranted -> "已连接 Shizuku，点按钮先授权给记一笔"
                    else -> "已连接（uid 2000），一键写入悬浮窗、通知使用权、省电白名单、无障碍"
                  },
                  style = Ds.small,
                  color = Ds.inkSoft,
                )
              }
              Spacer(Modifier.width(8.dp))
              if (perms.shizukuRunning && perms.shizukuGranted) {
                Box(Modifier.clip(RoundedCornerShape(100.dp)).background(Ds.primaryTint).padding(horizontal = 9.dp, vertical = 4.dp)) {
                  Text(text = "已连接", style = Ds.micro, color = Ds.primary)
                }
              }
            }
            Spacer(Modifier.height(12.dp))
            when {
              !perms.shizukuRunning -> {
                DarkPill(
                  text = "打开 Shizuku",
                  onClick = {
                    val launch = ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (launch != null) ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    else IslandController.toast(ctx, "没有找到 Shizuku，先去装一个")
                  },
                  height = 40.dp,
                  compact = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              !perms.shizukuGranted -> {
                DarkPill(
                  text = "授权给 Shizuku",
                  onClick = {
                    ShizukuGrant.requestPermission { granted ->
                      shizukuMsg = if (granted) "已授权" else "被拒绝，点 Shizuku 通知里允许"
                      refresh += 1
                    }
                  },
                  height = 40.dp,
                  compact = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              else -> {
                DarkPill(
                  text = if (shizukuBusy) "正在写入…" else "一键授权",
                  onClick = {
                    if (shizukuBusy) return@DarkPill
                    shizukuBusy = true
                    shizukuMsg = null
                    scope.launch {
                      val report = withContext(Dispatchers.IO) { ShizukuGrant.grantAll(ctx) }
                      shizukuBusy = false
                      shizukuOk = report.ok
                      shizukuMsg = report.jobs.joinToString("；") { "${it.label}${if (it.ok) "✓" else "✗"}" }
                      refresh += 1
                    }
                  },
                  height = 40.dp,
                  compact = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
            shizukuMsg?.let {
              Spacer(Modifier.height(10.dp))
              Text(text = it, style = Ds.small, color = if (shizukuOk == false) Ds.danger else Ds.inkMuted)
            }
          }
        }
      }
    }

    SettingsGroupHeader(
      title = "灵动岛",
      summary = "样式与快捷开关",
      expanded = islandOpen,
      onToggle = { islandOpen = !islandOpen },
    )
    AnimatedVisibility(
      visible = islandOpen,
      enter = expandVertically(tween(240)) + fadeIn(tween(200)),
      exit = shrinkVertically(tween(190)) + fadeOut(tween(140)),
    ) {
      Column {
        // Island look switch + preview
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp)) {
          Column(Modifier.padding(14.dp)) {
            Text(text = "灵动岛样式", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = if (perms.accessibility) "切换后立即生效，可点下面按钮预览" else "未开无障碍时贴在状态栏下方",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              IslandLook.entries.forEach { l ->
                val selected = l == look
                Box(
                  modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) Ds.primaryTint else Ds.glass.copy(alpha = 0.9f))
                    .border(1.dp, if (selected) Ds.primary.copy(alpha = 0.32f) else Ds.chipBorder, RoundedCornerShape(16.dp))
                    .clickable {
                      IslandPrefs.setLook(l)
                      refresh += 1
                    },
                  contentAlignment = Alignment.Center,
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selected) {
                      DsIcon(DsIconKind.Check, Ds.primary, Modifier.size(12.dp), strokeWidth = 2.4.dp)
                      Spacer(Modifier.width(5.dp))
                    }
                    Text(text = l.label, style = Ds.chip, color = if (selected) Ds.primary else Ds.ink)
                  }
                }
              }
            }
            Spacer(Modifier.height(12.dp))
            DarkPill(
              text = "预览灵动岛",
              onClick = {
                if (!IslandController.preview(ctx, look)) {
                  IslandController.toast(ctx, "先开悬浮窗权限")
                }
              },
              height = 40.dp,
              compact = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        // 通知栏磁贴：手动截屏识别的入口（自动识别照常工作，这只是兜底）
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 12.dp)) {
          Column(Modifier.padding(14.dp)) {
            Text(text = "通知栏快捷开关：补记微信好友转账", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "加到控制中心后，停在微信好友转账结果页下拉通知栏点一下，即可截屏识别并弹灵动岛确认。",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(12.dp))
            DarkPill(
              text = "把「记一笔·识屏」加到控制中心",
              onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                  val sbm = ctx.getSystemService(Context.STATUS_BAR_SERVICE) as? StatusBarManager
                  if (sbm != null) {
                    val cn = ComponentName(ctx, QuickCaptureTile::class.java)
                    val icon = Icon.createWithResource(ctx, R.drawable.ic_tile_scan)
                    sbm.requestAddTileService(
                      cn,
                      ctx.getString(R.string.tile_capture_label),
                      icon,
                      ctx.mainExecutor,
                    ) { res ->
                      val msg = when (res) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "已加入控制中心快捷开关"
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "控制中心里已经有「记一笔·识屏」了"
                        else -> "没加成，可在控制中心编辑里手动拖入「记一笔·识屏」"
                      }
                      IslandController.toast(ctx, msg)
                    }
                  } else {
                    IslandController.toast(ctx, "这台手机不支持一键添加，请在控制中心编辑里手动拖入「记一笔·识屏」")
                  }
                } else {
                  IslandController.toast(ctx, "请在控制中心编辑里手动拖入「记一笔·识屏」")
                }
              },
              height = 40.dp,
              compact = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    }

    SettingsGroupHeader(
      title = "收款账本",
      summary = if (Ledger.receiptMode) "已开启" else "未开启",
      expanded = receiptOpen,
      onToggle = { receiptOpen = !receiptOpen },
    )
    AnimatedVisibility(
      visible = receiptOpen,
      enter = expandVertically(tween(240)) + fadeIn(tween(200)),
      exit = shrinkVertically(tween(190)) + fadeOut(tween(140)),
    ) {
      Column {
        // 收款账本：开启后首页看今日收款、统计默认收入视角，并可设日切时间。
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
          Column(Modifier.padding(14.dp)) {
            Text(text = "收款账本", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "开启后首页显示今日收款，统计默认看收入，并提供客户 / 应收 / 日结入口。",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = "开启收款账本",
                style = Ds.body,
                color = Ds.ink,
                modifier = Modifier.weight(1f),
              )
              Spacer(Modifier.width(8.dp))
              DsSwitch(
                checked = Ledger.receiptMode,
                onCheckedChange = { Ledger.updateReceiptMode(it) },
              )
            }
            Spacer(Modifier.height(14.dp))
            Text(text = "日切时间", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              listOf(0, 2, 4, 6).forEach { h ->
                DsChip(
                  text = "$h 点",
                  selected = Ledger.dayCutHour == h,
                  onClick = { Ledger.updateDayCutHour(h) },
                )
              }
            }
            Spacer(Modifier.height(6.dp))
            Text(
              text = if (Ledger.dayCutHour > 0) {
                "凌晨 ${Ledger.dayCutHour} 点前算前一天；夜宵摊可设 4 点"
              } else {
                "夜宵摊可设 4 点：凌晨 4 点前算前一天"
              },
              style = Ds.micro,
              color = Ds.inkMuted,
            )
          }
        }

        // 收款必看：收不到到账提醒时的排查顺序 + 最近捕获到的收入。
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
          Column(Modifier.padding(14.dp)) {
            Text(text = "收款必看", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "收不到到账提醒时，按顺序检查",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(12.dp))
            ReceiptTip(
              title = "微信通知",
              body = "设置 › 新消息通知 → 打开「通知显示消息详情」；服务通知 → 打开「消息通知提醒」。",
            )
            ReceiptTip(
              title = "支付宝提醒",
              body = "我的 › 设置 › 通用 › 新消息通知 → 开启；商家服务里可开收款到账语音提醒。",
            )
            ReceiptTip(
              title = "通知别被顶掉",
              body = "「微信收款小账本」的通知可能顶掉微信收款消息；收不到就到系统通知管理里关掉小账本通知。",
            )
            Spacer(Modifier.height(2.dp))
            Text(text = "最近捕获", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(8.dp))
            val recentIncome = Ledger.txs
              .filter { it.kind == TxKind.INCOME }
              .sortedByDescending { it.epochMillis }
              .take(3)
            if (recentIncome.isEmpty()) {
              Text(
                text = "还没有捕获到收入，收到第一笔后这里会列出最近 3 笔",
                style = Ds.small,
                color = Ds.inkSoft,
              )
            } else {
              recentIncome.forEach { tx -> CapturedIncomeRow(tx) }
            }
          }
        }
      }
    }

    SettingsGroupHeader(
      title = "账本数据",
      summary = "导入 · 导出 · 备份",
      expanded = dataOpen,
      onToggle = { dataOpen = !dataOpen },
    )
    AnimatedVisibility(
      visible = dataOpen,
      enter = expandVertically(tween(240)) + fadeIn(tween(200)),
      exit = shrinkVertically(tween(190)) + fadeOut(tween(140)),
    ) {
      Column {
        // Local ledger data card
        SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
          Column(Modifier.padding(14.dp)) {
            Text(text = "账本数据", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "只保存在本机，清空后无法恢复。",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(16.dp))
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable { onOpenCategories() }
                .padding(vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(Modifier.weight(1f)) {
                Text(text = "分类管理", style = Ds.bodyStrong, color = Ds.ink)
                Spacer(Modifier.height(2.dp))
                Text(text = "自定义支出 / 收入分类", style = Ds.small, color = Ds.inkSoft)
              }
              DsIcon(
                kind = DsIconKind.ChevronRight,
                tint = Ds.inkSoft,
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.9.dp,
              )
            }
            Spacer(Modifier.height(16.dp))
            Text(text = "导入账单", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "支持微信账单（XLSX / CSV）与支付宝流水（CSV），压缩包请先解压；重复的不会重复记。",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              GhostPill(
                text = "选微信账单",
                onClick = { if (!billBusy) billPicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
                height = 40.dp,
              )
              GhostPill(
                text = "选支付宝账单",
                onClick = { if (!billBusy) billPicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
                height = 40.dp,
              )
            }
            billMsg?.let { msg ->
              Spacer(Modifier.height(10.dp))
              Text(text = msg, style = Ds.small, color = Ds.inkMuted)
            }
            billPlan?.let { plan ->
              Spacer(Modifier.height(10.dp))
              Text(
                text = "${plan.source.label}账单：共 ${plan.total} 行，可导入 ${plan.importable} 笔，跳过重复 ${plan.duplicates} 笔，忽略 ${plan.ignored} 行",
                style = Ds.small,
                color = Ds.ink,
              )
              if (plan.importable > 0) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  DarkPill(
                    text = "导入 ${plan.importable} 笔",
                    onClick = {
                      val r = Ledger.applyBillImport(plan)
                      billPlan = null
                      billMsg = "已从${plan.source.label}账单导入 ${r.imported} 笔，跳过重复 ${r.duplicates} 笔，忽略 ${r.ignored} 行"
                      dataMsg = billMsg
                      dataMsgTick += 1
                    },
                    modifier = Modifier.weight(1.3f),
                    height = 40.dp,
                    compact = true,
                  )
                  GhostPill(
                    text = "取消",
                    onClick = {
                      billPlan = null
                      billMsg = null
                    },
                    modifier = Modifier.weight(0.7f),
                    height = 40.dp,
                  )
                }
              }
            }
            Spacer(Modifier.height(16.dp))
            Text(text = "导出与备份", style = Ds.bodyStrong, color = Ds.ink)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "备份文件可选口令加密，口令忘了无法恢复；文件保存在你选择的位置，不上传。",
              style = Ds.small,
              color = Ds.inkSoft,
            )
            Spacer(Modifier.height(10.dp))
            DsTextField(
              value = backupPass,
              onValueChange = { backupPass = it },
              placeholder = "备份口令（可留空 = 不加密）",
              modifier = Modifier.fillMaxWidth(),
              singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              GhostPill(
                text = "导出 CSV",
                onClick = { csvSaver.launch("jiyibi_账本_${todayStamp()}.csv") },
                modifier = Modifier.weight(1f),
                height = 40.dp,
              )
              GhostPill(
                text = "导出备份",
                onClick = {
                  pendingBackupPass = backupPass
                  backupSaver.launch("jiyibi_备份_${todayStamp()}.json")
                },
                modifier = Modifier.weight(1f),
                height = 40.dp,
              )
            }
            Spacer(Modifier.height(10.dp))
            GhostPill(
              text = "恢复备份",
              onClick = { backupPicker.launch(arrayOf("*/*")) },
              modifier = Modifier.fillMaxWidth(),
              height = 40.dp,
            )
            Spacer(Modifier.height(16.dp))
            HoldToConfirmPill(
              text = "按住清空账本",
              holdingText = "继续按住…",
              onConfirm = {
                Ledger.clearLedger()
                dataMsg = "账本记录已清空，规则和预算保留"
                dataMsgTick += 1
              },
              modifier = Modifier.fillMaxWidth(),
              height = 40.dp,
            )
            AnimatedVisibility(
              visible = dataMsg != null,
              enter = expandVertically(tween(220)) + fadeIn(tween(180)),
              exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
            ) {
              Column {
                Spacer(Modifier.height(10.dp))
                Text(text = dataMsg.orEmpty(), style = Ds.small, color = Ds.inkMuted)
              }
            }
          }
        }
      }
    }

    DarkPill(
      text = "都开好了，去账本记一笔",
      onClick = onDone,
      height = 50.dp,
      modifier = Modifier.padding(horizontal = 24.dp).padding(top = 18.dp).fillMaxWidth(),
    )
  }
}

@Composable
private fun SettingsGroupHeader(
  title: String,
  summary: String,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 24.dp)
      .padding(top = 16.dp, bottom = 4.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable { onToggle() }
      .padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = title, style = Ds.bodyStrong, color = Ds.ink)
    Spacer(Modifier.width(8.dp))
    Text(
      text = summary,
      style = Ds.micro,
      color = Ds.inkMuted,
      maxLines = 1,
      modifier = Modifier.weight(1f),
    )
    Spacer(Modifier.width(6.dp))
    DsIcon(
      kind = DsIconKind.ChevronRight,
      tint = Ds.inkSoft,
      modifier = Modifier.size(13.dp).rotate(if (expanded) 90f else 0f),
      strokeWidth = 2.2.dp,
    )
  }
}
