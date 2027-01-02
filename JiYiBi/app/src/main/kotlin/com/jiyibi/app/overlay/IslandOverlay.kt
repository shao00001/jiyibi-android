package com.jiyibi.app.overlay

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jiyibi.app.MainActivity
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayEvent
import com.jiyibi.app.service.IslandAccessibilityService
import com.jiyibi.app.ui.Categories
import com.jiyibi.app.ui.Ledger
import com.jiyibi.app.ui.theme.Ds
import com.jiyibi.app.ui.theme.JiYiBiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

enum class IslandLook(val key: String, val label: String) {
  GLASS("glass", "浅色玻璃"),
  DARK("dark", "黑色灵动岛");

  companion object {
    fun from(key: String?) = entries.firstOrNull { it.key == key } ?: GLASS
  }
}

object IslandPrefs {
  private const val FILE = "jiyibi_island"
  private const val KEY_LOOK = "look"
  private val app by lazy { appContext!! }

  private var appContext: Context? = null

  val look = mutableStateOf(IslandLook.GLASS)

  fun init(context: Context) {
    appContext = context.applicationContext
    look.value = IslandLook.from(app.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_LOOK, null))
  }

  fun setLook(value: IslandLook) {
    look.value = value
    appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE)?.edit()?.putString(KEY_LOOK, value.key)?.apply()
  }
}

/** Entry points for the listener service, the debug receiver and the in-app preview button. */
object IslandController {
  private val main = Handler(Looper.getMainLooper())
  private var overlay: IslandOverlay? = null

  // System context shared by the island:
  //  - shadeOpen: notification shade / control center is pulled down (HyperOS temp-hides
  //    the island while the shade is open and restores it afterwards);
  //  - otherIsland: another app's super island / focus notification is on screen.
  //    We prefer SystemUI's own island window (exact, reflects what is on screen) when the
  //    accessibility service can see it, and fall back to focus-notification tracking
  //    otherwise. Yielding temp-hides our island in place; its position is never moved.
  private var shadeOpen = false
  private var focusNotificationActive = false
  private var systemIslandActive: Boolean? = null
  private var systemIslandExpanded = false
  private var otherIsland = false

  fun show(context: Context, event: PayEvent): Boolean {
    val app = context.applicationContext
    if (Looper.myLooper() != Looper.getMainLooper()) {
      // 后台线程只能异步投递；投递后如果仍然弹不出来（没有悬浮窗 / 无障碍），要落待确认兜底。
      main.post {
        if (!show(app, event)) Ledger.addPendingFromEvent(event)
      }
      return true
    }
    val acc = IslandAccessibilityService.instance
    if (acc == null && !android.provider.Settings.canDrawOverlays(app)) return false
    // The window type depends on who hosts it (accessibility = above the status bar,
    // plain overlay = below it); rebuild the window when the host changes.
    val cur = overlay
    if (cur != null && cur.usesAccessibility != (acc != null)) {
      cur.detachNow()
      overlay = null
    }
    val o = overlay ?: IslandOverlay(app).also { overlay = it }
    o.setShadeOpen(shadeOpen)
    o.setOtherIsland(otherIsland)
    o.setSystemIslandExpanded(systemIslandExpanded)
    o.show(event)
    return true
  }

  /** 灵动岛上正在等待用户确认/否决的事件；没有卡片在显示时返回 null。 */
  fun pendingEvent(): PayEvent? = overlay?.pendingEvent()

  fun onAccessibilityChanged(connected: Boolean) {
    runOnMain {
      val o = overlay ?: return@runOnMain
      if (o.usesAccessibility != connected) o.detachNow()
    }
  }

  /** Notification shade expanded / collapsed (reported by the accessibility service). */
  fun onShadeChanged(open: Boolean) {
    runOnMain {
      if (shadeOpen == open) return@runOnMain
      shadeOpen = open
      overlay?.setShadeOpen(open)
    }
  }

  /**
   * Whether SystemUI's own DynamicIslandWindow is currently showing another app's super
   * island. `null` means "unknown" (accessibility service unavailable), in which case the
   * focus-notification fallback decides.
   */
  fun onSystemIslandChanged(visible: Boolean?) {
    runOnMain {
      if (systemIslandActive == visible) return@runOnMain
      systemIslandActive = visible
      recomputeOtherIsland()
    }
  }

  /** Fallback signal: any other app currently has a `miui.focus*` notification posted. */
  fun onFocusNotificationsChanged(active: Boolean) {
    runOnMain {
      if (focusNotificationActive == active) return@runOnMain
      focusNotificationActive = active
      recomputeOtherIsland()
    }
  }

  /**
   * SystemUI's super island is expanded (user is interacting with another app's island
   * card). HyperOS only ever shows one expanded island, so we temp-hide until it folds.
   */
  fun onSystemIslandExpanded(expanded: Boolean) {
    runOnMain {
      if (systemIslandExpanded == expanded) return@runOnMain
      systemIslandExpanded = expanded
      overlay?.setSystemIslandExpanded(expanded)
    }
  }

  private fun recomputeOtherIsland() {
    // Either signal is enough to yield: SystemUI's DynamicIslandWindow tells exactly what
    // is on screen, focus notifications are the fallback when the window isn't visible to
    // accessibility and also catch transient islands.
    val active = focusNotificationActive || systemIslandActive == true
    if (active == otherIsland) return
    otherIsland = active
    overlay?.setOtherIsland(active)
  }

  /** Debug hook for adb tests: force the "another super island is showing" state. */
  fun debugOtherIsland(active: Boolean) {
    runOnMain {
      focusNotificationActive = active
      recomputeOtherIsland()
    }
  }

  private fun runOnMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
  }

  fun preview(
    context: Context,
    look: IslandLook? = null,
    direction: PayDirection = PayDirection.EXPENSE,
    channel: String = "微信",
  ): Boolean {
    val alipay = channel.contains("支付宝") || channel.equals("alipay", ignoreCase = true)
    val pkg = if (alipay) "com.eg.android.AlipayGphone" else "com.tencent.mm"
    val ch = if (alipay) "支付宝" else "微信"
    val title = if (alipay) "交易提醒" else "微信支付"
    val demo = when (direction) {
      PayDirection.INCOME -> PayEvent(
        pkg = pkg,
        channel = ch,
        amountCents = 20000,
        merchant = "张三",
        direction = PayDirection.INCOME,
        title = title,
        text = "张三向你转账 ¥200.00",
        timestamp = System.currentTimeMillis(),
        peer = "张三",
      )
      PayDirection.TRANSFER -> PayEvent(
        pkg = pkg,
        channel = ch,
        amountCents = 5000,
        merchant = "李雷",
        direction = PayDirection.TRANSFER,
        title = title,
        text = "你已成功向李雷转账 ¥50.00",
        timestamp = System.currentTimeMillis(),
        peer = "李雷",
      )
      else -> if (alipay) PayEvent(
        pkg = pkg,
        channel = ch,
        amountCents = 3200,
        merchant = "牛肉面馆",
        direction = PayDirection.EXPENSE,
        title = title,
        text = "你有一笔 32.00 元的支出，牛肉面馆",
        timestamp = System.currentTimeMillis(),
      ) else PayEvent(
        pkg = pkg,
        channel = ch,
        amountCents = 1850,
        merchant = "",
        direction = PayDirection.EXPENSE,
        title = title,
        text = "已支付 ¥18.50",
        timestamp = System.currentTimeMillis(),
      )
    }
    // 只有调用方明确指定样式时才写入偏好；不传就沿用当前已保存的样式，不会被重置成 GLASS。
    if (look != null) IslandPrefs.setLook(look)
    return show(context, demo)
  }

  fun toast(context: Context, msg: String) = Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
}

