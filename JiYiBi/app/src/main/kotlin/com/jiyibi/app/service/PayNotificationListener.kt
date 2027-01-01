package com.jiyibi.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jiyibi.app.data.NotifyParser
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayGate
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.shizuku.ShizukuGrant
import com.jiyibi.app.ui.Ledger

/**
 * Watches only WeChat and Alipay notifications, pulls the visible text out,
 * and hands the merged text to [NotifyParser]. Expense events pop the island.
 */
class PayNotificationListener : NotificationListenerService() {

  override fun onListenerConnected() {
    super.onListenerConnected()
    connected = true
    IslandPrefs.init(this)
    Ledger.init(this)
    Log.i(TAG, "listener connected")
    syncFocusNotifications()
    // If the system unbound our accessibility service while this listener stayed alive,
    // restore the top-edge island host through Shizuku (no-op when already enabled).
    Thread({
      runCatching { ShizukuGrant.healAccessibility(applicationContext) }
    }, "island-heal").start()
  }

  override fun onNotificationPosted(sbn: StatusBarNotification?) {
    val s = sbn ?: return
    // Track Xiaomi focus notifications (super-island sources) from every app, not just the
    // payment ones, so our island can yield while another app's super island is on screen.
    trackFocus(s, posted = true)
    val pkg = s.packageName ?: return
    if (pkg !in NotifyParser.WATCHED) return

    val n = s.notification ?: return
    val extras = n.extras ?: return
    val parts = mutableListOf<String>()
    extras.getCharSequence(Notification.EXTRA_TITLE)?.let { parts += it.toString() }
    extras.getCharSequence(Notification.EXTRA_TEXT)?.let { parts += it.toString() }
    extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { parts += it.toString() }
    extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { parts += it.toString() }
    extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { it?.let { line -> parts += line.toString() } }

    val event = NotifyParser.parse(pkg, parts, s.postTime) ?: return
    Log.d(TAG, "parsed pkg=$pkg dir=${event.direction} cents=${event.amountCents} merchant=${event.merchant} peer=${event.peer}")

    if (event.direction == PayDirection.IGNORE) return

    // Same notification updates repeatedly (e.g. grouped "3 条新消息"); key + direction + amount dedupes it.
    val fingerprint = "${s.key}|${event.direction}|${event.amountCents}|${event.peer}"
    val now = System.currentTimeMillis()
    synchronized(recent) {
      val last = recent[fingerprint]
      if (last != null && now - last < 8_000L) return
      recent[fingerprint] = now
      if (recent.size > 24) recent.entries.removeAll { now - it.value > 60_000L }
    }

    // 无障碍读屏兜底（微信收银台「支付成功」页）也可能刚认到同一笔：同渠道/方向/金额只处理一次。
    if (!PayGate.claim(event.channel, event.direction, event.amountCents)) return

    // 命中已启用的规则：静默自动入账，不弹灵动岛（hits 由 putRule 累加）。
    if (event.direction == PayDirection.EXPENSE) {
      val rule = Ledger.findRule(event.merchant)?.takeIf { it.enabled }
      if (rule != null) {
        Ledger.addFromIsland(event, rule.category, saveRule = true)
        Log.d(TAG, "auto-recorded by rule merchant=${rule.merchant} category=${rule.category}")
        return
      }
    }

    val shown = IslandController.show(this, event)
    if (!shown) Log.w(TAG, "island not shown (overlay permission missing?)")
  }

  override fun onListenerDisconnected() {
    connected = false
    super.onListenerDisconnected()
  }

  override fun onNotificationRemoved(sbn: StatusBarNotification?) {
    val s = sbn ?: return
    trackFocus(s, posted = false)
  }

  /**
   * Xiaomi renders a super island / focus notification when the notification carries a
   * `miui.focus*` extra (`miui.focus.param`, `miui.focus.param.media`, `miui.focus.pic`, …).
   * We only look at the extra keys — never the content — and only to know "some other app
   * has a super island up right now".
   */
  private fun hasFocusExtras(sbn: StatusBarNotification): Boolean {
    val extras = sbn.notification?.extras ?: return false
    return extras.keySet().any { it.startsWith("miui.focus") }
  }

  private fun trackFocus(sbn: StatusBarNotification, posted: Boolean) {
    if (sbn.packageName == packageName) return
    val isFocus = posted && hasFocusExtras(sbn)
    val changed = synchronized(focusLock) {
      if (isFocus) focusKeys.add(sbn.key) else focusKeys.remove(sbn.key)
    }
    if (changed) publishFocus()
  }

  private fun syncFocusNotifications() {
    val active = runCatching { activeNotifications }.getOrNull() ?: return
    synchronized(focusLock) {
      focusKeys.clear()
      active.forEach { s ->
        if (s != null && s.packageName != packageName && hasFocusExtras(s)) focusKeys.add(s.key)
      }
    }
    lastFocusActive = null
    publishFocus()
  }

  private fun publishFocus() {
    val active = synchronized(focusLock) { focusKeys.isNotEmpty() }
    if (active == lastFocusActive) return
    lastFocusActive = active
    IslandController.onFocusNotificationsChanged(active)
  }

  companion object {
    private const val TAG = "PayListener"

    /**
     * 监听服务此刻是否真的被系统绑定着。
     * MIUI / HyperOS 覆盖安装后会把这个服务留在「通知使用权」列表里，却不再把它绑上，
     * 这时 connected 为 false —— 付款通知根本收不到，需要 [ShizukuGrant.healListener] 主动拉回连接。
     */
    @Volatile
    var connected: Boolean = false
      private set

    private val recent = HashMap<String, Long>()
    private val focusLock = Any()
    private val focusKeys = HashSet<String>()
    @Volatile
    private var lastFocusActive: Boolean? = null
  }
}
