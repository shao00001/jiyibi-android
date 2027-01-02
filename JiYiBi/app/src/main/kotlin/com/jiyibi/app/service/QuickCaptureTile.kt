package com.jiyibi.app.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.jiyibi.app.MainActivity
import com.jiyibi.app.R

/**
 * 控制中心 / 通知栏磁贴「记一笔·识屏」。
 *
 * 用户自己把磁贴拖进快捷开关后，停在微信支付/转账结果页 → 下拉通知栏点一下：
 * 无障碍读屏已开启时收起通知栏并拉起 [QuickCaptureActivity]（截屏识别，结果走灵动岛确认卡）；
 * 没开启时提示并打开主界面去权限页。没点的时候磁贴不运行、不截图，自动识别照常工作。
 */
class QuickCaptureTile : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    val tile = qsTile ?: return
    val ready = IslandAccessibilityService.instance != null
    tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_scan)
    tile.label = getString(R.string.tile_capture_label)
    tile.state = if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      tile.subtitle = getString(if (ready) R.string.tile_capture_ready else R.string.tile_capture_off)
    }
    tile.updateTile()
  }

  override fun onClick() {
    super.onClick()
    if (IslandAccessibilityService.instance == null) {
      Toast.makeText(applicationContext, R.string.tile_need_accessibility, Toast.LENGTH_SHORT).show()
      launchAndCollapse(
        Intent(this, MainActivity::class.java).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
      )
      return
    }
    launchAndCollapse(
      Intent(this, QuickCaptureActivity::class.java).apply {
        addFlags(
          Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
            Intent.FLAG_ACTIVITY_NO_ANIMATION
        )
      }
    )
  }

  /** 收起通知栏并拉起目标页：Android 14+ 用 PendingIntent 重载，旧系统用原来的 Intent 重载。 */
  private fun launchAndCollapse(intent: Intent) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val pi = PendingIntent.getActivity(
        this,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      startActivityAndCollapse(pi)
    } else {
      @Suppress("DEPRECATION")
      startActivityAndCollapse(intent)
    }
  }
}