private class OverlayOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
  private val registry = LifecycleRegistry(this)
  override val lifecycle: Lifecycle get() = registry
  private val store = ViewModelStore()
  override val viewModelStore: ViewModelStore get() = store
  private val savedController = SavedStateRegistryController.create(this)
  override val savedStateRegistry: SavedStateRegistry get() = savedController.savedStateRegistry

  fun create() {
    savedController.performRestore(null)
    registry.currentState = Lifecycle.State.CREATED
  }

  fun start() {
    registry.currentState = Lifecycle.State.RESUMED
  }

  fun destroy() {
    registry.currentState = Lifecycle.State.DESTROYED
    store.clear()
  }
}

private class IslandOverlay(private val app: Context) {
  private var wm: WindowManager? = null
  private val main = Handler(Looper.getMainLooper())
  private var owner: OverlayOwner? = null
  var usesAccessibility: Boolean = false
    private set
  private var pillTopDp: Float = 0f
  private var pillWidthDp: Float = PILL_WIDTH_DP
  private var pillHeightDp: Float = PILL_HEIGHT_DP
  private var pillOffsetXDp: Float = 0f
  private var cardTopDp: Float = 0f
  private var cameraGapDp: Float = 30f
  private var hostContext: Context? = null
  private var windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

  private val event = mutableStateOf<PayEvent?>(null)
  private val visible = mutableStateOf(false)
  private val expanded = mutableStateOf(false)
  /**
   * 等待展示的事件队列。灵动岛同一时刻只展示一笔：当前这笔还没被用户确认/否决时，
   * 后来的事件排队而不是覆盖 [event]（覆盖会让前一笔静默丢失，既没入账也没进待确认）。
   * 只在主线程读写。
   */
  private val queue = ArrayDeque<PayEvent>()
  /** Bumped on every open; the card uses it to reset its drag offset from a previous fold. */
  private val expandTick = mutableIntStateOf(0)
  private var selectedCategory = mutableStateOf("餐饮 · 食堂")
  private var selectedWalletId = mutableStateOf("")
  private var saveRule = mutableStateOf(true)

  /**
   * Shared 0..1 morph driver. The capsule and the expanded card live in *separate*
   * windows: the capsule window is wrap-content and keeps its exact bounds for its whole
   * lifetime, so folding the card back never resizes the window the capsule is drawn in
   * (resizing a window mid-animation is what made collapsing jitter). Both windows read
   * this value on the render thread.
   */
  private val morph = Animatable(0f)
  // AndroidUiDispatcher.Main supplies the MonotonicFrameClock the spring animation needs.
  private val scope = CoroutineScope(SupervisorJob() + androidx.compose.ui.platform.AndroidUiDispatcher.Main)
  private var pillView: ComposeView? = null
  private var cardView: ComposeView? = null

  /**
   * Full-screen transparent window that exists only in input terms: it sits below the
   * island windows and is FLAG_NOT_TOUCHABLE while collapsed. When the card opens it
   * becomes touchable so a tap anywhere outside the card folds it back (tap outside to
   * collapse).
   */
  private var catcher: View? = null

