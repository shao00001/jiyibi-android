package com.jiyibi.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jiyibi.app.data.NotifyParser
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayGate
import com.jiyibi.app.data.ParseLog
import com.jiyibi.app.data.ParseResult
import com.jiyibi.app.data.ParseSource
import com.jiyibi.app.data.RecentPay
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
    ParseLog.ensureLoaded(applicationContext)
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
    val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)
    val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)
    val rawBigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
    val rawSubText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
    val rawLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
    val parts = mutableListOf<String>()
    rawTitle?.let { parts += it.toString() }
    rawText?.let { parts += it.toString() }
    rawBigText?.let { parts += it.toString() }
    rawSubText?.let { parts += it.toString() }
    rawLines?.forEach { it?.let { line -> parts += line.toString() } }
    // 原始字段脱敏短摘要：即使解析结论是忽略 / 无金额 / 非支付，也随同一条记录一起留档，便于排查。
    val rawSummary = buildRawSummary(rawTitle, rawText, rawBigText, rawSubText, rawLines)

    val event = NotifyParser.parse(pkg, parts, s.postTime) ?: run {
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = pkgLabel(pkg),
        title = parts.firstOrNull().orEmpty(),
        result = ParseResult.IGNORED,
        reason = "无金额或未识别为支付通知",
        raw = rawSummary,
      )
      return
    }
    Log.d(TAG, "parsed pkg=$pkg dir=${event.direction} cents=${event.amountCents} merchant=${event.merchant} peer=${event.peer}")

    if (event.direction == PayDirection.IGNORE) {
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = event.channel,
        title = event.title,
        direction = ParseLog.directionLabel(event.direction),
        result = ParseResult.IGNORED,
        reason = "非支付或噪声通知",
        raw = rawSummary,
      )
      return
    }

    // Same notification updates repeatedly (e.g. grouped "3 条新消息"); key + direction + amount dedupes it.
    val fingerprint = "${s.key}|${event.direction}|${event.amountCents}|${event.peer}"
    val now = System.currentTimeMillis()
    synchronized(recent) {
      val last = recent[fingerprint]
      if (last != null && now - last < 8_000L) {
        ParseLog.record(
          source = ParseSource.NOTIFICATION,
          app = event.channel,
          title = event.title,
          amountCents = event.amountCents,
          direction = ParseLog.directionLabel(event.direction),
          result = ParseResult.IGNORED,
          reason = "重复通知",
          raw = rawSummary,
        )
        return
      }
      recent[fingerprint] = now
      if (recent.size > 24) recent.entries.removeAll { now - it.value > 60_000L }
    }

    // 手动识屏刚接管了同一笔（同渠道同金额，不区分方向）：自动路径让位，不重复弹卡/入账。
    if (RecentPay.manualAlreadyHandled(event.channel, event.amountCents)) {
      Log.d(TAG, "skipped: manual capture already handles cents=${event.amountCents}")
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = event.channel,
        title = event.title,
        amountCents = event.amountCents,
        direction = ParseLog.directionLabel(event.direction),
        result = ParseResult.IGNORED,
        reason = "手动识屏已处理同一笔",
        raw = rawSummary,
      )
      return
    }

    // 无障碍读屏兜底（微信收银台「支付成功」页）也可能刚认到同一笔：同渠道/方向/金额只处理一次。
    if (!PayGate.claim(event.channel, event.direction, event.amountCents)) {
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = event.channel,
        title = event.title,
        amountCents = event.amountCents,
        direction = ParseLog.directionLabel(event.direction),
        result = ParseResult.IGNORED,
        reason = "读屏路径已处理同一笔",
        raw = rawSummary,
      )
      return
    }

    // 通知路径已受理这笔支付：让无障碍收银台兜底立即停止盯屏，避免入账后仍继续截图 OCR。
    IslandAccessibilityService.instance?.onPaymentHandledByNotification()

    // 退款到账：按退款冲减处理（写负向收入并把原收入标记已退），不弹岛。
    if (event.isRefund) {
      val tx = Ledger.applyRefundEvent(event)
      if (tx != null) {
        RecentPay.record(event.channel, event.amountCents, event.direction, RecentPay.Source.AUTO)
        ParseLog.record(
          source = ParseSource.NOTIFICATION,
          app = event.channel,
          title = event.title.ifEmpty { event.peer.ifEmpty { "退款到账" } },
          amountCents = event.amountCents,
          direction = ParseLog.directionLabel(event.direction),
          result = ParseResult.REFUND,
          reason = "退款冲减原收入",
          raw = rawSummary,
        )
        Log.d(TAG, "refund recorded cents=${event.amountCents} of=${tx.refundOf}")
      } else {
        ParseLog.record(
          source = ParseSource.NOTIFICATION,
          app = event.channel,
          title = event.title,
          amountCents = event.amountCents,
          direction = ParseLog.directionLabel(event.direction),
          result = ParseResult.IGNORED,
          reason = "退款入账失败",
          raw = rawSummary,
        )
      }
      return
    }

    // 收入自动入账：开启「收款账本」或命中已启用的收入规则时直接静默入账，不再逐笔弹岛确认。
    if (event.direction == PayDirection.INCOME && Ledger.shouldAutoBookIncome(event)) {
      val tx = Ledger.autoBookIncome(event)
      if (tx != null) {
        RecentPay.record(event.channel, event.amountCents, event.direction, RecentPay.Source.AUTO)
        ParseLog.record(
          source = ParseSource.NOTIFICATION,
          app = event.channel,
          title = event.peer.ifEmpty { event.title },
          amountCents = event.amountCents,
          direction = ParseLog.directionLabel(event.direction),
          result = ParseResult.SILENT_INCOME,
          reason = "收入规则自动入账",
          raw = rawSummary,
        )
        val yuan = String.format(java.util.Locale.US, "%.2f", tx.amountCents / 100.0)
        IslandController.toast(this, "已记收款 ¥$yuan，可在账本中撤销")
        Log.d(TAG, "income auto-recorded cents=${event.amountCents} category=${tx.category}")
        return
      }
    }

    // 命中已启用的规则：静默自动入账，不弹灵动岛（hits 由 putRule 累加）。
    if (event.direction == PayDirection.EXPENSE) {
      val rule = Ledger.findRule(event.merchant)?.takeIf { it.enabled }
      if (rule != null) {
        Ledger.addFromIsland(event, rule.category, saveRule = true)
        RecentPay.record(event.channel, event.amountCents, event.direction, RecentPay.Source.AUTO)
        ParseLog.record(
          source = ParseSource.NOTIFICATION,
          app = event.channel,
          title = event.merchant.ifEmpty { event.title },
          amountCents = event.amountCents,
          direction = ParseLog.directionLabel(event.direction),
          result = ParseResult.BOOKED,
          reason = "规则自动入账",
          raw = rawSummary,
        )
        Log.d(TAG, "auto-recorded by rule merchant=${rule.merchant} category=${rule.category}")
        return
      }
    }

    val shown = IslandController.show(this, event)
    if (shown) {
      RecentPay.record(event.channel, event.amountCents, event.direction, RecentPay.Source.AUTO)
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = event.channel,
        title = event.merchant.ifEmpty { event.title },
        amountCents = event.amountCents,
        direction = ParseLog.directionLabel(event.direction),
        result = ParseResult.PENDING,
        reason = "已弹岛等待确认",
        raw = rawSummary,
      )
    } else {
      // 没有悬浮窗权限/展示不出来时不能丢单：直接放进「待确认」，让用户进 App 补确认。
      Ledger.addPendingFromEvent(event)
      ParseLog.record(
        source = ParseSource.NOTIFICATION,
        app = event.channel,
        title = event.merchant.ifEmpty { event.title },
        amountCents = event.amountCents,
        direction = ParseLog.directionLabel(event.direction),
        result = ParseResult.PENDING,
        reason = "悬浮窗不可用，已存待确认",
        raw = rawSummary,
      )
      Log.w(TAG, "island not shown (overlay permission missing?), queued as pending")
    }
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
  private fun pkgLabel(pkg: String): String = when (pkg) {
    NotifyParser.WECHAT -> "微信"
    NotifyParser.ALIPAY -> "支付宝"
    else -> pkg
  }

  /**
   * 把通知标题 / 正文 / 详情 / 副标 / 文字行拼成脱敏短摘要：字段间用 ` | ` 拼接，
   * ≥8 位的连续数字段（订单号 / 流水号）中段打码，金额型短数字不动；总长截断到 120 字。
   */
  private fun buildRawSummary(
    title: CharSequence?,
    text: CharSequence?,
    bigText: CharSequence?,
    subText: CharSequence?,
    lines: Array<out CharSequence>?,
  ): String {
    val chunks = mutableListOf<String>()
    fun add(label: String, value: CharSequence?) {
      val v = value?.toString()?.trim().orEmpty()
      if (v.isNotEmpty()) chunks += "$label:$v"
    }
    add("标题", title)
    add("正文", text)
    add("详情", bigText)
    add("副标", subText)
    lines?.forEach { add("行", it) }
    return desensitize(chunks.joinToString(" | ")).take(MAX_RAW_SUMMARY_LEN)
  }

  private fun desensitize(input: String): String =
    longNumberRe.replace(input) { match ->
      val d = match.value
      if (d.length < 8) d else d.take(3) + "***" + d.takeLast(3)
    }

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
    private const val MAX_RAW_SUMMARY_LEN = 120

    /** ≥8 位连续数字（订单号 / 流水号）；金额型短数字（如 0.10）不会命中。 */
    private val longNumberRe = Regex("""\d{8,}""")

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
