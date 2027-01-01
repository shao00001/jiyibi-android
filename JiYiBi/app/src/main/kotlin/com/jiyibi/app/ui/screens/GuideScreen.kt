package com.jiyibi.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandLook
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.shizuku.readPerms
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.components.DarkPill
import com.jiyibi.app.ui.components.DsIcon
import com.jiyibi.app.ui.components.DsIconKind
import com.jiyibi.app.ui.components.FauxGlassCard
import com.jiyibi.app.ui.components.GhostPill
import com.jiyibi.app.ui.components.HoldToConfirmPill
import com.jiyibi.app.ui.theme.Ds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PermStep(
  val title: String,
  val path: String,
  val done: Boolean,
  val action: () -> Unit,
)

@Composable
fun GuideScreen(onDone: () -> Unit) {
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
      path = "让常驻守护通知能显示出来（Android 13+ 需要）",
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
      path = "只把灵动岛盖到状态栏最上面，并检测通知栏是否下拉、有没有其他超级岛占位（只看窗口位置，不读取内容）",
      done = perms.accessibility,
      action = {
        ctx.startActivity(
          Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
      },
    ),
  )
  val doneCount = steps.count { it.done }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(bottom = 150.dp),
  ) {
    DsTopBar(rightLabel = "小米 · HyperOS 4", onRightClick = {})
    Column(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp, bottom = 18.dp)) {
      Text(text = "让它一直在后台盯着", style = Ds.heading, color = Ds.inkStrong)
      Spacer(Modifier.height(4.dp))
      Text(text = "小米手机要开 5 项，照着点就行", style = Ds.caption, color = Ds.inkSoft)
    }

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

    // Island look switch + preview
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp)) {
      Column(Modifier.padding(14.dp)) {
        Text(text = "灵动岛样式", style = Ds.bodyStrong, color = Ds.ink)
        Spacer(Modifier.height(4.dp))
        Text(
          text = if (perms.accessibility) "两套都做了，切换后立即生效，点下面按钮预览" else "没开无障碍时只能贴在状态栏正下方；开了才会顶到最上面",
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

    FauxGlassCard(
      modifier = Modifier.padding(horizontal = 24.dp).padding(top = 6.dp).fillMaxWidth(),
      shape = RoundedCornerShape(18.dp),
    ) {
      Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(
          text = "万一没弹窗，它会自动落到「待确认」，一分都不会漏。等你空下来再点一下分类就行。",
          style = Ds.caption,
          color = Ds.inkMuted,
        )
      }
    }

    // Local ledger data card
    SurfaceCard(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) {
      Column(Modifier.padding(14.dp)) {
        Text(text = "账本数据", style = Ds.bodyStrong, color = Ds.ink)
        Spacer(Modifier.height(4.dp))
        Text(
          text = "账本、规则和预算只存在这台手机里，不上传；清空后无法恢复。",
          style = Ds.small,
          color = Ds.inkSoft,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          GhostPill(
            text = "恢复示例数据",
            onClick = {
              Ledger.restoreSample()
              dataMsg = "已恢复示例账本、规则和预算；钱包、存钱记录和目标保留不动"
              dataMsgTick += 1
            },
            modifier = Modifier.weight(1f),
            height = 40.dp,
          )
          HoldToConfirmPill(
            text = "按住清空账本",
            holdingText = "继续按住…",
            onConfirm = {
              Ledger.clearLedger()
              dataMsg = "账本记录已清空，规则和预算保留"
              dataMsgTick += 1
            },
            modifier = Modifier.weight(1f),
            height = 40.dp,
          )
        }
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

    DarkPill(
      text = "都开好了，去账本记一笔",
      onClick = onDone,
      height = 50.dp,
      modifier = Modifier.padding(horizontal = 24.dp).padding(top = 18.dp).fillMaxWidth(),
    )
  }
}