  // ---- Environment state: shade / screen-off / keyguard / other super island ----
  /**
   * True while the system is showing something our island must get out of the way for:
   * the notification shade / control center is open, the screen is off, or the device is
   * locked. HyperOS' own DynamicIsland does a window-level temp hide (shrink towards the
   * camera + fade) on shade expand and restores it when the shade closes; the timer is
   * paused while hidden so an island that was covered never silently times out.
   */
  private val tempHidden = mutableStateOf(false)
  private val screenHidden = mutableStateOf(false)
  private val shadeOpen = mutableStateOf(false)
  private val systemIslandExpanded = mutableStateOf(false)
  private var envRegistered = false
  private val envRecheck = Runnable { refreshEnvironment() }
  private val envReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      refreshEnvironment()
      // Keyguard state can settle a moment after the screen-on broadcast.
      main.removeCallbacks(envRecheck)
      main.postDelayed(envRecheck, 400L)
    }
  }

  // ---- Pausable auto-hide timer ----
  private var hideAction: (() -> Unit)? = null
  private var hideRemainingMs = 0L
  private var hideStartedAt = 0L
  private var hideRunning = false
  private val hideTick = Runnable {
    hideRunning = false
    hideRemainingMs = 0L
    val action = hideAction
    hideAction = null
    action?.invoke()
  }

  // ---- Yield to another app's super island ----
  // Unlike before, yielding never moves the capsule: the island stays anchored on the
  // front camera and temp-hides (shrinks/fades) while another island is on screen,
  // coming back ~500ms after the other one disappears.
  private var otherIslandActive = false
  private val restorePosTask = Runnable { updateTempHidden() }

  /**
   * 入口：展示一笔新事件。已有胶囊/卡片在等用户处理时只入队，绝不覆盖当前事件；
   * 队列过长（极端刷屏）时直接把这条放进「待确认」兜底，保证不丢单。
   */
  fun show(ev: PayEvent) {
    // event 非空但 visible 还是 false 是 present() 里 morph.snapTo 的极短过渡态，同样算「有当前事件」。
    if (visible.value || event.value != null) {
      if (queue.size >= MAX_QUEUE) {
        Ledger.addPendingFromEvent(ev)
      } else {
        queue.addLast(ev)
      }
      return
    }
    present(ev)
  }

  /** 真正把一笔事件摆到胶囊/卡片上；交互收尾后队列里的下一条也走这里。 */
  private fun present(ev: PayEvent) {
    cancelHide()
    selectedCategory.value = when (ev.direction) {
      // 收入：优先用解析出来的收入类型（经营收款 / 红包 / AA 代收 / 报销 / 工资 …）；没有就按有没有对方名字猜。
      PayDirection.INCOME -> ev.incomeType.ifBlank {
        if (ev.peer.isNotEmpty()) "转账收入" else "经营收款"
      }
      PayDirection.TRANSFER -> Categories.TRANSFER
      else -> guessCategory(ev)
    }
    saveRule.value = ev.direction == PayDirection.EXPENSE &&
      ev.merchant.isNotEmpty() && Ledger.findRule(ev.merchant) == null
    // 微信支付只默认选微信类钱包，支付宝只默认选支付宝类钱包（经营码收款则优先对公/经营钱包），
    // 列表同样按渠道 + 渠道明细过滤。
    selectedWalletId.value = Ledger.walletsForChannel(ev.channel, ev.channelDetail).firstOrNull()?.id
      ?: Ledger.defaultWalletId(ev.channel, ev.channelDetail)
    if (pillView == null) attach()
    event.value = ev
    expanded.value = false
    removeCardWindow()
    applyCatcherState()
    // Snap the morph back to the collapsed state before the capsule becomes visible, so
    // it never shows a leftover fade/scale from an earlier card.
    scope.launch {
      morph.snapTo(0f)
      visible.value = true
      // Capsule first: stays visible long enough to be noticed, then folds away by itself.
      scheduleAutoHide(PILL_LIFETIME_MS)
    }
  }

  /** 胶囊或卡片还在屏幕上、用户尚未确认/否决的事件；没有则返回 null。 */
  fun pendingEvent(): PayEvent? = if (visible.value) event.value else null

  /**
   * 统一收尾：当前事件结束，清理界面状态，然后接着展示队列里的下一条（没有就延时卸载窗口）。
   *
   * @param recordPending true = 这笔还没被用户处理就消失了（胶囊超时、下拉打开 App、宿主失效），
   *   必须先写进「待确认」兜底，绝不让它静默丢单；false = 用户已经明确确认或否决。
   */
  private fun finishCurrent(recordPending: Boolean) {
    val ev = event.value
    cancelHide()
    expanded.value = false
    applyCatcherState()
    visible.value = false
    // 先清空当前事件，避免 pendingEvent() 在切到下一笔之前还把旧事件当成「正在等确认」。
    event.value = null
    if (recordPending && ev != null) {
      // 返回 null 表示这笔本来就不该记（金额非法 / 忽略方向），此时不提示，避免误导「已放入待确认」。
      val added = Ledger.addPendingFromEvent(ev)
      if (added != null) {
        runCatching { Toast.makeText(app, "未确认，已放入待确认", Toast.LENGTH_SHORT).show() }
      }
    }
    val next = queue.removeFirstOrNull()
    if (next != null) {
      // 队列里还有用户没看到的事件：马上接着展示，不用等胶囊卸载。
      present(next)
    } else {
      main.postDelayed({
        if (!visible.value && event.value == null) detach()
      }, 260)
    }
  }

  /** 显式丢弃当前事件（不记入待确认），队列继续展示下一条。 */
  fun dismiss() {
    if (!visible.value || event.value == null) return
    finishCurrent(false)
  }

  fun detach() {
    cancelHide()
    unregisterEnv()
    removeCardWindow()
    pillView?.let { v -> runCatching { wm?.removeView(v) } }
    pillView = null
    catcher?.let { c -> runCatching { wm?.removeView(c) } }
    catcher = null
    wm = null
    hostContext = null
    runCatching { owner?.destroy() }
    owner = null
  }

  /**
   * Immediate removal, used when the hosting window context is about to disappear.
   * 宿主窗口失效（无障碍服务解绑、overlay 重建）时，当前事件和队列里的事件都不能静默丢：
   * 全部放进「待确认」兜底，再清理状态并卸载窗口。
   */
  fun detachNow() {
    cancelHide()
    event.value?.let { ev ->
      event.value = null
      Ledger.addPendingFromEvent(ev)
    }
    while (queue.isNotEmpty()) {
      Ledger.addPendingFromEvent(queue.removeFirst())
    }
    visible.value = false
    expanded.value = false
    detach()
  }

  private fun attach() {
    // fresh owner per attach so a destroyed one is never reused
    val o = OverlayOwner()
    owner = o
    o.create()

    // Above the status bar (wraps the camera, hides the icons it covers) only an
    // accessibility overlay can do it; without the service we fall back to a plain
    // overlay anchored right below the status bar, since the status bar is always
    // layered above TYPE_APPLICATION_OVERLAY and would draw its icons over the pill.
    val acc = IslandAccessibilityService.instance
    val host: Context = acc ?: app
    usesAccessibility = acc != null
    val windowType = if (usesAccessibility) {
      WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    } else {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    }
    val screen = realScreenMetrics(host, app)
    val density = screen.density
    val belowStatusBarDp = statusBarHeight(app) / density + 4f
    // Front camera: detect the real punch-hole (display cutout) and derive every bit of
    // the capsule geometry from it — centre, height (tall enough to fully wrap the
    // camera), dead zone between the two halves, and the expanded card's top edge
    // (starts below the hole so it never covers the camera). No fixed position offsets:
    // on another device with a different hole, the island follows it automatically.
    val hole = detectCameraHole(host, app, screen)
    val statusBarPx = statusBarHeight(app).toFloat()
    val holeCenterX = hole?.exactCenterX() ?: (screen.width / 2f)
    val holeCenterY = hole?.exactCenterY() ?: (statusBarPx / 2f)
    val holeBottomPx = hole?.bottom?.takeIf { it > 0 }?.toFloat() ?: (holeCenterY * 2f)
    val holeWidthDp = (hole?.width() ?: 0) / density
    cameraGapDp = maxOf(PILL_MIN_GAP_DP, holeWidthDp + PILL_GAP_PAD_DP)
    // Width follows the cutout: a wider hole (e.g. a notch or a large punch-hole) needs a
    // wider capsule so the amount is never squeezed next to the camera gap.
    pillWidthDp = maxOf(PILL_WIDTH_DP, cameraGapDp + PILL_SIDE_CONTENT_DP)
    // Height stays slim like HyperOS' own capsule. Do NOT size it from the cutout's
    // bounding box: Xiaomi reports a cutout rect from the top edge to the status-bar
    // bottom (140px / 43dp) even though the physical hole is a ~21dp circle, so wrapping
    // that rect made the capsule tall and chubby. Centring the slim capsule on the hole
    // still covers the real camera while keeping the ratio slim.
    // Window is centred on the screen by gravity; shift the capsule content by the
    // difference between the hole centre and the screen centre (0 on centred cameras,
    // non-zero on off-centre cutouts).
    pillOffsetXDp = (holeCenterX - screen.width / 2f) / density
    val holeCenterDp = holeCenterY / density
    pillTopDp = if (usesAccessibility) {
      (holeCenterDp - pillHeightDp / 2f).coerceAtLeast(0f)
    } else {
      belowStatusBarDp
    }
    cardTopDp = if (usesAccessibility) {
      maxOf(holeBottomPx / density + CARD_TOP_GAP_DP, belowStatusBarDp)
    } else {
      belowStatusBarDp
    }
    val windowManager = host.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    hostContext = host
    this.windowType = windowType

    // Capsule window. Created once and never resized: its bounds stay identical from the
    // first frame to the last, so collapsing the card cannot make the capsule jump.
    val pill = ComposeView(host).apply {
      setViewTreeLifecycleOwner(o)
      setViewTreeViewModelStoreOwner(o)
      setViewTreeSavedStateRegistryOwner(o)
      setContent {
        JiYiBiTheme {
          IslandPillHost(
            event = event.value,
            visible = visible.value,
            look = IslandPrefs.look.value,
            pillTopDp = pillTopDp,
            pillWidthDp = pillWidthDp,
            pillHeightDp = pillHeightDp,
            pillOffsetXDp = pillOffsetXDp,
            cameraGapDp = cameraGapDp,
            tempHidden = tempHidden.value,
            morph = { morph.value },
            onExpand = { expandIsland() },
            // 胶囊上轻扫隐藏是用户主动丢弃这一笔（不记入待确认），队列继续展示下一条。
            onDismiss = { finishCurrent(false) },
          )
        }
      }
    }
    val lp = topWindowParams(
      WindowManager.LayoutParams.WRAP_CONTENT,
      WindowManager.LayoutParams.WRAP_CONTENT,
      windowType,
    )
    val catcherView = View(host).apply { setOnClickListener { collapseToPill() } }
    val catcherLp = topWindowParams(
      WindowManager.LayoutParams.MATCH_PARENT,
      WindowManager.LayoutParams.MATCH_PARENT,
      windowType,
      extraFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
    ).apply { gravity = Gravity.TOP or Gravity.START }
    // Added *before* the island windows so the island stays on top of it (later window =
    // higher z). Collapsed: not touchable, the app underneath gets every touch.
    runCatching { windowManager.addView(catcherView, catcherLp) }
    runCatching { windowManager.addView(pill as View, lp as android.view.ViewGroup.LayoutParams) }
      .onSuccess {
        o.start()
        pillView = pill
        catcher = catcherView
        wm = windowManager
        applyIslandTouchable(!tempHidden.value)
        registerEnv()
      }
      .onFailure { runCatching { windowManager.removeView(catcherView) } }
  }

  /** Layout params shared by the island's own windows (top-anchored overlay, no insets). */
  private fun topWindowParams(
    width: Int,
    height: Int,
    type: Int,
    extraFlags: Int = 0,
  ) = WindowManager.LayoutParams(
    width,
    height,
    type,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
      WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
      WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
      extraFlags,
    PixelFormat.TRANSLUCENT,
  ).apply {
    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    // Top padding of the Compose content decides where the capsule sits; the window
    // itself starts at the real top-left of the display (FLAG_LAYOUT_IN_SCREEN plus
    // fitInsetsTypes = 0 on Android 11+, otherwise the system bars offset it).
    y = 0
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      fitInsetsTypes = 0
      layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    windowAnimations = 0
  }

  /**
   * Expanded card lives in its own dedicated window, created on demand and removed only
   * after the fold animation has completely settled (when it is fully transparent). That
   * keeps the capsule window untouched, so folding back never re-lays out or resizes the
   * surface the capsule is drawn on — the source of the earlier collapse jitter.
   */
  private fun addCardWindow() {
    if (cardView != null) return
    val host = hostContext ?: return
    val w = wm ?: return
    val o = owner ?: return
    val card = ComposeView(host).apply {
      setViewTreeLifecycleOwner(o)
      setViewTreeViewModelStoreOwner(o)
      setViewTreeSavedStateRegistryOwner(o)
      setContent {
        JiYiBiTheme {
          IslandCardHost(
            event = event.value,
            visible = visible.value,
            look = IslandPrefs.look.value,
            cardTopDp = cardTopDp,
            category = selectedCategory.value,
            walletId = selectedWalletId.value,
            walletOptions = event.value?.let { Ledger.walletsForChannel(it.channel, it.channelDetail) }.orEmpty(),
            saveRule = saveRule.value,
            expandTick = expandTick.intValue,
            tempHidden = tempHidden.value,
            morph = { morph.value },
            onCategory = {
              selectedCategory.value = it
              // Touching the form keeps the card open; only true idle time folds it.
              if (expanded.value) scheduleAutoHide(EXPANDED_IDLE_MS)
            },
            onWallet = {
              selectedWalletId.value = it
              if (expanded.value) scheduleAutoHide(EXPANDED_IDLE_MS)
            },
            onSaveRule = {
              saveRule.value = it
              if (expanded.value) scheduleAutoHide(EXPANDED_IDLE_MS)
            },
            onConfirm = {
              event.value?.let { e ->
                Ledger.addFromIsland(e, selectedCategory.value, saveRule.value, selectedWalletId.value)
              }
              // 用户已确认入账：收尾并继续展示队列里的下一条。
              finishCurrent(false)
            },
            onCollapse = { collapseToPill() },
            onOpenApp = { openApp() },
            // 「不是这笔」= 用户明确否决，直接丢弃；队列继续。
            onDismiss = { finishCurrent(false) },
          )
        }
      }
    }
    val lp = topWindowParams(
      WindowManager.LayoutParams.MATCH_PARENT,
      WindowManager.LayoutParams.WRAP_CONTENT,
      windowType,
    )
    runCatching { w.addView(card as View, lp) }.onSuccess {
      cardView = card
      applyTouchable(card, !tempHidden.value)
    }
  }

  private fun removeCardWindow() {
    cardView?.let { v -> runCatching { wm?.removeView(v) } }
    cardView = null
  }

  private fun expandIsland() {
    if (expanded.value) return
    expandTick.intValue++
    addCardWindow()
    expanded.value = true
    applyCatcherState()
    scope.launch { morph.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 520f)) }
    scheduleAutoHide(EXPANDED_IDLE_MS)
  }

  private fun collapseToPill() {
    if (!expanded.value) return
    expanded.value = false
    applyCatcherState()
    scheduleAutoHide(PILL_AFTER_COLLAPSE_MS)
    scope.launch {
      morph.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 520f))
      // Only tear the card window down once it is completely invisible and settled.
      if (!expanded.value) removeCardWindow()
    }
  }

  /**
   * Pulling the card down opens the app and folds the island away (HyperOS' "下拉杆子打开应用").
   * 用户是去 App 里处理这笔，灵动岛上的事件还没确认 → 先进「待确认」再打开 App，避免静默丢单。
   */
  private fun openApp() {
    finishCurrent(true)
    runCatching {
      val intent = Intent(app, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      }
      app.startActivity(intent)
    }
  }

  // ---------------------------------------------------------------------------------------
  // Native-parity environment behaviour (HyperOS DynamicIsland):
  //  - shade / control center pulled down  -> window-level temp hide, restore on close;
  //  - screen off or keyguard locked        -> temp hide + timer paused, restore on unlock;
  //  - another app's super island on screen -> temp hide in place (never move the island),
  //    fold our card, restore ~500ms after the other island disappears.
  // ---------------------------------------------------------------------------------------

  fun setShadeOpen(open: Boolean) {
    if (shadeOpen.value == open) return
    shadeOpen.value = open
    updateTempHidden()
  }

  /** Another app's super island is expanded: step aside until it folds back. */
  fun setSystemIslandExpanded(expanded: Boolean) {
    if (systemIslandExpanded.value == expanded) return
    systemIslandExpanded.value = expanded
    updateTempHidden()
  }

  fun setOtherIsland(active: Boolean) {
    if (otherIslandActive == active) return
    otherIslandActive = active
    main.removeCallbacks(restorePosTask)
    if (active) {
      // Only one expanded super island at a time: give the system island the stage,
      // and temp-hide in place (position never changes).
      updateTempHidden()
      if (expanded.value) collapseToPill()
    } else {
      // HyperOS restores its island ~500ms after the other one disappears.
      main.postDelayed(restorePosTask, 500L)
    }
  }

  private fun updateTempHidden() {
    val hidden = screenHidden.value || shadeOpen.value || systemIslandExpanded.value || otherIslandActive
    if (tempHidden.value == hidden) return
    tempHidden.value = hidden
    if (hidden) pauseHide() else startHideIfIdle()
    applyCatcherState()
    applyIslandTouchable(!hidden)
  }

  private fun refreshEnvironment() {
    val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
    val km = app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    val hidden = !pm.isInteractive || km.isKeyguardLocked
    if (screenHidden.value != hidden) {
      screenHidden.value = hidden
      updateTempHidden()
    }
  }

  private fun registerEnv() {
    if (envRegistered) return
    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_SCREEN_OFF)
      addAction(Intent.ACTION_SCREEN_ON)
      addAction(Intent.ACTION_USER_PRESENT)
    }
    runCatching {
      ContextCompat.registerReceiver(app, envReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
      envRegistered = true
    }
    refreshEnvironment()
  }

  private fun unregisterEnv() {
    main.removeCallbacks(envRecheck)
    if (envRegistered) {
      runCatching { app.unregisterReceiver(envReceiver) }
      envRegistered = false
    }
  }

  private fun applyIslandTouchable(touchable: Boolean) {
    applyTouchable(pillView, touchable)
    applyTouchable(cardView, touchable)
  }

  private fun applyTouchable(view: View?, touchable: Boolean) {
    val v = view ?: return
    val w = wm ?: return
    val lp = (v.layoutParams as? WindowManager.LayoutParams) ?: return
    val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    val notTouchable = lp.flags and flag != 0
    if (notTouchable == !touchable) return
    lp.flags = if (touchable) lp.flags and flag.inv() else lp.flags or flag
    runCatching { w.updateViewLayout(v, lp) }
  }

  /** Arms the catcher only while the card is actually open and visible. */
  private fun applyCatcherState() {
    setCatcher(expanded.value && visible.value && !tempHidden.value)
  }

  /**
   * Arms/disarms the full-screen tap catcher below the island. Only a window flag
   * toggles (no resize, no re-layout of the compose view), so opening and folding the
   * card never causes a hitch — the earlier approach resized the island window between
   * wrap-content and full screen mid-animation, which is exactly what jittered.
   */
  private fun setCatcher(touchable: Boolean) {
    val c = catcher ?: return
    val w = wm ?: return
    val lp = (c.layoutParams as? WindowManager.LayoutParams) ?: return
    val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    val notTouchable = lp.flags and flag != 0
    if (notTouchable == !touchable) return
    lp.flags = if (touchable) lp.flags and flag.inv() else lp.flags or flag
    runCatching { w.updateViewLayout(c, lp) }
  }

  /**
   * Idle timers. Expanded folds back to the capsule after a short pause (HyperOS
   * default: 5s; we use 6s and reset on every touch inside the card) — the island is
   * not dismissed, so the info is never lost. Collapsed capsule folds away after
   * 30s untouched (or 15s if it just came back from the card); that is "超时未确认", so
   * the event goes into 待确认 instead of being dropped. The countdown is paused
   * while the environment hides the island (shade open / screen off / locked) and resumes
   * with the remaining time — a covered island never silently times out.
   */
  private fun scheduleAutoHide(delayMs: Long) {
    cancelHide()
    // 展开卡 idle 只是折回胶囊（不算超时）；胶囊超时未确认 = 用户没处理这笔 → 进「待确认」而不是静默消失。
    hideAction = { if (expanded.value) collapseToPill() else finishCurrent(true) }
    hideRemainingMs = delayMs
    startHideIfIdle()
  }

  private fun startHideIfIdle() {
    if (hideRunning || hideAction == null || tempHidden.value) return
    if (hideRemainingMs <= 0L) {
      main.post(hideTick)
      return
    }
    hideRunning = true
    hideStartedAt = SystemClock.uptimeMillis()
    main.postDelayed(hideTick, hideRemainingMs)
  }

  private fun pauseHide() {
    if (!hideRunning) return
    main.removeCallbacks(hideTick)
    hideRunning = false
    hideRemainingMs = (hideRemainingMs - (SystemClock.uptimeMillis() - hideStartedAt)).coerceAtLeast(0L)
  }

  private fun cancelHide() {
    main.removeCallbacks(hideTick)
    hideRunning = false
    hideAction = null
    hideRemainingMs = 0L
  }

  private fun guessCategory(e: PayEvent): String {
    // A remembered merchant rule always wins over the generic keyword guess.
    val saved = Ledger.findRule(e.merchant)?.takeIf { it.enabled }?.category
    if (saved != null) return saved
    return Categories.guess(e.merchant)
  }
}

