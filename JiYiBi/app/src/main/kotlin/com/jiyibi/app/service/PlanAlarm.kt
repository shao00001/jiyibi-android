package com.jiyibi.app.service

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jiyibi.app.MainActivity
import com.jiyibi.app.R
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.PlanSettlement
import com.jiyibi.app.ui.screens.yuan

/**
 * 定期存钱的系统闹钟：把下一次结算时间交给 AlarmManager，
 * 到点由 [PlanAlarmReceiver] 叫醒（App 在后台/被杀也能扣款），并弹通知提醒。
 */
object PlanAlarm {
  private const val REQ = 4301
  const val ACTION_SETTLE = "com.jiyibi.app.action.SETTLE_PLANS"

  private fun pending(ctx: Context): PendingIntent {
    val app = ctx.applicationContext
    return PendingIntent.getBroadcast(
      app,
      REQ,
      Intent(app, PlanAlarmReceiver::class.java).setAction(ACTION_SETTLE),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  /** 对准最近一次结算时间；没有计划就取消闹钟。用 inexact 的 setAndAllowWhileIdle，不需要精确闹钟权限。 */
  fun schedule(ctx: Context) {
    val app = ctx.applicationContext
    val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
    val next = Ledger.nextPlanDueAt()
    val pi = pending(app)
    am.cancel(pi)
    if (next == null) return
    val at = maxOf(next, System.currentTimeMillis() + 1_000L)
    runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
  }
}

/**
 * 系统闹钟到点 / 开机 / 改时间时触发：
 * 结算到点的计划（Ledger 会把提醒记进 notices 并落盘），再把闹钟对到下一次。
 */
class PlanAlarmReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val app = context.applicationContext
    Ledger.init(app)
    when (intent.action) {
      Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
        // 开机或改了系统时间：只重新对表，到点自会再叫醒。
        PlanAlarm.schedule(app)
      }
      else -> {
        val fresh = Ledger.settleDuePlans()
        PlanAlarm.schedule(app)
        if (fresh.isNotEmpty()) PlanNotifier.notifySettled(app, fresh)
      }
    }
  }
}

/** 定期存钱到点的通知栏提醒；点开回到 App 会弹出同一份提醒面板，可逐笔退回。 */
object PlanNotifier {
  private const val CHANNEL = "plan_settle"
  private const val NOTIF_ID = 4302

  fun notifySettled(ctx: Context, items: List<PlanSettlement>) {
    val app = ctx.applicationContext
    val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(CHANNEL, "定期存钱提醒", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "定期存钱到点自动扣款后的提醒，点开可以退回原钱包"
      }
      nm.createNotificationChannel(ch)
    }
    if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val text = if (items.size == 1) {
      val one = items.first()
      "已从「${one.walletName}」扣款 ¥${yuan(one.amountCents)} 存入存钱罐，点开可退回"
    } else {
      "已自动存下 ${items.size} 笔，共 ¥${yuan(items.sumOf { it.amountCents })}，点开可退回原钱包"
    }
    val tap = PendingIntent.getActivity(
      app,
      NOTIF_ID,
      Intent(app, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        addCategory(Intent.CATEGORY_LAUNCHER)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(app, CHANNEL)
      .setSmallIcon(R.drawable.ic_notify_save)
      .setContentTitle("定期存钱到点了")
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(tap)
      .build()
    runCatching { nm.notify(NOTIF_ID, n) }
  }

  fun cancel(ctx: Context) {
    runCatching { NotificationManagerCompat.from(ctx.applicationContext).cancel(NOTIF_ID) }
  }
}
