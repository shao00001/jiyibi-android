package com.jiyibi.app.data

/**
 * Pure-Kotlin parser for WeChat / Alipay payment notifications.
 *
 * Real-world realities (see docs/通知抓取研究.md):
 *  - WeChat "微信支付" notifications are usually just "已支付 ¥13.10" — no merchant name.
 *  - Alipay "交易提醒" often carries the merchant: "你有一笔 32.00 元的支出，牛肉面馆".
 *  - Transfers: "你已成功向张三转账 50.00 元" / "张三向你转账 ¥200.00".
 *  - Income: "微信支付收款 0.01元" / "收款到账".
 *  - Lots of noise: refunds, pending payments, marketing lines, points, wealth products.
 *
 * So parsing is: merge every text field -> reject noise -> require a money token ->
 * classify (transfer out / income / transfer in / expense) -> peel a counterparty or
 * merchant name out where the wording allows it.
 */
enum class PayDirection { EXPENSE, INCOME, TRANSFER, IGNORE }

data class PayEvent(
  val pkg: String,
  val channel: String,
  val amountCents: Int,
  val merchant: String,
  val direction: PayDirection,
  val title: String,
  val text: String,
  val timestamp: Long,
  /** 转账对方/收款对方的名字，解析不出来时为空串。 */
  val peer: String = "",
)

object NotifyParser {
  const val WECHAT = "com.tencent.mm"
  const val ALIPAY = "com.eg.android.AlipayGphone"
  val WATCHED = setOf(WECHAT, ALIPAY)

  private val moneyRe = Regex("""(?:[¥￥]\s*)?([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*(?:元|块)""")
  private val symbolMoneyRe = Regex("""[¥￥]\s*([0-9]{1,6}(?:\.[0-9]{1,2})?)""")

  /**
   * 永远不记的噪声：退款、未完成、理财搬运、营销与系统提示。
   * 注意「已到账 / 转入 / 转出 / 充值」不能放这里：真实的收款 / 转账通知常带这些词
   * （如「转账已到账」），放进硬噪声会把收入整条丢掉。
   */
  private val hardNoise = listOf(
    "退款", "退回", "待支付", "待付款", "未支付", "支付失败", "付款失败", "交易关闭", "已取消",
    "领取", "积分", "优惠", "立减", "返现",
    "余额宝", "零钱通", "提现", "理财", "蚂蚁森林", "能量", "签到",
    "账单已出", "还款", "验证码", "登录", "安全提醒", "绑定", "开通",
  )

  private val expenseWords = listOf("已支付", "付款成功", "支付成功", "支出", "消费", "已付款", "扣款成功", "成功付款", "付款金额")

  /** 明确的收款信号（没有转账二字时用）。 */
  private val incomeWords = listOf(
    "向你付款", "向您付款", "微信支付收款", "收款到账", "收款成功", "已收款", "收到一笔", "收到转账", "入账",
  )

  /** 明确的「转给你」信号。 */
  private val incomingTransferWords = listOf("向你转账", "向您转账", "转给你", "转账给你", "向你转了", "给你转账")

  /** 明确的「转出去」信号。 */
  private val outgoingTransferWords = listOf("转账成功", "已转账", "发起转账", "转账给", "转给")

  private val toPeerRe1 = Regex("""(?:向|给)\s*([^\s，,。:：!！?？¥￥0-9]{1,12}?)\s*转账""")
  private val toPeerRe2 = Regex("""(?:转账给|转给)\s*([^\s，,。:：!！?？¥￥0-9]{1,12})""")
  private val fromPeerRe1 = Regex("""([^\s，,。:：!！?？¥￥0-9]{1,12}?)\s*(?:向你转账|向您转账|转给你|转账给你|向你转了|给你转账)""")
  private val fromPeerRe2 = Regex("""(?:收到|来自)\s*([^\s，,。:：!！?？¥￥0-9]{1,12})""")