@Composable
private fun IslandPillHost(
  event: PayEvent?,
  visible: Boolean,
  look: IslandLook,
  pillTopDp: Float,
  pillWidthDp: Float,
  pillHeightDp: Float,
  pillOffsetXDp: Float,
  cameraGapDp: Float,
  tempHidden: Boolean,
  morph: () -> Float,
  onExpand: () -> Unit,
  onDismiss: () -> Unit,
) {
  val ev = event ?: return
  // Environment hide (shade open / screen off / locked): shrink towards the camera and
  // fade, like HyperOS' window-level temp hide. Read inside graphicsLayer so the tween
  // only touches the render layer.
  val revealState = animateFloatAsState(
    targetValue = if (tempHidden) 0f else 1f,
    animationSpec = tween(durationMillis = if (tempHidden) 160 else 240),
    label = "pillReveal",
  )
  // Wrap-content window around the capsule only. The capsule slot is always measured at
  // its final size (even while hidden), so the window is created at its final bounds and
  // never resizes during its lifetime; opening/closing the card is a pure render-thread
  // scale/alpha on this same view, so there is no window resize to glitch a frame.
  Box(
    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    Box(
      Modifier
        .padding(top = pillTopDp.dp)
        .offset(x = pillOffsetXDp.dp)
        .width(pillWidthDp.dp)
        .height(pillHeightDp.dp),
      contentAlignment = Alignment.Center,
    ) {
      AnimatedVisibility(
        visible = visible,
        enter = slideInFromTop() + fadeIn(tween(180)),
        exit = slideOutToTop() + fadeOut(tween(160)),
      ) {
        CollapsedPill(
          ev = ev,
          look = look,
          pillWidthDp = pillWidthDp,
          pillHeightDp = pillHeightDp,
          cameraGapDp = cameraGapDp,
          onExpand = onExpand,
          onDismiss = onDismiss,
          modifier = Modifier.graphicsLayer {
            val p = morph()
            val rv = revealState.value
            alpha = (1f - p * 1.6f).coerceIn(0f, 1f) * rv
            scaleX = (1f - 0.12f * p) * (0.72f + 0.28f * rv)
            scaleY = (1f - 0.30f * p) * (0.30f + 0.70f * rv)
            transformOrigin = TransformOrigin(0.5f, 0f)
          },
        )
      }
    }
  }
}

