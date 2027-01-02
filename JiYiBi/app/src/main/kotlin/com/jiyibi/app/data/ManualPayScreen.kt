package com.jiyibi.app.data

/** 手动识屏（通知栏磁贴）从一张全屏截图里读到的结果。 */
data class ManualPay(
  val amountCents: Int,
  val peer: String,
  val direction: PayDirection,
)

/**
 * 手动识屏的宽松解析：**只补微信内好友转账 / 收款**这类自动监听覆盖不到的页面
 * （聊天窗口里发起的转账、确认收款，自动路径靠通知与收银台触发都碰不到）。
 *
 * 与 [WeChatPayScreen] 的自动规则不同，这里**允许出现「转账」**（自动规则把含「转账」
 * 的页整页拒收，那是为了避免把聊天里的转账卡片当成已付款）；但普通「支付成功 ¥13.10」
 * 这类页面**不认**——那是自动监听/读屏的职责，不能在这里重复弹卡。认不出转账信号就
 * 返回 null，不猜。
 *
 * 方向判定：
 *  - 「已存入零钱 / 收款到账」或「已收款 / 收款成功 / 已收钱」→ 收入（收款方；收款码页没有对方昵称也认）
 *  - 「转账成功 / 已转账 / 转给 / 等待对方确认收款」→ 转给好友（付款方）
 *  - 付款方看到对方已收下：「对方已收款 / 对方已收钱 / 已被接收 / 李明航已收款」→ 转给好友（付款方）
 *    （微信转账详情页会写「李明航已收款」，从付款方角度看是转出，不能当成自己收款）
 *  - 「支付成功」+ 实名校验昵称（如「李明航(**航)」）→ 转给好友（付款方成功页；真机样本）
 *  - 收款方「待你确认收款 / 确认收款」页 → 钱还没到账，不记
 *  - 普通「支付成功」页没有对方、没有转账字样 → 不认（交给自动路径）
 */
object ManualPayScreen {
  /** 结果页上出现这些词说明操作没成功或页面不对，整页放弃。 */
  private val badWords = listOf(
    "支付失败", "付款失败", "交易关闭", "已取消", "已过期", "已退还", "已退回", "退款",
    "待支付", "未支付", "待付款", "支付密码", "请输入密码", "确认支付", "立即支付",
  )
  private val paySuccessWords = listOf("支付成功", "付款成功", "支付完成")
  private val transferOutWords = listOf("转账成功", "已转账", "转账已发出", "转账给", "转给")
  /** 付款方发出后等对方确认：钱已扣，记转账。 */
  private val waitingOutWords = listOf("待对方确认收款", "等待对方确认收款", "等待好友确认收款")
  /** 付款方视角：对方已收下（聊天转账卡片、转账详情页）。 */
  private val senderAcceptedWords = listOf("已被接收", "对方已收款", "对方已收钱", "对方已接收")
  /** 收款方视角：明确到账。 */
  private val depositedWords = listOf("已存入零钱", "已存入微信零钱", "已存入余额", "收款到账")
  /** 收款方视角，但可能与付款方页面共用（例如「李明航已收款」是对方收了钱）。 */
  private val receivedWords = listOf("已收款", "收款成功", "已收钱")
  /** 收款方还没确认：钱没到手，不记。 */
  private val receiverPendingWords = listOf("待你确认", "待确认收款", "请确认收款", "立即收款", "确认收款")
  /** 「李明航已收款 / 王五已收钱」——名字在「已收款」前面表示对方收下了。 */
  private val nameReceivedRe = Regex("""([^\s，,。:：¥￥0-9]{1,12}?)\s*(?:已收款|已收钱)""")

  private val symbolRe = Regex("""[¥￥]\s*([0-9]{1,6}(?:\.[0-9]{1,2})?)""")
  private val yuanRe = Regex("""([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*元""")
  /** 整屏 OCR 的裸金额：只认正好两位小数，排除百分比（年化、折扣）和带更多小数位的数字。 */
  private val bareDecimalRe = Regex("""(?<![0-9.])([0-9]{1,6}\.[0-9]{2})(?![0-9%])""")

  private val timeRe = Regex("""^\d{1,2}:\d{2}$""")
  private val batteryRe = Regex("""^\d{1,3}%$""")
  private val statusRe = Regex("""^(?:5G|4G|3G|HD|VoLTE|WiFi|WLAN)$""", RegexOption.IGNORE_CASE)

  fun parse(lines: List<String>): ManualPay? {
    val raw = lines.map { it.trim() }.filter { it.isNotEmpty() }
      .filterNot { timeRe.matches(it) || batteryRe.matches(it) || statusRe.matches(it) }
    val visible = WeChatPayScreen.cleanNoise(raw)
    if (visible.isEmpty()) return null
    val merged = visible.joinToString(" ")
    if (badWords.any { merged.contains(it) }) return null

    val received = receivedWords.any { merged.contains(it) }
    val deposited = depositedWords.any { merged.contains(it) }
    val paid = paySuccessWords.any { merged.contains(it) }
    val transferOut = transferOutWords.any { merged.contains(it) }
    val waitingOut = waitingOutWords.any { merged.contains(it) }
    // 付款方详情页的「李明航已收款」：名字在前，说明是对方收下了，不是自己收款
    val senderNamedReceived = nameReceivedRe.findAll(merged)
      .any { WeChatPayScreen.isNameLike(it.groupValues[1]) }
    val senderAccepted = senderAcceptedWords.any { merged.contains(it) } || senderNamedReceived

    // 收款方的「待你确认收款 / 确认收款」页：还没入账，不能记
    if (!received && !deposited && !paid && !transferOut && !waitingOut && !senderAccepted &&
      receiverPendingWords.any { merged.contains(it) }
    ) return null
    if (!received && !deposited && !paid && !transferOut && !waitingOut && !senderAccepted) return null

    val cents = WeChatPayScreen.amountFromText(merged)
    if (cents <= 0) return null
    val peer = WeChatPayScreen.extractPeer(visible)
    val direction = when {
      // 付款方：转账成功 / 等对方确认 / 对方已收下（「已被接收」聊天卡片、转账详情页「李明航已收款」）
      transferOut || waitingOut || senderAccepted -> PayDirection.TRANSFER
      // 「支付成功」+ 实名校验昵称（昵称(**某)）是好友转账成功页，真机样本：支付成功 / 李明航(**航) / 0.01 / 完成
      paid && peer.isNotEmpty() -> PayDirection.TRANSFER
      // 收款方：到账页 / 收款码「收款成功」页，没有对方昵称也直接记收入
      (deposited || received) -> PayDirection.INCOME
      // 普通「支付成功 ¥13.10」：自动监听/读屏负责，手动磁贴不接手
      else -> return null
    }
    return ManualPay(cents, peer, direction)
  }
}