  private val merchantStop = listOf("点击", "查看", "详情", "来自", "。", "，", ",", "（", "(")

  /** Extract amount in cents; returns null when no money token is found. */
  fun parseAmountCents(text: String): Int? {
    val raw = symbolMoneyRe.find(text)?.groupValues?.get(1)
      ?: moneyRe.find(text)?.groupValues?.get(1)
      ?: return null
    val parts = raw.split(".")
    val yuan = parts[0].toIntOrNull() ?: return null
    val fen = if (parts.size > 1) parts[1].padEnd(2, '0').take(2).toIntOrNull() ?: 0 else 0
    return yuan * 100 + fen
  }

  private fun merchantFrom(text: String): String {
    val idx = text.indexOf("支出")
    if (idx < 0) return ""
    var rest = text.substring(idx + 2).trim().trimStart('，', ',', '：', ':', ' ', '的')
    for (stop in merchantStop) {
      val i = rest.indexOf(stop)
      if (i >= 0) rest = rest.substring(0, i)
    }
    rest = rest.trim().trim('，', ',', '。', '.', ' ')
    return if (rest.length in 2..16) rest else ""
  }

  private fun cleanPeer(raw: String?): String {
    val s = raw?.trim()?.trim('，', ',', '。', '.', ' ', '的', '：', ':') ?: return ""
    if (s.length !in 1..12) return ""
    if (s == "你" || s == "您" || s == "我" || s == "对方") return ""
    return s
  }

  private fun outgoingPeer(text: String): String {
    cleanPeer(toPeerRe1.find(text)?.groupValues?.get(1)).let { if (it.isNotEmpty()) return it }
    return cleanPeer(toPeerRe2.find(text)?.groupValues?.get(1))
  }

  private fun incomingPeer(text: String): String {
    cleanPeer(fromPeerRe1.find(text)?.groupValues?.get(1)).let { if (it.isNotEmpty()) return it }
    return cleanPeer(fromPeerRe2.find(text)?.groupValues?.get(1))
  }

  /**
   * @param parts all visible text of the notification: title, text, bigText, subText, lines...
   */
  fun parse(pkg: String, parts: List<String>, timestamp: Long = System.currentTimeMillis()): PayEvent? {
    if (pkg !in WATCHED) return null
    val visible = parts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (visible.isEmpty()) return null
    val merged = visible.joinToString(" ")
    val channel = if (pkg == WECHAT) "微信" else "支付宝"
    val title = visible.firstOrNull().orEmpty()

    fun ignored() = PayEvent(pkg, channel, 0, "", PayDirection.IGNORE, title, merged, timestamp)

    if (hardNoise.any { merged.contains(it) }) return ignored()

    val cents = parseAmountCents(merged) ?: return null
    if (cents <= 0) return null

    val isExpense = expenseWords.any { merged.contains(it) }
    val hasTransfer = merged.contains("转账")
    val incomingTransfer = hasTransfer && incomingTransferWords.any { merged.contains(it) }
    val incomingPay = !hasTransfer &&
      (incomeWords.any { merged.contains(it) } || (!isExpense && merged.contains("收款")))
    val outgoingTransfer = hasTransfer && !incomingTransfer &&
      (outgoingTransferWords.any { merged.contains(it) } || merged.contains("向"))

    return when {
      incomingTransfer || incomingPay -> {
        val peer = incomingPeer(merged)
        PayEvent(pkg, channel, cents, peer, PayDirection.INCOME, title, merged, timestamp, peer = peer)
      }
      outgoingTransfer -> {
        val peer = outgoingPeer(merged)
        PayEvent(pkg, channel, cents, peer, PayDirection.TRANSFER, title, merged, timestamp, peer = peer)
      }
      isExpense -> {
        val merchant = if (pkg == ALIPAY) merchantFrom(merged) else ""
        PayEvent(pkg, channel, cents, merchant, PayDirection.EXPENSE, title, merged, timestamp)
      }
      else -> ignored()
    }
  }
}
