package com.jiyibi.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import com.jiyibi.app.service.PayNotificationListener
import rikka.shizuku.Shizuku

data class PermSnapshot(
  val overlay: Boolean,
  val listener: Boolean,
  val battery: Boolean,
  val notif: Boolean,
  val accessibility: Boolean,
  val shizukuRunning: Boolean,
  val shizukuGranted: Boolean,
)

fun isIslandAccessibilityOn(ctx: Context): Boolean = runCatching {
  val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services").orEmpty()
  flat.split(":").any {
    val c = it.trim()
    c.contains(ctx.packageName) && c.contains("IslandAccessibilityService")
  }
}.getOrDefault(false)

/** 「通知使用权」开关在系统设置里是否开着（只代表开关，不代表监听服务真的被绑定）。 */
fun isListenerEnabled(ctx: Context): Boolean = runCatching {
  val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
  val component = ComponentName(ctx, PayNotificationListener::class.java)
  flat.split(":").any { it.trim() == component.flattenToString() || it.contains(ctx.packageName) }
}.getOrDefault(false)

fun readPerms(ctx: Context): PermSnapshot {
  val overlay = runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)
  val enabled = isListenerEnabled(ctx)
  val battery = runCatching {
    ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
  }.getOrDefault(false)
  val notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
  val accessibility = isIslandAccessibilityOn(ctx)
  val running = ShizukuGrant.isRunning()
  val granted = running && ShizukuGrant.hasPermission()
  return PermSnapshot(overlay, enabled, battery, notif, accessibility, running, granted)
}

/** Shell-level permission granting through Shizuku (uid 2000), no adb cable needed. */
object ShizukuGrant {
  private const val REQ = 4242
  private const val TAG = "ShizukuGrant"

  data class Job(val label: String, val ok: Boolean, val detail: String)
  data class Report(val ok: Boolean, val jobs: List<Job>)

  fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

  fun hasPermission(): Boolean = runCatching {
    isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
  }.getOrDefault(false)