@Composable
private fun IslandCardHost(
  event: PayEvent?,
  visible: Boolean,
  look: IslandLook,
  cardTopDp: Float,
  category: String,
  walletId: String,
  walletOptions: List<com.jiyibi.app.ui.Wallet>,
  saveRule: Boolean,
  expandTick: Int,
  tempHidden: Boolean,
  morph: () -> Float,
  onCategory: (String) -> Unit,
  onWallet: (String) -> Unit,
  onSaveRule: (Boolean) -> Unit,
  onConfirm: () -> Unit,
  onCollapse: () -> Unit,
  onOpenApp: () -> Unit,
  onDismiss: () -> Unit,
) {
  val ev = event ?: return
  val revealState = animateFloatAsState(
    targetValue = if (tempHidden) 0f else 1f,
    animationSpec = tween(durationMillis = if (tempHidden) 140 else 220),
    label = "cardReveal",
  )
  // Remembers the card's vertical drag offset. Flipped to a plain state on purpose: the
  // old code launched a coroutine + Animatable.snapTo on every touch move, which queued
  // one coroutine per frame and made dragging the card up stutter; a direct state write
  // is synchronous and only invalidates the graphicsLayer lambda.
  var dragY by remember { mutableFloatStateOf(0f) }
  var settleJob by remember { mutableStateOf<Job?>(null) }
  val scope = rememberCoroutineScope()
  val collapsePx = with(LocalDensity.current) { 34.dp.toPx() }
  val openPx = with(LocalDensity.current) { 26.dp.toPx() }
  val maxLiftPx = with(LocalDensity.current) { 130.dp.toPx() }
  val maxPullPx = with(LocalDensity.current) { 96.dp.toPx() }
  // A fold keeps the card where the finger left it so it shrinks from that spot instead
  // of teleporting back to its rest position; each fresh open resets the offset.
  LaunchedEffect(expandTick) {
    settleJob?.cancel()
    settleJob = null
    dragY = 0f
  }
  val dragState = rememberDraggableState { delta ->
    dragY = (dragY + delta).coerceIn(-maxLiftPx, maxPullPx)
  }
  // Full-width, wrap-height window dedicated to the card. It only exists while the card
  // is open (or folding), so the capsule's window is never touched. Taps on the rim
  // around the card fold it back; taps further down are caught by the full-screen
  // catcher window underneath.
  Box(
    Modifier
      .fillMaxWidth()
      .pointerInput(Unit) { detectTapGestures(onTap = { onCollapse() }) }
      .padding(start = CARD_MARGIN_DP.dp, end = CARD_MARGIN_DP.dp, bottom = 12.dp),
    contentAlignment = Alignment.TopCenter,
  ) {
    AnimatedVisibility(
      visible = visible,
      enter = slideInFromTop() + fadeIn(tween(180)),
      exit = slideOutToTop() + fadeOut(tween(160)),
    ) {
      Box(Modifier.fillMaxWidth().padding(top = cardTopDp.dp)) {
        ExpandedCard(
          ev = ev,
          look = look,
          category = category,
          walletId = walletId,
          wallets = walletOptions,
          saveRule = saveRule,
          onCategory = onCategory,
          onWallet = onWallet,
          onSaveRule = onSaveRule,
          onConfirm = onConfirm,
          dragY = { dragY },
          dragState = dragState,
          maxLiftPx = maxLiftPx,
          onDragStarted = {
            settleJob?.cancel()
            settleJob = null
          },
          onDragStopped = { velocity ->
            when {
              // Fold: animate out from the lifted position, no snap back first.
              dragY < -collapsePx || velocity < -900f -> onCollapse()
              // Pull down: open the app.
              dragY > openPx || velocity > 700f -> onOpenApp()
              else -> {
                settleJob?.cancel()
                settleJob = scope.launch {
                  animate(
                    initialValue = dragY,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 620f),
                  ) { value, _ -> dragY = value }
                }
              }
            }
          },
          onDismiss = onDismiss,
          modifier = Modifier.graphicsLayer {
            val p = morph()
            val rv = revealState.value
            alpha = (p * 1.6f).coerceIn(0f, 1f) * rv
            scaleX = 0.86f + 0.14f * p
            scaleY = (0.24f + 0.76f * p) * (0.60f + 0.40f * rv)
            transformOrigin = TransformOrigin(0.5f, 0f)
          },
        )
      }
    }
  }
}

