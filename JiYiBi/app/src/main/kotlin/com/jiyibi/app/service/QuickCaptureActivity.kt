package com.jiyibi.app.service

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import com.jiyibi.app.R

/**
 * 磁贴的透明触发页：不画任何内容，只负责「通知栏收起 → 等动画结束 → 让无障碍服务截屏识别」。
 *
 * 点磁贴后通知栏由 [QuickCaptureTile] 的 startActivityAndCollapse 收起；这个页面完全透明、
 * 无切换动画，屏幕上仍是原来的微信页面，所以无障碍 takeScreenshot 截到的就是它。
 * 成功时灵动岛确认卡就是结果；失败只 toast 一句原因；页面立刻结束，用户不会离开原来的 App。
 */
class QuickCaptureActivity : Activity() {

  private val handler = Handler(Looper.getMainLooper())
  private var done = false

  private val timeout = Runnable {
    if (!done) finishWithToast(R.string.tile_timeout)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    window.setDimAmount(0f)
    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    if (savedInstanceState != null) {
      finish()
      return
    }
    // 给通知栏收起动画留时间；早了会截到通知栏本身。
    handler.postDelayed({ startCapture() }, SHADE_SETTLE_MS)
  }

  private fun startCapture() {
    if (done) return
    val svc = IslandAccessibilityService.instance
    if (svc == null) {
      finishWithToast(R.string.tile_need_accessibility)
      return
    }
    handler.postDelayed(timeout, CAPTURE_TIMEOUT_MS)
    svc.captureManual { result ->
      handler.post {
        if (done) return@post
        handler.removeCallbacks(timeout)
        when (result) {
          ManualCaptureResult.SHOWN -> finishQuietly()
          ManualCaptureResult.NONE -> finishWithToast(R.string.tile_not_recognized)
          ManualCaptureResult.BUSY -> finishWithToast(R.string.tile_busy)
          ManualCaptureResult.ALREADY_AUTO -> finishWithToast(R.string.tile_already_auto)
          ManualCaptureResult.ALREADY_SHOWN -> finishWithToast(R.string.tile_already_shown)
          ManualCaptureResult.OTHER_PENDING -> finishWithToast(R.string.tile_other_pending)
          ManualCaptureResult.NOT_SHOWN -> finishWithToast(R.string.tile_not_shown)
          ManualCaptureResult.UNSUPPORTED -> finishWithToast(R.string.tile_unsupported)
        }
      }
    }
  }

  private fun finishQuietly() {
    if (done) return
    done = true
    handler.removeCallbacksAndMessages(null)
    finish()
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)
  }

  private fun finishWithToast(res: Int) {
    if (done) return
    done = true
    handler.removeCallbacksAndMessages(null)
    Toast.makeText(applicationContext, res, Toast.LENGTH_SHORT).show()
    finish()
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)
  }

  override fun onDestroy() {
    done = true
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  companion object {
    /** 给通知栏收起动画留的时间（毫秒）。 */
    private const val SHADE_SETTLE_MS = 450L
    /** 最多等截图 + OCR 这么久，超时提示重试。 */
    private const val CAPTURE_TIMEOUT_MS = 6_000L
  }
}