  fun requestPermission(onResult: (Boolean) -> Unit) {
    val listener = object : Shizuku.OnRequestPermissionResultListener {
      override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
        if (requestCode == REQ) {
          runCatching { Shizuku.removeRequestPermissionResultListener(this) }
          onResult(grantResult == PackageManager.PERMISSION_GRANTED)
        }
      }
    }
    Shizuku.addRequestPermissionResultListener(listener)
    Shizuku.requestPermission(REQ)
  }

  /**
   * Runs a shell script as uid 2000. NOTE: Shizuku 13 made `newProcess` private
   * (it is scheduled for removal in API 14); reflection keeps it working today.
   */
  private fun sh(script: String): Pair<Int, String> {
    val m = Shizuku::class.java.getDeclaredMethod(
      "newProcess",
      Array<String>::class.java,
      Array<String>::class.java,
      String::class.java,
    )
    m.isAccessible = true
    val p = m.invoke(null, arrayOf("sh", "-c", script), null, null) as Process
    // stdout / stderr 必须同时读：先读完一条管道再读另一条，另一条写满内核缓冲区时子进程会卡死。
    val out = StringBuilder()
    val err = StringBuilder()
    val readOut = Thread({ runCatching { p.inputStream.bufferedReader().use { out.append(it.readText()) } } }, "sh-out")
    val readErr = Thread({ runCatching { p.errorStream.bufferedReader().use { err.append(it.readText()) } } }, "sh-err")
    readOut.start()
    readErr.start()
    val code = p.waitFor()
    readOut.join(2_000L)
    readErr.join(2_000L)
    val text = listOf(out.toString().trim(), err.toString().trim()).filter { it.isNotEmpty() }.joinToString(" | ")
    return code to text
  }

  /** 把自己的无障碍服务追加进系统列表，不覆盖用户已经开启的其他服务。 */
  private fun appendAccessibilityEnable(sb: StringBuilder, component: String) {
    sb.appendLine("cur=\$(settings get secure enabled_accessibility_services)")
    sb.appendLine("if [ \"\$cur\" = \"null\" ]; then cur=\"\"; fi")
    sb.appendLine("case \":\$cur:\" in *\":$component:\"*) ;; *) if [ -z \"\$cur\" ]; then settings put secure enabled_accessibility_services \"$component\"; else settings put secure enabled_accessibility_services \"\$cur:$component\"; fi ;; esac")
    sb.appendLine("settings put secure accessibility_enabled 1")
  }

  private fun scriptFor(ctx: Context): String {
    val pkg = ctx.packageName
    val listener = ComponentName(ctx, com.jiyibi.app.service.PayNotificationListener::class.java).flattenToString()
    val acc = ComponentName(ctx, com.jiyibi.app.service.IslandAccessibilityService::class.java).flattenToString()
    return buildString {
      appendLine("appops set $pkg SYSTEM_ALERT_WINDOW allow")
      appendLine("cmd notification allow_listener $listener")
      appendLine("cmd deviceidle whitelist +$pkg")
      appendLine("pm grant $pkg android.permission.POST_NOTIFICATIONS 2>/dev/null || true")
      // MIUI / HyperOS extras: "后台弹出界面" (op 10021) and 自启动 are vendor appops; best effort only.
      appendLine("appops set $pkg 10021 allow 2>/dev/null || true")
      // Enable our own accessibility service (top-edge island) without touching the
      // services the user already has enabled: append to the existing colon list.
      appendAccessibilityEnable(this, acc)
    }
  }

  /**
   * Keeps the top-edge island service alive through HyperOS / MIUI, which unbind (and
   * clear) third-party accessibility services whenever the app is updated, force-stopped
   * or swiped away — after which the island silently drops below the status bar.
   *
   * When Shizuku is running and granted, the same `settings put secure` command that the
   * one-tap grant uses re-enables just our service (other enabled services are kept).
   * Blocking: call from a background thread. Returns whether it is enabled afterwards.
   */
  fun healAccessibility(ctx: Context): Boolean {
    val app = ctx.applicationContext
    if (isIslandAccessibilityOn(app)) return true
    if (!hasPermission()) return false
    val acc = ComponentName(app, com.jiyibi.app.service.IslandAccessibilityService::class.java).flattenToString()
    val script = buildString { appendAccessibilityEnable(this, acc) }
    val res = runCatching { sh(script) }.getOrNull() ?: return false
    if (res.first != 0) return false
    // SettingsProvider writes are asynchronous; poll briefly so callers get a real answer.
    repeat(8) {
      if (isIslandAccessibilityOn(app)) return true
      runCatching { Thread.sleep(120) }
    }
    return isIslandAccessibilityOn(app)
  }

  /**
   * 让系统重新绑定 [PayNotificationListener]。
   *
   * MIUI / HyperOS 覆盖安装后会把监听服务留在「通知使用权」列表里，却不再真正绑定它
   * （dumpsys 的 Live notification listeners 里没有它），于是微信 / 支付宝的付款通知完全收不到、
   * 灵动岛也不会弹。这里先调用系统提供的 requestRebind 请系统重连；还没连上且有 Shizuku 权限时，
   * 再用 shell 的 `cmd notification allow_listener`（实测能立刻把连接拉回来）。
   * Blocking: call from a background thread. Returns 是否已连上。
   */
  fun healListener(ctx: Context): Boolean {
    val app = ctx.applicationContext
    if (PayNotificationListener.connected) return true
    val comp = ComponentName(app, PayNotificationListener::class.java)
    runCatching { NotificationListenerService.requestRebind(comp) }
    repeat(10) {
      if (PayNotificationListener.connected) return true
      runCatching { Thread.sleep(120) }
    }
    if (!hasPermission()) return false
    val res = runCatching { sh("cmd notification allow_listener ${comp.flattenToString()}") }.getOrNull() ?: return false
    if (res.first != 0) return PayNotificationListener.connected
    repeat(10) {
      if (PayNotificationListener.connected) return true
      runCatching { Thread.sleep(120) }
    }
    return PayNotificationListener.connected
  }

  /** Blocking; call from a background dispatcher. */
  fun grantAll(ctx: Context): Report {
    if (!hasPermission()) return Report(false, emptyList())
    val pkg = ctx.packageName
    val script = scriptFor(ctx)
    val jobs = ArrayList<Job>()
    runCatching { sh(script) }.getOrElse { return Report(false, listOf(Job("执行 shell", false, it.message.orEmpty()))) }
    val overlayOk = runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)
    val listenerOk = runCatching {
      val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
      flat.split(":").any { it.contains(pkg) }
    }.getOrDefault(false)
    val batteryOk = runCatching {
      ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)
    }.getOrDefault(false)
    val accOk = runCatching { readPerms(ctx).accessibility }.getOrDefault(false)
    jobs += Job("悬浮窗权限", overlayOk, if (overlayOk) "已允许" else "可能被系统拦截，需手动确认")
    jobs += Job("通知使用权", listenerOk, if (listenerOk) "已开启" else "未生效")
    jobs += Job("省电白名单", batteryOk, if (batteryOk) "已加入" else "未生效")
    jobs += Job("通知权限", readPerms(ctx).notif, "")
    jobs += Job("顶部灵动岛（无障碍）", accOk, if (accOk) "已开启" else "需在无障碍里手动打开")
    val allOk = overlayOk && listenerOk && accOk
    return Report(allOk, jobs)
  }
}