private fun slideInFromTop() =
  androidx.compose.animation.slideInVertically(
    animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
    initialOffsetY = { -it },
  )

private fun slideOutToTop() =
  androidx.compose.animation.slideOutVertically(
    animationSpec = tween(180),
    targetOffsetY = { -it },
  )

private fun channelColor(channel: String) = if (channel == "微信") Color(0xFF2AAE67) else Color(0xFF1677FF)

@Composable
private fun CollapsedPill(
  ev: PayEvent,
  look: IslandLook,
  pillWidthDp: Float,
  pillHeightDp: Float,
  cameraGapDp: Float,
  onExpand: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val dark = look == IslandLook.DARK
  val shape = RoundedCornerShape(100.dp)
  // Opaque on purpose: at the top edge the pill sits over the status bar, and any
  // translucency would let the icons behind it bleed through.
  val bg = if (dark) Color(0xFF0B0D12) else Color(0xFFFFFFFF)
  val primary = if (dark) Color.White else Ds.inkStrong
  val secondary = if (dark) Color(0xB3FFFFFF) else Ds.inkMuted
  val border = if (dark) Color(0x33FFFFFF) else Color(0xFFFFFFFF)

  // Interaction: tap opens the card, a light horizontal flick hides the capsule
  // (HyperOS "轻扫隐藏"), and pressing gives the same small sink as a Dynamic Island.
  // The slide offset is a plain state written synchronously by the drag callback;
  // launching a coroutine per touch move (as the old Animatable.snapTo did) queued
  // work every frame and made the swipe stutter.
  val scope = rememberCoroutineScope()
  var slideX by remember { mutableFloatStateOf(0f) }
  var settleJob by remember { mutableStateOf<Job?>(null) }
  val dragState = rememberDraggableState { delta -> slideX += delta }
  val flickPx = with(LocalDensity.current) { 44.dp.toPx() }
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val pressScale by animateFloatAsState(
    targetValue = if (pressed) 0.96f else 1f,
    animationSpec = spring(dampingRatio = 0.7f, stiffness = 900f),
    label = "pillPress",
  )

  // Layout mirrors an iPhone Dynamic Island: content is split to the left and right of
  // the front camera, leaving a dead zone in the middle so the punch-hole never covers
  // the channel name or the amount.
  Row(
    modifier = modifier
      .width(pillWidthDp.dp)
      .height(pillHeightDp.dp)
      .graphicsLayer {
        translationX = slideX
        scaleX = pressScale
        scaleY = pressScale
        alpha = 1f - (kotlin.math.abs(slideX) / (flickPx * 4f)).coerceIn(0f, 0.6f)
      }
      .shadow(
        8.dp,
        shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = 0.14f),
        spotColor = Color.Black.copy(alpha = 0.16f),
      )
      .clip(shape)
      .background(
        if (dark) androidx.compose.ui.graphics.SolidColor(bg)
        else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEDF3FB))),
      )
      .border(1.dp, border, shape)
      .draggable(
        state = dragState,
        orientation = Orientation.Horizontal,
        onDragStarted = {
          settleJob?.cancel()
          settleJob = null
        },
        onDragStopped = { velocity ->
          if (kotlin.math.abs(slideX) > flickPx || kotlin.math.abs(velocity) > 900f) {
            slideX = 0f
            onDismiss()
          } else {
            settleJob?.cancel()
            settleJob = scope.launch {
              animate(
                initialValue = slideX,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.75f, stiffness = 700f),
              ) { value, _ -> slideX = value }
            }
          }
        },
      )
      .clickable(interactionSource = interaction, indication = null, onClick = onExpand)
      .padding(horizontal = PILL_PADDING_DP.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.size(7.dp).clip(CircleShape).background(channelColor(ev.channel)))
      Spacer(Modifier.width(5.dp))
      Text(
        text = ev.channel,
        style = Ds.small.copy(fontSize = 11.sp),
        color = secondary,
        maxLines = 1,
      )
    }
    Spacer(Modifier.width(cameraGapDp.dp))
    Text(
      text = "¥" + String.format(Locale.US, "%,.2f", ev.amountCents / 100.0),
      style = Ds.bodyStrong.copy(fontSize = 13.sp),
      color = primary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.End,
      modifier = Modifier.weight(1f),
    )
  }
}

