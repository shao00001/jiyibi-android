package com.jiyibi.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.shizuku.isIslandAccessibilityOn
import com.jiyibi.app.shizuku.isListenerEnabled

/** Low-priority foreground service that keeps the process alive for the island overlay. */
class IslandService : Service() {

  override fun onCreate() {
    super.onCreate()
    running = true
    val nm = getSystemService(NotificationManager::class.java)
    val channel = NotificationChannel(CHANNEL, "守护运行", NotificationManager.IMPORTANCE_MIN).apply {
      description = "保持记一笔在后台监听付款通知"
      setShowBadge(false)
    }
    nm.createNotificationChannel(channel)
    val notification: Notification = Notification.Builder(this, CHANNEL)
      .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
      .setContentTitle("记一笔正在守护")
      .setContentText("微信 / 支付宝付款时会弹出灵动岛")
      .setOngoing(true)
      .build()
    startForeground(NOTIF_ID, notification)
  }

  // HyperOS sometimes quietly drops third-party accessibility services while the app is
  // still alive (battery saver, security scan). Re-enable ours through Shizuku when that
  // happens so the island stays wrapped around the camera cutout.
  private val healer = Handler(Looper.getMainLooper())
  private val healRunnable = object : Runnable {
    override fun run() {
      val app = applicationContext
      if (!isIslandAccessibilityOn(app)) {
        Thread({
          if (ShizukuGrant.isRunning() && ShizukuGrant.hasPermission()) {
            val ok = runCatching { ShizukuGrant.healAccessibility(app) }.getOrDefault(false)
            Log.d(TAG, "island accessibility re-enabled=$ok")
          }
        }, "island-heal").start()
      }
      // 覆盖安装后系统可能只保留「通知使用权」开关却不真正绑定监听服务，这时付款不会弹岛，主动拉回连接。
      if (!PayNotificationListener.connected && isListenerEnabled(app)) {
        Thread({
          val ok = runCatching { ShizukuGrant.healListener(app) }.getOrDefault(false)
          Log.d(TAG, "notification listener re-bound=$ok")
        }, "listener-heal").start()
      }
      healer.postDelayed(this, HEAL_INTERVAL_MS)
    }
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    healer.removeCallbacks(healRunnable)
    healer.postDelayed(healRunnable, 2_000L)
    return START_STICKY
  }

  override fun onDestroy() {
    running = false
    healer.removeCallbacks(healRunnable)
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  companion object {
    private const val TAG = "IslandService"
    private const val HEAL_INTERVAL_MS = 15_000L
    private const val CHANNEL = "island_guard"
    private const val NOTIF_ID = 1001

    @Volatile
    private var running = false

    fun start(context: Context) {
      runCatching {
        context.startForegroundService(Intent(context, IslandService::class.java))
      }
    }

    /** 守护服务没在跑才启动；在 onResume 里调用，用户刚在系统设置里授完通知使用权回来也能立刻拉起。 */
    fun ensureRunning(context: Context) {
      if (!running) start(context)
    }
  }
}
