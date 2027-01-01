package com.jiyibi.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayEvent
import com.jiyibi.app.data.PayGate
import com.jiyibi.app.data.ScreenPay
import com.jiyibi.app.data.WeChatPayScreen
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.ui.Ledger
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Optional helper service. Its main job is to host the payment island overlay at the very
 * top edge of the screen: an accessibility overlay (TYPE_ACCESSIBILITY_OVERLAY) is the one
 * third-party window that is layered *above* the status bar, so the capsule can wrap the
 * front camera and sit over the status icons it overlaps.
 *
 * It also mirrors two system states the island has to respect, the same way HyperOS' own
 * DynamicIsland does (see HyperIsland ISLAND.md: window-level temp hide on shade expand /
 * pull threshold, and "another island is visible" yield):
 *  - whether the notification shade / control center is open (island temp-hides);
 *  - whether SystemUI's own DynamicIslandWindow is currently showing another app's super
 *    island (our island yields below it instead of covering it).
 *
 * 读屏兜底：在拼多多等 App 里用微信支付时微信不发系统通知，通知监听收不到东西；
 * 但微信收银台付款完成后一定会显示「支付成功 ¥xx.xx」。这里只在刚看到微信收银台
 * （WXPayEntryActivity / OrderHandlerUI 等）后的短时间窗口内读取微信页面文字，命中
 * 「支付成功 + 金额」就弹灵动岛。其它时候不读任何页面文字。
 */
class IslandAccessibilityService : AccessibilityService() {

  private val handler = Handler(Looper.getMainLooper())
  private val inspectRunnable = Runnable { inspectWindows() }
  private var lastShade = false
  private var lastSystemIsland: Boolean? = null
  private var lastSystemIslandExpanded = false

  // ---- 微信收银台「支付成功」读屏兜底 ----
  /** 最近一次看到微信收银台页面的时刻（elapsedRealtime）；0 表示当前不在读屏窗口内。 */
  @Volatile
  private var payUiSeenAt = 0L
  /** 拉起微信收银台的那个 App 的包名（用来猜商户名，例如拼多多）。 */
  private var payerPkg = ""
  /** 最近一个前台普通 App 的包名（微信出现之前的那个就是收银台的发起方）。 */
  private var lastOtherPkg = ""
  private var payScanPending = false
  private var lastScanText = ""
  private var lastWxEvtLogAt = 0L
  /** 最近一次已处理的付款（分）与时刻：同一个「支付成功」页反复回到前台时不要重复入账。 */
  private var lastRecordedCents = 0
  private var lastRecordedAt = 0L
  /** 本次盯屏是被哪个微信页面类名触发的（Remittance* = 给好友转账流程）。 */
  private var armedCls = ""
  /** 本次盯屏会话累计的 OCR 文字（去重，用于找「转给谁」）。 */
  private val sessionLines = LinkedHashSet<String>()
  private val payScan = Runnable {
    payScanPending = false
    scanWeChatPayScreen()
  }

  // ---- 截图 + 本机 OCR ----
  // 微信的「支付成功」页是轻应用（Flutter）页面，无障碍树里没有任何文字节点，读屏读不到，
  // 只能截图后在本机识别文字。只有看到微信收银台后的读屏窗口内、且微信在前台时才会截图。
  private val ocrExecutor = Executors.newSingleThreadExecutor()
  private var recognizer: TextRecognizer? = null
  @Volatile
  private var ocrBusy = false
  private var lastOcrAt = 0L
  private val ocrTick: Runnable = Runnable {
    if (instance !== this || payUiSeenAt == 0L) return@Runnable
    if (SystemClock.elapsedRealtime() - payUiSeenAt > PAY_SCAN_WINDOW_MS) {
      stopPayScan()
      return@Runnable
    }
    tryOcrScreenshot()
    handler.postDelayed(ocrTick, OCR_INTERVAL_MS)
  }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    IslandPrefs.init(applicationContext)
    Ledger.init(applicationContext)
    IslandController.onAccessibilityChanged(true)
    handler.removeCallbacks(inspectRunnable)
    handler.postDelayed(inspectRunnable, 150L)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    val e = event ?: return
    // The shade opening is reported as a SystemUI window-state change; closing it often
    // reports whichever app regains focus, or only a windows-changed event. Listen to all
    // window events and debounce: an event burst costs one cheap window scan.
    val interesting = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
      e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
    if (interesting) {
      handler.removeCallbacks(inspectRunnable)
      handler.postDelayed(inspectRunnable, DEBOUNCE_MS)
    }