/** Capsule geometry. Centre, dead zone and offsets come from the detected front-camera
 *  cutout at attach time (see IslandOverlay.attach / detectCameraHole). */
private const val PILL_WIDTH_DP = 130f
private const val PILL_HEIGHT_DP = 34f
private const val PILL_PADDING_DP = 8f
/** Minimum dead zone between the two halves of the capsule (camera gap). */
private const val PILL_MIN_GAP_DP = 26f
private const val PILL_GAP_PAD_DP = 8f
/** Width of everything beside the camera gap: padding + channel label + amount. */
private const val PILL_SIDE_CONTENT_DP = 104f
private const val CARD_MARGIN_DP = 14f
/** Gap between the bottom of the punch-hole and the top of the expanded card. */
private const val CARD_TOP_GAP_DP = 8f

/** Idle timers (see IslandOverlay.scheduleAutoHide). HyperOS folds an expanded island
 *  back into its summary after 5s; the capsule itself is a transient payment prompt. */
private const val PILL_LIFETIME_MS = 30_000L
private const val PILL_AFTER_COLLAPSE_MS = 15_000L
private const val EXPANDED_IDLE_MS = 6_000L
/** 灵动岛等待队列上限：积压超过这个数的新事件直接放进「待确认」，不无限排队。 */
private const val MAX_QUEUE = 32

@Composable
private fun ExpandedCard(
  ev: PayEvent,
  look: IslandLook,
  category: String,
  walletId: String,
  wallets: List<com.jiyibi.app.ui.Wallet>,
  saveRule: Boolean,
  onCategory: (String) -> Unit,
  onWallet: (String) -> Unit,
  onSaveRule: (Boolean) -> Unit,
  onConfirm: () -> Unit,
  dragY: () -> Float,
  dragState: DraggableState,
  maxLiftPx: Float,
  onDragStarted: () -> Unit,
  onDragStopped: (Float) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  // The card inherits the capsule's look: a white glass capsule opens into a white
  // glass card, the dark capsule into a dark card. (HyperOS' own expanded card is dark
  // because the stock island is black; ours follows whatever the pill is.)
  val dark = look == IslandLook.DARK
  val shape = RoundedCornerShape(32.dp)
  val title = if (dark) Color.White else Ds.inkStrong
  val muted = if (dark) Color(0xB8FFFFFF) else Ds.inkMuted
  val surface = if (dark) {
    Brush.verticalGradient(listOf(Color(0xFF232834), Color(0xFF0D1016)))
  } else {
    Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEDF3FB)))
  }
  val edge = if (dark) Color(0x1FFFFFFF) else Color(0xFFFFFFFF)
  val amount = "¥" + String.format(Locale.US, "%,.2f", ev.amountCents / 100.0)

  // Vertical drag, two directions: up folds the card back into the capsule ("上推还原"),
  // down pulls the bottom handle to open the app ("下拉打开应用"). The card follows the
  // finger a little, then either commits the gesture or springs back. The offset is read
  // inside graphicsLayer so per-frame drag updates only touch the render layer.
  Column(
    modifier = modifier
      .fillMaxWidth()
      .graphicsLayer {
        val dy = dragY()
        translationY = dy
        alpha = if (dy < 0f) 1f - (-dy / maxLiftPx).coerceIn(0f, 0.4f) else 1f
      }
      .draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        onDragStarted = { onDragStarted() },
        onDragStopped = { velocity -> onDragStopped(velocity) },
      )
      // Blank-card taps are swallowed here so they never reach the outside-tap catcher.
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = {},
      )
      .shadow(
        if (dark) 16.dp else 14.dp,
        shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = if (dark) 0.28f else 0.14f),
        spotColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.16f),
      )
      .clip(shape)
      .background(surface)
      .border(1.dp, edge, shape)
      .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
  ) {
    // Header: avatar + title on the first line, and the wallet picker on the second line
    // (it replaces the old status caption, so the card keeps its exact height).
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(channelColor(ev.channel)),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = if (ev.channel == "微信") "微" else "支",
          style = Ds.bodyStrong.copy(fontSize = 17.sp),
          color = Color.White,
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        val person = ev.peer.ifEmpty { ev.merchant }
        val headTitle = when (ev.direction) {
          PayDirection.INCOME -> "${person.ifEmpty { ev.channel }} 转入 $amount"
          PayDirection.TRANSFER -> "转给 ${person.ifEmpty { "他人" }} $amount"
          else -> if (ev.merchant.isNotEmpty()) "${ev.merchant} $amount" else "${ev.channel}支付 $amount"
        }
        Text(
          text = headTitle,
          style = Ds.title.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 23.sp),
          color = title,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        // Wallet options only from the paying channel: WeChat -> WeChat wallets,
        // Alipay -> Alipay wallets. Chip row stays 26dp tall so the header is ~53dp.
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (ev.direction == PayDirection.INCOME) "入账" else "扣款",
            style = Ds.micro.copy(fontSize = 11.sp, lineHeight = 16.sp),
            color = muted,
            maxLines = 1,
          )
          Spacer(Modifier.width(6.dp))
          Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            wallets.forEach { w ->
              IslandChip(
                text = w.name,
                selected = w.id == walletId,
                dark = dark,
                onClick = { onWallet(w.id) },
                compact = true,
              )
            }
          }
        }
      }
    }
    Spacer(Modifier.height(8.dp))
    val isExpense = ev.direction == PayDirection.EXPENSE
    val isIncome = ev.direction == PayDirection.INCOME
    if (isExpense || isIncome) {
      // One scrollable row of category chips keeps the card as compact as a real island.
      // 支出用支出分类；收入用收入分类（生活费 / 工资 / 红包 / 经营收款 / AA 代收 / 报销 …），
      // 收款人可以在卡上直接改分类。转账没有分类可选，仍是单独一行按钮。
      val chips = if (isIncome) Ledger.incomeCategories else Ledger.expenseCategories
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        chips.forEach { c ->
          IslandChip(text = c, selected = c == category, dark = dark, onClick = { onCategory(c) })
        }
      }
      Spacer(Modifier.height(12.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      if (isExpense) {
        // 「存为常付」只对支出有意义：记住商家 → 分类，下次同类支出静默入账。
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .clickable { onSaveRule(!saveRule) }
            .padding(end = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(text = "存为常付", style = Ds.caption.copy(fontSize = 12.sp), color = muted)
          Spacer(Modifier.width(6.dp))
          IslandSwitch(checked = saveRule, dark = dark, onCheckedChange = onSaveRule)
        }
        Box(
          modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 10.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(text = "不是这笔", style = Ds.small.copy(fontSize = 13.sp), color = muted)
        }
      } else {
        Box(
          modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(100.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 12.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(text = "不是这笔", style = Ds.small.copy(fontSize = 13.sp), color = muted)
        }
      }
      Box(
        modifier = Modifier
          .weight(1f)
          .height(38.dp)
          .clip(RoundedCornerShape(100.dp))
          .background(Ds.primary)
          .clickable(onClick = onConfirm),
        contentAlignment = Alignment.Center,
      ) {
        Text(text = "就这么记", style = Ds.button.copy(fontSize = 14.sp), color = Color.White)
      }
    }
    Spacer(Modifier.height(10.dp))
    // Bottom handle: the little bar you pull down to open the app (HyperOS live island).
    Box(
      modifier = Modifier
        .align(Alignment.CenterHorizontally)
        .width(34.dp)
        .height(4.dp)
        .clip(RoundedCornerShape(100.dp))
        .background(if (dark) Color(0x59FFFFFF) else Color(0x33121C31)),
    )
  }
}

