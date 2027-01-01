package com.jiyibi.app.data

/**
 * 同一笔支付可能被两条路径同时发现：
 *  - 通知监听：微信 / 支付宝的付款通知；
 *  - 无障碍读屏：微信收银台的「支付成功 ¥xx.xx」页面（微信有时不发通知，例如拼多多内的微信支付）。
 * 两条路都认到同一笔时只让先到的那条处理一次：同渠道、同方向、同金额在 [WINDOW_MS] 内只放行一次。
 */
object PayGate {
  private const val WINDOW_MS = 15_000L
  private val recent = HashMap<String, Long>()

  @Synchronized
  fun claim(channel: String, direction: PayDirection, amountCents: Int): Boolean {
    val now = System.currentTimeMillis()
    val key = "$channel|$direction|$amountCents"
    val last = recent[key]
    if (last != null && now - last in 0 until WINDOW_MS) return false
    recent[key] = now
    if (recent.size > 32) recent.entries.removeAll { now - it.value > 60_000L }
    return true
  }
}