    // ---- 读屏兜底的状态机（只有微信的窗口事件才会做实际工作） ----
    val pkg = e.packageName?.toString().orEmpty()
    if (pkg == WECHAT) {
      val cls = e.className?.toString().orEmpty()
      if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWxEvtLogAt > 500L) {
          lastWxEvtLogAt = now
          Log.d(TAG, "wxEvt cls=$cls")
        }
      }
      if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && looksLikePayUi(cls)) {
        if (cls.contains("WXPayEntryActivity") || cls.contains("OrderHandlerUI") ||
          cls.contains("RemittanceAdapterUI") || cls.contains("RemittanceBusiUI")
        ) {
          // 新的支付/转账流程开始（收银台入口或转账金额页），允许识别与上次相同金额的新付款
          lastRecordedCents = 0
        }
        payUiSeenAt = SystemClock.elapsedRealtime()
        payerPkg = lastOtherPkg
        armedCls = cls
        lastScanText = ""
        synchronized(sessionLines) { sessionLines.clear() }
        Log.d(TAG, "payUi armed cls=$cls payer=$payerPkg")
        handler.removeCallbacks(ocrTick)
        handler.postDelayed(ocrTick, OCR_FIRST_DELAY_MS)
      }
    } else if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isUserApp(pkg)) {
      lastOtherPkg = pkg
    }
    if (payUiSeenAt != 0L && (
      e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
        e.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
        e.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        )
    ) {
      if (SystemClock.elapsedRealtime() - payUiSeenAt > PAY_SCAN_WINDOW_MS) {
        stopPayScan()
      } else if (!payScanPending) {
        payScanPending = true
        handler.postDelayed(payScan, PAY_SCAN_DEBOUNCE_MS)
      }
    }
  }

  override fun onInterrupt() = Unit

  override fun onUnbind(intent: Intent?): Boolean {
    instance = null
    handler.removeCallbacks(inspectRunnable)
    handler.removeCallbacks(payScan)
    handler.removeCallbacks(ocrTick)
    payScanPending = false
    payUiSeenAt = 0L
    lastScanText = ""
    lastShade = false
    lastSystemIsland = null
    lastSystemIslandExpanded = false
    IslandController.onShadeChanged(false)
    IslandController.onSystemIslandChanged(null)
    IslandController.onSystemIslandExpanded(false)
    IslandController.onAccessibilityChanged(false)
    return super.onUnbind(intent)
  }

  private fun inspectWindows() {
    if (instance !== this) return
    val wins = runCatching { windows }.getOrNull() ?: return
    if (wins.isEmpty()) return
    val dm = resources.displayMetrics
    val screenH = dm.heightPixels
    val screenW = dm.widthPixels
    var shade = false
    var islandVisible = false
    var islandExpanded = false
    var sawSystemWindow = false
    val b = Rect()
    for (w in wins) {
      val title = runCatching { w.title?.toString() }.getOrNull().orEmpty()
      w.getBoundsInScreen(b)
      if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM ||
        w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        sawSystemWindow = true
      }
      val looksLikeShade = title.contains("NotificationShade", ignoreCase = true) ||
        title.contains("QuickSettings", ignoreCase = true) ||
        // Fallback for builds that leave the title empty: a SYSTEM window pinned to the
        // top edge that covers a large part of the screen is the expanded shade, not a
        // dialog or volume panel.
        (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && b.top <= 0 && b.width() > 0 &&
          b.height() > screenH * 0.3f)
      if (looksLikeShade && b.top <= 0 && b.width() >= screenW * 0.9f && b.height() > 0) {
        // 下拉一点点（超过阈值）就已经算展开：窗口从顶部出现并开始增高。
        if (b.height() > screenH * SHADE_MIN_FRACTION) shade = true
      }
      if (title.contains("DynamicIsland", ignoreCase = true)) {
        if (b.width() > 0 && b.height() > 0) islandVisible = true
        // A summary island (small/big) is ~100-160px tall; the expanded card with its
        // actions/buttons takes a good fifth of the screen or more.
        if (b.height() > screenH * ISLAND_EXPANDED_FRACTION) islandExpanded = true
      }
    }
    if (shade != lastShade) {
      lastShade = shade
      Log.d(TAG, "shadeOpen=$shade")
      IslandController.onShadeChanged(shade)
    }
    // Only report "no other island" when this service can actually see system windows
    // (i.e. has seen at least one); otherwise leave the answer unknown so the
    // focus-notification fallback still works.
    val islandSignal: Boolean? = when {
      islandVisible -> true
      sawSystemWindow -> false
      else -> null
    }
    if (islandSignal != null && islandSignal != lastSystemIsland) {
      lastSystemIsland = islandSignal
      Log.d(TAG, "systemIslandVisible=$islandSignal")
      IslandController.onSystemIslandChanged(islandSignal)
    }
    if (islandExpanded != lastSystemIslandExpanded) {
      lastSystemIslandExpanded = islandExpanded
      Log.d(TAG, "systemIslandExpanded=$islandExpanded")
      IslandController.onSystemIslandExpanded(islandExpanded)
    }
  }

  // ---- 微信收银台「支付成功」读屏 / 截图 OCR 兜底 ----

  private fun stopPayScan() {
    payUiSeenAt = 0L
    lastScanText = ""
    handler.removeCallbacks(ocrTick)
    handler.removeCallbacks(payScan)
    payScanPending = false
  }

  private fun scanWeChatPayScreen() {
    if (instance !== this || payUiSeenAt == 0L) return
    if (SystemClock.elapsedRealtime() - payUiSeenAt > PAY_SCAN_WINDOW_MS) {
      stopPayScan()
      return
    }
    val texts = collectWeChatTexts()
    if (texts.isEmpty()) return
    // 只在文字变化时打一条调试日志，方便真机付款后核对微信成功页到底显示了什么
    val snapshot = texts.joinToString(" | ").take(300)
    if (snapshot != lastScanText) {
      lastScanText = snapshot
      Log.d(TAG, "payScan: $snapshot")
    }
    val hit = WeChatPayScreen.parse(texts, payerLabel(payerPkg)) ?: return
    stopPayScan()
    dispatchScreenPay(hit)
  }

  /** 周期性地对微信前台的画面截一张图做本机 OCR（只有收银台后的读屏窗口内才会走到这里）。 */
  private fun tryOcrScreenshot() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    if (ocrBusy || payUiSeenAt == 0L) return
    val now = SystemClock.elapsedRealtime()
    if (now - lastOcrAt < OCR_INTERVAL_MS) return
    if (!isWeChatForeground()) return
    ocrBusy = true
    lastOcrAt = now
    takeScreenshotSafe { lines ->
      ocrBusy = false
      if (lines.isEmpty() || payUiSeenAt == 0L) return@takeScreenshotSafe
      synchronized(sessionLines) {
        for (l in lines) {
          val t = l.trim()
          if (t.isNotEmpty() && sessionLines.size < 400) sessionLines.add(t)
        }
      }
      val hit = WeChatPayScreen.parse(lines, payerLabel(payerPkg)) ?: return@takeScreenshotSafe
      val session = synchronized(sessionLines) { sessionLines.toList() }
      val peer = WeChatPayScreen.extractPeer(session)
      Log.d(TAG, "ocrHit: " + lines.joinToString(" | ").take(200) + " peer=" + peer + " armedBy=" + armedCls)
      dumpOcrSession(peer, lines)
      stopPayScan()
      handler.post { dispatchScreenPay(hit.copy(peer = peer)) }
    }
  }

  /** 截一张当前屏幕并用 ML Kit 中文识别出文字行；失败时回调空列表。 */
  private fun takeScreenshotSafe(cb: (List<String>) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      cb(emptyList())
      return
    }
    val started = runCatching {
      takeScreenshot(
        Display.DEFAULT_DISPLAY,
        ocrExecutor,
        object : TakeScreenshotCallback {
          override fun onSuccess(result: ScreenshotResult) {
            var bmp: Bitmap? = null
            val hb = result.hardwareBuffer
            try {
              bmp = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
            } catch (t: Throwable) {
              Log.d(TAG, "shot bitmap error: ${t.message}")
            } finally {
              runCatching { hb.close() }
            }
            val img = bmp
            if (img == null) {
              cb(emptyList())
              return
            }
            val client = recognizer ?: TextRecognition.getClient(
              ChineseTextRecognizerOptions.Builder().build()
            ).also { recognizer = it }
            runCatching {
              client.process(InputImage.fromBitmap(img, 0))
                .addOnSuccessListener(ocrExecutor) { text ->
                  val lines = ArrayList<String>()
                  for (b in text.textBlocks) for (l in b.lines) lines += l.text
                  cb(lines)
                }
                .addOnFailureListener(ocrExecutor) { e ->
                  Log.d(TAG, "ocr failed: ${e.message}")
                  cb(emptyList())
                }
            }.onFailure { cb(emptyList()) }
          }

          override fun onFailure(errorCode: Int) {
            Log.d(TAG, "takeScreenshot failed code=$errorCode")
            cb(emptyList())
          }
        },
      )
    }
    if (started.isFailure) {
      Log.d(TAG, "takeScreenshot threw: ${started.exceptionOrNull()?.message}")
      cb(emptyList())
    }
  }

  /** 当前前台窗口是不是微信（收银台 / 支付成功页都算）。 */
  private fun isWeChatForeground(): Boolean {
    val r = runCatching { rootInActiveWindow }.getOrNull() ?: return false
    return r.packageName?.toString() == WECHAT
  }

  /** 读屏/OCR 认到一笔微信付款：去重 → 命中已启用规则静默入账，否则弹灵动岛。 */
  private fun dispatchScreenPay(hit: ScreenPay) {
    stopPayScan()
    val now = SystemClock.elapsedRealtime()
    if (hit.amountCents == lastRecordedCents && now - lastRecordedAt < SAME_SUCCESS_PAGE_MS) {
      Log.d(TAG, "screen-pay skipped: same success page already handled cents=${hit.amountCents}")
      return
    }
    val isTransfer = armedCls.contains("Remittance")
    val direction = if (isTransfer) PayDirection.TRANSFER else PayDirection.EXPENSE
    if (!PayGate.claim("微信", direction, hit.amountCents)) {
      Log.d(TAG, "screen-pay skipped as duplicate cents=${hit.amountCents}")
      return
    }
    lastRecordedCents = hit.amountCents
    lastRecordedAt = now
    armedCls = ""
    val ev = PayEvent(
      pkg = WECHAT,
      channel = "微信",
      amountCents = hit.amountCents,
      merchant = if (isTransfer) "" else hit.merchant,
      direction = direction,
      title = if (isTransfer) "微信转账" else "微信支付",
      text = (if (isTransfer) "转账成功 ¥" else "支付成功 ¥") + String.format(Locale.US, "%.2f", hit.amountCents / 100.0),
      timestamp = System.currentTimeMillis(),
      peer = if (isTransfer) hit.peer else "",
    )
    if (isTransfer) {
      // 给好友转账：没有常付规则一说，直接弹灵动岛让用户选分类（卡片标题会显示「转给 XX」）
      val shown = IslandController.show(this, ev)
      Log.d(TAG, "screen-pay transfer cents=${hit.amountCents} peer=${hit.peer} shown=$shown")
      return
    }
    val rule = hit.merchant.takeIf { it.isNotEmpty() }?.let { Ledger.findRule(it) }?.takeIf { it.enabled }
    if (rule != null) {
      Ledger.addFromIsland(ev, rule.category, saveRule = true)
      Log.d(TAG, "screen-pay auto-recorded merchant=${hit.merchant} cents=${hit.amountCents} category=${rule.category}")
      return
    }
    val shown = IslandController.show(this, ev)
    Log.d(TAG, "screen-pay detected cents=${hit.amountCents} merchant=${hit.merchant} shown=$shown")
  }

  /** 调试用：把一次识别成功的整段 OCR 文字写到 filesDir/ocr_diag.txt，方便事后校准「转给谁」的提取规则。 */
  private fun dumpOcrSession(peer: String, lines: List<String>) {
    runCatching {
      val f = java.io.File(filesDir, "ocr_diag.txt")
      if (f.length() > 150_000) f.delete()
      val session = synchronized(sessionLines) { sessionLines.toList() }
      val sb = StringBuilder()
      val ts = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
      sb.append("=== ").append(ts).append(" peer=").append(peer).append(" armedBy=").append(armedCls).append('\n')
      sb.append("[session ").append(session.size).append("]\n")
      for (l in session) sb.append(l).append('\n')
      sb.append("[frame]\n")
      for (l in lines) sb.append(l).append('\n')
      f.appendText(sb.toString())
    }
  }

  /** Debug hook for adb tests: pretend the WeChat cashier success page showed this amount. */
  fun debugScreenPay(amountCents: Int, merchant: String) {
    if (amountCents <= 0) return
    dispatchScreenPay(ScreenPay(amountCents, merchant))
  }

  /** Debug hook: OCR the current screen and log the lines (no island, no recording). */
  fun debugOcrTest() {
    takeScreenshotSafe { lines ->
      Log.d(TAG, "ocrTest: " + lines.joinToString(" | ").take(400))
    }
  }

  /** 读出微信当前窗口里的全部可见文字（仅当状态机处于收银台后的读屏窗口内才会被调用）。 */
  private fun collectWeChatTexts(): List<String> {
    val out = LinkedHashSet<String>()
    var found = false
    val wins = runCatching { windows }.getOrNull().orEmpty()
    for (w in wins) {
      val r = runCatching { w.root }.getOrNull() ?: continue
      if (r.packageName?.toString() != WECHAT) continue
      found = true
      collectTexts(r, out, 0)
    }
    if (!found) {
      val r = runCatching { rootInActiveWindow }.getOrNull()
      if (r != null && r.packageName?.toString() == WECHAT) collectTexts(r, out, 0)
    }
    return out.toList()
  }

  private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableSet<String>, depth: Int) {
    if (node == null || depth > 40 || out.size >= 300) return
    runCatching { node.text?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { out += it }
    runCatching { node.contentDescription?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { out += it }
    val n = runCatching { node.childCount }.getOrDefault(0)
    for (i in 0 until minOf(n, 80)) {
      val c = runCatching { node.getChild(i) }.getOrNull() ?: continue
      collectTexts(c, out, depth + 1)
    }
  }

  private fun looksLikePayUi(cls: String): Boolean = PAY_UI_CLASSES.any { cls.contains(it) }

  /** 普通第三方 App（排除系统界面 / 桌面 / 输入法这类，避免把商户名猜错）。 */
  private fun isUserApp(pkg: String): Boolean {
    if (pkg.isEmpty() || pkg == packageName || pkg == WECHAT) return false
    if (pkg.startsWith("android") || pkg.startsWith("com.android.")) return false
    if (pkg.startsWith("com.miui.") || pkg.startsWith("com.xiaomi.") || pkg.startsWith("com.google.")) return false
    return true
  }

  /** 拉起微信收银台的 App → 商户名（只列常见购物/生活类，认不出就留空）。 */
  private fun payerLabel(pkg: String): String = when (pkg) {
    "com.xunmeng.pinduoduo" -> "拼多多"
    "com.taobao.taobao" -> "淘宝"
    "com.tmall.wireless" -> "天猫"
    "com.jingdong.app.mall" -> "京东"
    "com.sankuai.meituan" -> "美团"
    "com.ss.android.ugc.aweme" -> "抖音"
    "com.xingin.xhs" -> "小红书"
    "com.taobao.idlefish" -> "闲鱼"
    "com.tencent.mobileqq" -> "QQ"
    else -> ""
  }

  companion object {
    private const val TAG = "IslandA11y"
    private const val DEBOUNCE_MS = 60L

    /** Height of the shade window (fraction of screen height) that counts as "open". */
    private const val SHADE_MIN_FRACTION = 0.04f

    /** DynamicIslandWindow taller than this fraction of the screen = expanded card. */
    private const val ISLAND_EXPANDED_FRACTION = 0.20f

    private const val WECHAT = "com.tencent.mm"

    /** 看到微信收银台后，最多盯这么久找「支付成功」页。 */
    private const val PAY_SCAN_WINDOW_MS = 90_000L
    private const val PAY_SCAN_DEBOUNCE_MS = 120L
    /** 首张截图的延迟（等成功页画出来）与之后的 OCR 间隔（系统限速：两次截图请求间隔须 >333ms）。 */
    private const val OCR_FIRST_DELAY_MS = 200L
    private const val OCR_INTERVAL_MS = 400L

    /** 同一个成功页（同金额）在这段时间内反复被看到，只记一次。 */
    private const val SAME_SUCCESS_PAGE_MS = 300_000L

    /**
     * 微信支付/转账相关的 Activity 类名。
     * 注意：拼多多内微信支付的界面实际是 `com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI`
     * （轻应用/Flutter 页）。WXPayEntryActivity → OrderHandlerUI → WxaLiteAppTransparentLiteUI 常在
     * 200ms 内连续切换，系统会合并窗口事件，最后送到的往往是 WxaLiteAppTransparentLiteUI，所以它必须在内。
     * RemittanceAdapterUI / RemittanceBusiUI 是微信「给好友转账」的金额输入/确认页（真机 22:28 实测），
     * 先纳入触发名单用于采集转账成功页的 OCR 文案。
     */
    private val PAY_UI_CLASSES = listOf(
      "WXPayEntryActivity", "OrderHandlerUI", "WalletPay", "PayResult", "WalletIndexUI", "WxaLiteApp",
      "RemittanceBusiUI", "RemittanceAdapterUI",
    )

    @Volatile
    var instance: IslandAccessibilityService? = null
      private set
  }
}
