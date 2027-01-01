package com.jiyibi.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jiyibi.app.overlay.IslandController
import com.jiyibi.app.overlay.IslandLook
import com.jiyibi.app.overlay.IslandPrefs
import com.jiyibi.app.ui.Ledger

/**
 * Debug hook so the island can be triggered without a real payment:
 *   adb shell am broadcast -a com.jiyibi.app.PREVIEW --es look glass
 *   adb shell am broadcast -a com.jiyibi.app.PREVIEW --es look dark
 *   adb shell am broadcast -a com.jiyibi.app.PREVIEW --es screenPay 2 --es merchant 测试
 *       （模拟无障碍读屏命中微信收银台「支付成功」页，走完整的读屏兜底流程）
 */
class PreviewReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    IslandPrefs.init(context)
    Ledger.init(context)
    val screenPay = intent.getStringExtra("screenPay")?.toIntOrNull()
    if (screenPay != null) {
      val merchant = intent.getStringExtra("merchant") ?: ""
      IslandAccessibilityService.instance?.debugScreenPay(screenPay, merchant)
      return
    }
    if (intent.getBooleanExtra("ocrTest", false)) {
      IslandAccessibilityService.instance?.debugOcrTest()
      return
    }
    val look = intent.getStringExtra("look")?.let { IslandLook.from(it) }
    if (intent.getBooleanExtra("onlyOther", false)) {
      IslandController.debugOtherIsland(intent.getBooleanExtra("otherIsland", false))
      return
    }
    if (intent.hasExtra("otherIsland")) {
      IslandController.debugOtherIsland(intent.getBooleanExtra("otherIsland", false))
    }
    val dir = when (intent.getStringExtra("dir")) {
      "income" -> com.jiyibi.app.data.PayDirection.INCOME
      "transfer" -> com.jiyibi.app.data.PayDirection.TRANSFER
      else -> com.jiyibi.app.data.PayDirection.EXPENSE
    }
    val channel = intent.getStringExtra("channel") ?: "微信"
    if (!IslandController.preview(context, look, dir, channel)) {
      IslandController.toast(context, "还没给悬浮窗权限")
    }
  }
}