@Composable
private fun IslandSwitch(checked: Boolean, dark: Boolean, onCheckedChange: (Boolean) -> Unit) {
  val progress by animateFloatAsState(if (checked) 1f else 0f, label = "islandSwitch")
  val off = if (dark) Color(0x3DFFFFFF) else Color(0xFFD5DDE9)
  val track = androidx.compose.ui.graphics.lerp(off, Ds.primary, progress)
  Box(
    modifier = Modifier
      .size(36.dp, 20.dp)
      .clip(RoundedCornerShape(100.dp))
      .background(track)
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
      ) { onCheckedChange(!checked) }
      .padding(2.dp),
    contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
  ) {
    Box(Modifier.size(16.dp).clip(CircleShape).background(Color.White))
  }
}

/** Island chip: compact mode is the 26dp wallet picker line; default is the 34dp category chip. */
@Composable
private fun IslandChip(
  text: String,
  selected: Boolean,
  dark: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  val bg = when {
    selected -> Ds.primary
    dark -> Color(0x17FFFFFF)
    else -> Color(0xCCFFFFFF)
  }
  val fg = when {
    selected -> Color.White
    dark -> Color(0xE6FFFFFF)
    else -> Ds.ink
  }
  val edge = when {
    selected -> Color.Transparent
    dark -> Color(0x1FFFFFFF)
    else -> Ds.chipBorder
  }
  val shape = if (compact) RoundedCornerShape(100.dp) else RoundedCornerShape(12.dp)
  Box(
    modifier = modifier
      .height(if (compact) 26.dp else 34.dp)
      .clip(shape)
      .background(bg)
      .border(1.dp, edge, shape)
      .clickable(onClick = onClick)
      .padding(horizontal = if (compact) 11.dp else 13.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text,
      style = if (compact) Ds.micro.copy(fontSize = 12.sp) else Ds.chip.copy(fontSize = 13.sp),
      color = fg,
      maxLines = 1,
    )
  }
}

private fun dpToPx(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

private data class ScreenMetrics(val width: Int, val height: Int, val density: Float)

/**
 * Real display metrics. The app's own `resources.displayMetrics` can be scaled by
 * compatibility mode (e.g. 1040px wide reported on a 1200px panel), so ask the display
 * context that hosts the overlay window first and only fall back to app metrics.
 */
private fun realScreenMetrics(host: Context, app: Context): ScreenMetrics {
  runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val display: Display? =
        host.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
      if (display != null) {
        val ctx = host.createDisplayContext(display)
        val wmgr = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val m = wmgr?.maximumWindowMetrics
        if (m != null && m.bounds.width() > 0 && m.bounds.height() > 0) {
          val d = if (m.density > 0f) m.density else host.resources.displayMetrics.density
          return ScreenMetrics(m.bounds.width(), m.bounds.height(), d)
        }
      }
    }
  }
  val res = app.resources.displayMetrics
  return ScreenMetrics(res.widthPixels, res.heightPixels, res.density)
}

/**
 * Locates the front camera (punch-hole / notch) in screen pixels. Sources are tried in
 * order so the island works across systems and ROMs without fixed offsets:
 *  1. `displayCutout.boundingRects` of the real overlay display (not compat-scaled);
 *  2. same from the host context (accessibility service window context);
 *  3. same from the app context;
 *  4. the platform path string `config_mainBuiltInDisplayCutout` ("M 566,0 ...") whose
 *     coordinates are in display pixels — a fallback for builds where the cutout insets
 *     are not exposed to overlay windows.
 * Returns null when nothing is reported; callers then centre on the status bar.
 */
private fun detectCameraHole(host: Context, app: Context, screen: ScreenMetrics): Rect? {
  val found = mutableListOf<Rect>()
  fun addCutout(c: Context) {
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val wmgr = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val cutout = wmgr?.maximumWindowMetrics?.windowInsets?.displayCutout
        cutout?.boundingRects?.let { rects -> rects.forEach { if (it.width() > 0 && it.height() > 0) found += it } }
      }
    }
  }
  runCatching {
    val display = host.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    if (display != null) addCutout(host.createDisplayContext(display))
  }
  addCutout(host)
  if (host !== app) addCutout(app)
  if (found.isEmpty()) {
    runCatching {
      val id = app.resources.getIdentifier("config_mainBuiltInDisplayCutout", "string", "android")
      if (id > 0) parseCutoutPath(app.resources.getString(id), screen)?.let { found += it }
    }
  }
  val limitW = (screen.width * 0.5f).toInt()
  val limitH = screen.height * 0.2f
  return found
    .filter { it.top <= screen.height * 0.05f && it.height() < limitH && it.width() in 1 until limitW }
    .minWithOrNull(
      compareBy<Rect>(
        { kotlin.math.abs(it.exactCenterX() - screen.width / 2f) },
        { it.top },
      ),
    )
}

/** Extracts the bounding box of the cutout path description (numbers are x,y pairs in px). */
private fun parseCutoutPath(path: String, screen: ScreenMetrics): Rect? {
  val nums = Regex("-?\\d+(?:\\.\\d+)?").findAll(path).map { it.value.toFloat() }.toList()
  if (nums.size < 4) return null
  var minX = Float.MAX_VALUE
  var minY = Float.MAX_VALUE
  var maxX = -Float.MAX_VALUE
  var maxY = -Float.MAX_VALUE
  var i = 0
  while (i + 1 < nums.size) {
    val x = nums[i]
    val y = nums[i + 1]
    i += 2
    if (x < 0f || y < 0f || x > screen.width + 0.5f || y > screen.height + 0.5f) continue
    if (x < minX) minX = x
    if (x > maxX) maxX = x
    if (y < minY) minY = y
    if (y > maxY) maxY = y
  }
  if (maxX <= minX || maxY <= minY) return null
  return Rect(minX.toInt(), minY.toInt(), maxX.toInt(), maxY.toInt())
}

private fun statusBarHeight(context: Context): Int {
  val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
  return if (id > 0) context.resources.getDimensionPixelSize(id) else dpToPx(context, 28)
}
