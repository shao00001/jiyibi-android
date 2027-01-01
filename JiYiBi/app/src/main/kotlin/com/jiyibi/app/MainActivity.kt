package com.jiyibi.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.service.IslandService
import com.jiyibi.app.service.PayNotificationListener
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.shizuku.isIslandAccessibilityOn
import com.jiyibi.app.shizuku.isListenerEnabled
import com.jiyibi.app.shizuku.readPerms
import com.jiyibi.app.ui.JiYiBiApp
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.theme.JiYiBiTheme

class MainActivity : ComponentActivity() {

  private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
  private var lastHealAt = 0L
  private var lastListenerHealAt = 0L

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    IslandPrefs.init(applicationContext)
    Ledger.init(applicationContext)
    healIslandIfNeeded()
    healListenerIfNeeded()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
    )
    setContent { JiYiBiTheme { JiYiBiApp() } }
  }

  override fun onResume() {
    super.onResume()
    healIslandIfNeeded()
    healListenerIfNeeded()
    // 每次回到前台都确认守护服务在跑：用户刚在系统设置里授完通知使用权返回时也能立刻拉起。
    if (readPerms(applicationContext).listener) {
      IslandService.ensureRunning(applicationContext)
    }
  }

  /**
   * HyperOS clears our accessibility service whenever the app is updated / force-stopped,
   * which drops the island below the status bar. With Shizuku granted, restore it quietly
   * instead of making the user dig through settings again.
   */
  private fun healIslandIfNeeded() {
    val now = System.currentTimeMillis()
    if (isIslandAccessibilityOn(applicationContext) || now - lastHealAt < 8_000L) return
    lastHealAt = now
    Thread({
      runCatching { ShizukuGrant.healAccessibility(applicationContext) }
    }, "island-heal").start()
  }

  /**
   * HyperOS keeps our notification listener in the "enabled" list after an app update but never
   * binds it again, so payment notifications silently stop arriving and no island pops up.
   * When the toggle says on but we are not connected, ask the system to rebind (Shizuku fallback).
   */
  private fun healListenerIfNeeded() {
    val app = applicationContext
    if (PayNotificationListener.connected || !isListenerEnabled(app)) return
    val now = System.currentTimeMillis()
    if (now - lastListenerHealAt < 8_000L) return
    lastListenerHealAt = now
    Thread({
      runCatching { ShizukuGrant.healListener(app) }
    }, "listener-heal").start()
  }
}
