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
import com.jiyibi.app.data.ManualPay
import com.jiyibi.app.data.ManualPayScreen
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayEvent
import com.jiyibi.app.data.PayGate
import com.jiyibi.app.data.ParseLog
import com.jiyibi.app.data.ParseResult
import com.jiyibi.app.data.ParseSource
import com.jiyibi.app.data.RecentPay
import com.jiyibi.app.data.ScreenPay
import com.jiyibi.app.data.WeChatPayScreen
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.ui.Ledger
import java.util.Locale
import java.util.concurrent.Executors

/** 通知栏磁贴手动识屏的结果，透明触发页据此决定提示什么。 */
enum class ManualCaptureResult {
  /** 已认出并弹出灵动岛确认卡。 */
  SHOWN,
  /** 当前页不是支付/转账结果页，或认不出金额。 */
  NONE,
  /** 上一次手动识屏还没结束。 */
  BUSY,
  /** 这笔刚被自动路径识别过，手动让位。 */
  ALREADY_AUTO,
  /** 灵动岛上已经在等确认同一笔（或刚刚才弹过）。 */
  ALREADY_SHOWN,
  /** 灵动岛上还有另一笔待确认，先让用户处理它。 */
  OTHER_PENDING,
  /** 灵动岛没弹出来（缺悬浮窗权限等）。 */
  NOT_SHOWN,
  /** Android 11 以下不支持无障碍截屏。 */
  UNSUPPORTED,
}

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
  /** 当前微信前台窗口的 Activity 类名：用来判断是否还停在支付流程页，退回聊天页等非支付页后不再截图。 */
  @Volatile
  private var currentWxCls = ""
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

  // ---- 截图串行闸门：自动读屏与手动磁贴共用 ----
  // 系统限速两次 takeScreenshot 间隔须 >333ms，重叠请求会直接失败（见
  // ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT）。自动 tick 撞上就跳过这一轮（下轮 400ms
  // 后重试），手动触发撞上就按 360ms 间隔重试几次。
  @Volatile
  private var shotInFlight = false
  private var lastShotAt = 0L
  /** 手动识屏（通知栏磁贴）正在等结果。 */
  private var manualBusy = false
  private val ocrTick: Runnable = Runnable {
    if (instance !== this || payUiSeenAt == 0L) return@Runnable
    if (SystemClock.elapsedRealtime() - payUiSeenAt > PAY_SCAN_WINDOW_MS) {
      ParseLog.record(
        source = ParseSource.OCR,
        app = "微信",
        title = "盯屏超时",
        result = ParseResult.IGNORED,
        reason = "窗口内未出现支付成功页",
      )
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
    ParseLog.ensureLoaded(applicationContext)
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
      if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && cls.isNotEmpty()) {
        currentWxCls = cls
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
        ParseLog.record(
          source = ParseSource.SCREEN,
          app = "微信",
          title = cls.substringAfterLast('.'),
          result = ParseResult.IGNORED,
          reason = "进入收银台，开始盯屏",
        )
        handler.removeCallbacks(ocrTick)
        handler.postDelayed(ocrTick, OCR_FIRST_DELAY_MS)
      }
    } else if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isUserApp(pkg)) {
      lastOtherPkg = pkg
      // 离开微信去了别的 App：本次支付流程已经结束，停止盯屏（避免在微信里停留很久后再回来）
      if (payUiSeenAt != 0L) stopPayScan()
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
    shotInFlight = false
    manualBusy = false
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

  /** 通知监听已受理同一笔支付（已入账 / 已弹岛 / 已落待确认）：立即停止收银台后的 OCR 盯屏，不再继续截屏。 */
  fun onPaymentHandledByNotification() {
    handler.post {
      if (instance === this && payUiSeenAt != 0L) {
        Log.d(TAG, "stop pay scan: notification path already handled this payment")
        stopPayScan()
      }
    }
  }

  private fun scanWeChatPayScreen() {
    if (instance !== this || payUiSeenAt == 0L) return
    if (isClearlyNonPayWeChatUi(currentWxCls)) return
    if (SystemClock.elapsedRealtime() - payUiSeenAt > PAY_SCAN_WINDOW_MS) {
      ParseLog.record(
        source = ParseSource.SCREEN,
        app = "微信",
        title = "盯屏超时",
        result = ParseResult.IGNORED,
        reason = "读屏窗口内未出现支付成功页",
      )
      stopPayScan()
      return
    }
    val texts = collectWeChatTexts()
    if (texts.isEmpty()) {
      ParseLog.record(
        source = ParseSource.SCREEN,
        app = "微信",
        title = "页面无文字",
        result = ParseResult.IGNORED,
        reason = "无障碍树读不到可读文字",
      )
      return
    }
    // 只在文字变化时打一条调试日志，方便真机付款后核对微信成功页到底显示了什么
    val snapshot = texts.joinToString(" | ").take(300)
    if (snapshot != lastScanText) {
      lastScanText = snapshot
      Log.d(TAG, "payScan: $snapshot")
    }
    val payer = payerLabel(payerPkg)
    // 先按支出成功页解析；不是再按收款成功页解析（收款页在付款流程之后不一定重新 arm 收银台）
    val payHit = WeChatPayScreen.parse(texts, payer)
    val incomeHit = if (payHit == null) WeChatPayScreen.parseIncome(texts) else null
    val hit = payHit ?: incomeHit ?: run {
      ParseLog.record(
        source = ParseSource.SCREEN,
        app = "微信",
        title = texts.firstOrNull().orEmpty(),
        result = ParseResult.IGNORED,
        reason = "未识别到金额或结果页",
      )
      return
    }
    stopPayScan()
    dispatchScreenPay(hit, income = incomeHit != null, source = ParseSource.SCREEN)
  }

  /** 周期性地对微信前台的画面截一张图做本机 OCR（只有收银台后的读屏窗口内才会走到这里）。 */
  private fun tryOcrScreenshot() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    if (ocrBusy || payUiSeenAt == 0L) return
    val now = SystemClock.elapsedRealtime()
    if (now - lastOcrAt < OCR_INTERVAL_MS) return
    // 已退回微信聊天 / 钱包首页等非支付页 → 不截图（只保留支付流程页内短暂的 OCR 窗口）
    if (isClearlyNonPayWeChatUi(currentWxCls)) return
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
      val payHit = WeChatPayScreen.parse(lines, payerLabel(payerPkg))
      val incomeHit = if (payHit == null) WeChatPayScreen.parseIncome(lines) else null
      val hit = payHit ?: incomeHit ?: run {
        ParseLog.record(
          source = ParseSource.OCR,
          app = "微信",
          title = lines.firstOrNull().orEmpty(),
          result = ParseResult.IGNORED,
          reason = "OCR 未识别到金额或结果页",
        )
        return@takeScreenshotSafe
      }
      val isIncome = incomeHit != null
      val session = synchronized(sessionLines) { sessionLines.toList() }
      val sessionPeer = WeChatPayScreen.extractPeer(session)
      val peer = if (isIncome) sessionPeer.ifEmpty { hit.peer } else sessionPeer
      Log.d(TAG, "ocrHit: " + lines.joinToString(" | ").take(200) + " peer=" + peer + " armedBy=" + armedCls)
      dumpOcrSession(peer, lines)
      stopPayScan()
      handler.post { dispatchScreenPay(hit.copy(peer = peer), income = isIncome, source = ParseSource.OCR) }
    }
  }

  /** 截一张当前屏幕并用 ML Kit 中文识别出文字行；失败、限速或正忙时回调空列表。 */
  private fun takeScreenshotSafe(cb: (List<String>) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      cb(emptyList())
      return
    }
    val now = SystemClock.elapsedRealtime()
    if (shotInFlight || now - lastShotAt < SHOT_MIN_GAP_MS) {
      Log.d(TAG, "takeScreenshot skipped busy=$shotInFlight gap=${now - lastShotAt}")
      cb(emptyList())
      return
    }
    shotInFlight = true
    lastShotAt = now
    val started = runCatching {
      takeScreenshot(
        Display.DEFAULT_DISPLAY,
        ocrExecutor,
        object : TakeScreenshotCallback {
          override fun onSuccess(result: ScreenshotResult) {
            shotInFlight = false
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
            shotInFlight = false
            Log.d(TAG, "takeScreenshot failed code=$errorCode")
            cb(emptyList())
          }
        },
      )
    }
    if (started.isFailure) {
      shotInFlight = false
      Log.d(TAG, "takeScreenshot threw: ${started.exceptionOrNull()?.message}")
      cb(emptyList())
    }
  }

  /** 手动识屏用的截屏：撞上自动读屏正在截图就等它完成，隔 360ms 重试，最多 [MANUAL_SHOT_RETRIES] 次。 */
  private fun takeScreenshotManual(attempt: Int, cb: (List<String>) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || instance !== this) {
      cb(emptyList())
      return
    }
    val now = SystemClock.elapsedRealtime()
    if (shotInFlight || now - lastShotAt < SHOT_MIN_GAP_MS) {
      if (attempt < MANUAL_SHOT_RETRIES) {
        handler.postDelayed({ takeScreenshotManual(attempt + 1, cb) }, SHOT_MIN_GAP_MS)
      } else {
        Log.d(TAG, "manual shot gave up: gate busy=${shotInFlight} gap=${now - lastShotAt}")
        cb(emptyList())
      }
      return
    }
    takeScreenshotSafe(cb)
  }

  /** 当前前台窗口是不是微信（收银台 / 支付成功页都算）。 */
  private fun isWeChatForeground(): Boolean {
    val r = runCatching { rootInActiveWindow }.getOrNull() ?: return false
    return r.packageName?.toString() == WECHAT
  }

  /** 读屏/OCR 认到一笔微信付款：去重 → 命中已启用规则静默入账，否则弹灵动岛。 */
  private fun dispatchScreenPay(hit: ScreenPay, income: Boolean = false, source: String = ParseSource.SCREEN) {
    stopPayScan()
    val now = SystemClock.elapsedRealtime()
    val logTitle = hit.peer.ifEmpty { hit.merchant }
    if (hit.amountCents == lastRecordedCents && now - lastRecordedAt < SAME_SUCCESS_PAGE_MS) {
      Log.d(TAG, "screen-pay skipped: same success page already handled cents=${hit.amountCents}")
      ParseLog.record(source, "微信", logTitle, hit.amountCents, "", ParseResult.IGNORED, "同一成功页重复")
      return
    }
    // 手动识屏刚接管了同一金额（可能方向判得不一样）：自动让位，不弹第二张卡/不记第二笔。
    if (RecentPay.manualAlreadyHandled("微信", hit.amountCents)) {
      Log.d(TAG, "screen-pay skipped: manual capture already handles cents=${hit.amountCents}")
      ParseLog.record(source, "微信", logTitle, hit.amountCents, "", ParseResult.IGNORED, "手动识屏已处理同一笔")
      return
    }
    val isTransfer = !income && armedCls.contains("Remittance")
    val direction = when {
      income -> PayDirection.INCOME
      isTransfer -> PayDirection.TRANSFER
      else -> PayDirection.EXPENSE
    }
    if (!PayGate.claim("微信", direction, hit.amountCents)) {
      Log.d(TAG, "screen-pay skipped as duplicate cents=${hit.amountCents}")
      ParseLog.record(source, "微信", logTitle, hit.amountCents, ParseLog.directionLabel(direction), ParseResult.IGNORED, "通知监听已处理同一笔")
      return
    }
    lastRecordedCents = hit.amountCents
    lastRecordedAt = now
    armedCls = ""
    if (income) {
      // 收款成功页：没有常付规则可套，直接弹灵动岛让用户确认分类；弹不出来就落待确认账本兜底
      val ev = PayEvent(
        pkg = WECHAT,
        channel = "微信",
        amountCents = hit.amountCents,
        merchant = hit.peer,
        direction = PayDirection.INCOME,
        title = "微信收款",
        text = "收款成功 ¥" + String.format(Locale.US, "%.2f", hit.amountCents / 100.0),
        timestamp = System.currentTimeMillis(),
        peer = hit.peer,
        incomeType = if (hit.peer.isEmpty()) "经营收款" else "转账收入",
        channelDetail = if (hit.peer.isEmpty()) "扫码收款" else "转账",
      )
      if (Ledger.shouldAutoBookIncome(ev)) {
        val tx = Ledger.autoBookIncome(ev)
        if (tx != null) {
          RecentPay.record("微信", hit.amountCents, direction, RecentPay.Source.AUTO)
          ParseLog.record(source, "微信", ev.peer.ifEmpty { "微信收款" }, hit.amountCents, ParseLog.directionLabel(direction), ParseResult.SILENT_INCOME, "收入规则自动入账")
          Log.d(TAG, "screen-pay income auto-recorded cents=${hit.amountCents} category=${tx.category}")
          return
        }
      }
      val shown = IslandController.show(this, ev)
      if (!shown) Ledger.addPendingFromEvent(ev)
      RecentPay.record("微信", hit.amountCents, direction, RecentPay.Source.AUTO)
      ParseLog.record(
        source, "微信", ev.peer.ifEmpty { "微信收款" }, hit.amountCents,
        ParseLog.directionLabel(direction), ParseResult.PENDING,
        if (shown) "已弹岛等待确认" else "悬浮窗不可用，已存待确认",
      )
      Log.d(TAG, "screen-pay income cents=${hit.amountCents} peer=${hit.peer} shown=$shown")
      return
    }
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
      if (shown) RecentPay.record("微信", hit.amountCents, direction, RecentPay.Source.AUTO)
      ParseLog.record(
        source, "微信", hit.peer.ifEmpty { "微信转账" }, hit.amountCents,
        ParseLog.directionLabel(direction), ParseResult.PENDING,
        if (shown) "已弹岛等待确认" else "悬浮窗未弹出",
      )
      Log.d(TAG, "screen-pay transfer cents=${hit.amountCents} peer=${hit.peer} shown=$shown")
      return
    }
    val rule = hit.merchant.takeIf { it.isNotEmpty() }?.let { Ledger.findRule(it) }?.takeIf { it.enabled }
    if (rule != null) {
      Ledger.addFromIsland(ev, rule.category, saveRule = true)
      RecentPay.record("微信", hit.amountCents, direction, RecentPay.Source.AUTO)
      ParseLog.record(source, "微信", hit.merchant, hit.amountCents, ParseLog.directionLabel(direction), ParseResult.BOOKED, "规则自动入账")
      Log.d(TAG, "screen-pay auto-recorded merchant=${hit.merchant} cents=${hit.amountCents} category=${rule.category}")
      return
    }
    val shown = IslandController.show(this, ev)
    if (shown) RecentPay.record("微信", hit.amountCents, direction, RecentPay.Source.AUTO)
    ParseLog.record(
      source, "微信", hit.merchant.ifEmpty { "微信支付" }, hit.amountCents,
      ParseLog.directionLabel(direction), ParseResult.PENDING,
      if (shown) "已弹岛等待确认" else "悬浮窗未弹出",
    )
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

  // ---- 手动识屏：通知栏磁贴「记一笔·识屏」 ----

  /**
   * 手动截屏并识别当前页：只补微信内好友转账 / 收款（自动监听覆盖不到的页面，交给
   * [ManualPayScreen] 判定；普通支付成功页不接手）。只读自动路径的登记（[RecentPay]、
   * 灵动岛上待确认的卡），**不碰**自动状态机（payUiSeenAt / armedCls / sessionLines / payScan）。
   * 回调在主线程；结果见 [ManualCaptureResult]。
   */
  fun captureManual(onResult: (ManualCaptureResult) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      ParseLog.record(ParseSource.MANUAL, "微信", "手动识屏", result = ParseResult.IGNORED, reason = "系统版本不支持截屏")
      onResult(ManualCaptureResult.UNSUPPORTED)
      return
    }
    handler.post {
      if (instance !== this) {
        ParseLog.record(ParseSource.MANUAL, "微信", "手动识屏", result = ParseResult.IGNORED, reason = "服务未就绪")
        onResult(ManualCaptureResult.NONE)
        return@post
      }
      if (manualBusy) {
        ParseLog.record(ParseSource.MANUAL, "微信", "手动识屏", result = ParseResult.IGNORED, reason = "上一次识屏未结束")
        onResult(ManualCaptureResult.BUSY)
        return@post
      }
      manualBusy = true
      takeScreenshotManual(0) { lines ->
        handler.post {
          manualBusy = false
          if (instance !== this) {
            onResult(ManualCaptureResult.NONE)
            return@post
          }
          onResult(handleManualCapture(lines))
        }
      }
    }
  }

  private fun handleManualCapture(lines: List<String>): ManualCaptureResult {
    if (lines.isEmpty()) {
      Log.d(TAG, "manual-nothing: screenshot/ocr returned nothing")
      ParseLog.record(ParseSource.MANUAL, "微信", "手动识屏", result = ParseResult.IGNORED, reason = "截图/识别为空")
      return ManualCaptureResult.NONE
    }
    Log.d(TAG, "manual-ocr: " + lines.joinToString(" | ").take(300))
    val hit = ManualPayScreen.parse(lines) ?: run {
      ParseLog.record(ParseSource.MANUAL, "微信", lines.firstOrNull().orEmpty(), result = ParseResult.IGNORED, reason = "未识别到转账/收款页")
      return ManualCaptureResult.NONE
    }
    val nowMs = System.currentTimeMillis()

    // 同一笔刚被自动路径处理过 → 手动让位（不区分方向，避免自动判支出、手动判转账时重复）
    if (RecentPay.autoAlreadyHandled("微信", hit.amountCents, nowMs)) {
      Log.d(TAG, "manual-skip: auto already handled cents=${hit.amountCents}")
      ParseLog.record(ParseSource.MANUAL, "微信", hit.peer, hit.amountCents, ParseLog.directionLabel(hit.direction), ParseResult.IGNORED, "自动路径已处理同一笔")
      return ManualCaptureResult.ALREADY_AUTO
    }
    val recent = RecentPay.recent("微信", hit.amountCents, nowMs)
    if (recent?.source == RecentPay.Source.MANUAL && nowMs - recent.at < MANUAL_TAP_DEBOUNCE_MS) {
      Log.d(TAG, "manual-skip: duplicate tap cents=${hit.amountCents}")
      ParseLog.record(ParseSource.MANUAL, "微信", hit.peer, hit.amountCents, ParseLog.directionLabel(hit.direction), ParseResult.IGNORED, "重复点击识屏")
      return ManualCaptureResult.ALREADY_SHOWN
    }

    // 灵动岛上还有没处理的卡：同一笔不重复弹，另一笔先让用户处理顶部的
    val pending = IslandController.pendingEvent()
    if (pending != null) {
      val same = pending.pkg == WECHAT && pending.amountCents == hit.amountCents
      Log.d(TAG, "manual-skip: island pending cents=${pending.amountCents} same=$same")
      ParseLog.record(
        ParseSource.MANUAL, "微信", hit.peer, hit.amountCents, ParseLog.directionLabel(hit.direction),
        ParseResult.IGNORED, if (same) "已在待确认列表" else "另有一笔待确认",
      )
      return if (same) ManualCaptureResult.ALREADY_SHOWN else ManualCaptureResult.OTHER_PENDING
    }

    val ev = buildManualEvent(hit, nowMs)
    val shown = IslandController.show(this, ev)
    if (!shown) {
      // 悬浮窗弹不出来也不能把这笔丢掉：落待确认账本兜底
      Ledger.addPendingFromEvent(ev)
      ParseLog.record(ParseSource.MANUAL, "微信", hit.peer, hit.amountCents, ParseLog.directionLabel(hit.direction), ParseResult.PENDING, "悬浮窗不可用，已存待确认")
      Log.d(TAG, "manual-pay not shown (overlay permission missing?), saved as pending cents=${hit.amountCents}")
      return ManualCaptureResult.NOT_SHOWN
    }
    RecentPay.record("微信", hit.amountCents, hit.direction, RecentPay.Source.MANUAL, nowMs)
    // 同步自动同页去重：自动路径再看到这张页也不会重复弹卡
    lastRecordedCents = hit.amountCents
    lastRecordedAt = SystemClock.elapsedRealtime()
    ParseLog.record(ParseSource.MANUAL, "微信", hit.peer, hit.amountCents, ParseLog.directionLabel(hit.direction), ParseResult.PENDING, "手动识屏待确认")
    Log.d(TAG, "manual-pay direction=${hit.direction} cents=${hit.amountCents} peer=${hit.peer}")
    return ManualCaptureResult.SHOWN
  }

  private fun buildManualEvent(hit: ManualPay, nowMs: Long): PayEvent {
    val amount = String.format(Locale.US, "%.2f", hit.amountCents / 100.0)
    return when (hit.direction) {
      PayDirection.TRANSFER -> PayEvent(
        pkg = WECHAT,
        channel = "微信",
        amountCents = hit.amountCents,
        merchant = "",
        direction = PayDirection.TRANSFER,
        title = "微信转账",
        text = "转账成功 ¥$amount",
        timestamp = nowMs,
        peer = hit.peer,
        sourceTag = MANUAL_SOURCE,
      )
      PayDirection.INCOME -> PayEvent(
        pkg = WECHAT,
        channel = "微信",
        amountCents = hit.amountCents,
        merchant = hit.peer,
        direction = PayDirection.INCOME,
        title = "微信收款",
        text = "已收款 ¥$amount",
        timestamp = nowMs,
        peer = hit.peer,
        incomeType = if (hit.peer.isNotEmpty()) "转账收入" else "经营收款",
        channelDetail = if (hit.peer.isNotEmpty()) "转账" else "扫码收款",
        sourceTag = MANUAL_SOURCE,
      )
      else -> PayEvent(
        pkg = WECHAT,
        channel = "微信",
        amountCents = hit.amountCents,
        merchant = "",
        direction = PayDirection.EXPENSE,
        title = "微信支付",
        text = "支付成功 ¥$amount",
        timestamp = nowMs,
        sourceTag = MANUAL_SOURCE,
      )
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

  /** 明确不属于支付流程的微信页面（聊天列表 / 会话 / 通讯录 / 钱包首页 / 朋友圈等）：命中后不读屏、不截图。 */
  private fun isClearlyNonPayWeChatUi(cls: String): Boolean = cls.isNotEmpty() && NON_PAY_WECHAT_CLASSES.any { cls.contains(it) }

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
    private const val PAY_SCAN_WINDOW_MS = 60_000L
    private const val PAY_SCAN_DEBOUNCE_MS = 120L
    /** 首张截图的延迟（等成功页画出来）与之后的 OCR 间隔（系统限速：两次截图请求间隔须 >333ms）。 */
    private const val OCR_FIRST_DELAY_MS = 200L
    private const val OCR_INTERVAL_MS = 600L
    /** 两次 takeScreenshot 请求的最小间隔（系统限速 333ms，留点余量）。 */
    private const val SHOT_MIN_GAP_MS = 360L
    /** 手动磁贴撞上自动截屏时的重试次数。 */
    private const val MANUAL_SHOT_RETRIES = 4
    /** 连续点磁贴的防抖窗口（同一笔在这段时间内只弹一次）。 */
    private const val MANUAL_TAP_DEBOUNCE_MS = 2_000L
    /** 手动识屏记到账本里的来源标注。 */
    private const val MANUAL_SOURCE = "识屏 · 灵动岛"

    /** 同一个成功页（同金额）在这段时间内反复被看到，只记一次。 */
    private const val SAME_SUCCESS_PAGE_MS = 300_000L

    /**
     * 微信支付/转账相关的 Activity 类名——只保留真机确认过的「支付流程页」，不再用宽泛的
     * `WxaLiteApp` / `WalletIndexUI` / `WalletPay` / `PayResult` 做包含匹配：否则只是打开
     * 微信钱包首页或任意轻应用/小程序页也会被当成收银台进入盯屏，导致在非支付页持续截图。
     *  · 拼多多内微信支付（真机）：WXPayEntryActivity → OrderHandlerUI →
     *    `com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI`（轻应用/Flutter 成功页），
     *    200ms 内连续切换、系统合并事件后最后送到的是 WxaLiteAppTransparentLiteUI；
     *  · 微信「给好友转账」（真机）：RemittanceAdapterUI / RemittanceBusiUI 金额输入/确认页。
     * 如后续真机采样发现收款成功页等其他类名，再按 docs/真机采样指南.md 确认后加入。
     */
    private val PAY_UI_CLASSES = listOf(
      "WXPayEntryActivity", "OrderHandlerUI", "WxaLiteAppTransparentLiteUI",
      "RemittanceBusiUI", "RemittanceAdapterUI",
    )

    /** 微信里明确不是支付流程的页面：盯屏窗口内退到这些页面就不再截图/读屏。 */
    private val NON_PAY_WECHAT_CLASSES = listOf(
      "LauncherUI", "ChattingUI", "AddressUI", "ContactsUI", "WalletIndexUI", "WalletOffline",
      "SnsTimeLineUI", "SnsCommentDetailUI", "SnsUploadUI", "SelectContactUI", "WxaLiteAppUI",
    )

    @Volatile
    var instance: IslandAccessibilityService? = null
      private set
  }
}
