package com.jiyibi.app.data

/** 从微信收银台「支付成功」页读到的付款结果。peer = 对方昵称/收款方（没认出来为空串）。 */
data class ScreenPay(val amountCents: Int, val merchant: String, val peer: String = "")

/**
 * 无障碍读屏兜底。
 *
 * 在拼多多这类 App 里用微信支付时，微信有时根本不发系统通知（通知监听收不到任何东西），
 * 但微信收银台付款完成后一定会显示「支付成功」+ 金额的页面。
 * 这里只认明确的成功字样 + 金额，且调用方只在刚出现过微信收银台后的短时间窗口内扫描。
 */
object WeChatPayScreen {
  private val successWords = listOf("支付成功", "付款成功", "支付完成")
  private val notPayWords = listOf(
    "转账", "收款成功", "收款到账", "已收款", "待支付", "支付失败", "付款失败", "交易关闭", "支付密码",
  )
  /** 收款成功页（收款码 / 二维码收款到账）关键词。 */
  private val incomeWords = listOf(
    "收款成功", "收款到账", "已收款", "已收钱", "已存入零钱", "已存入微信零钱",
    "二维码收款", "收款到账通知",
  )
  /** 收款页排除词：未确认、支出成功页、失败/退款页，以及好友转账页。 */
  private val incomeExcludeWords = listOf(
    "待你确认", "待确认收款", "确认收款", "立即收款", "待接收",
    "支付成功", "付款成功", "支付完成", "支付失败", "付款失败", "交易关闭",
    "已取消", "已过期", "已退还", "已退回", "退款", "支付密码", "请输入密码", "转账",
  )
  private val symbolRe = Regex("""[¥￥]\s*([0-9]{1,6}(?:\.[0-9]{1,2})?)""")
  private val yuanRe = Regex("""([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*元""")
  /** OCR 有时把「¥」认丢，退而求其次认单独的「xx.xx」。 */
  private val bareDecimalRe = Regex("""(?<![0-9.])([0-9]{1,6}\.[0-9]{1,2})(?![0-9])""")

  /** 状态栏网速单位行（KB/s、MB/S 等），OCR 常把「23.4」和「KB/s」认成两行。 */
  private val speedUnitRe = Regex("""(?i)^[KMG]?B?/(S|秒)\.?$""")
  private val pureNumberRe = Regex("""^[0-9]+(?:\.[0-9]+)?$""")

  /** 去掉状态栏噪声行（网速读数、紧挨网速单位的数字），否则「23.4 KB/s」会被当成 ¥23.40。 */
  fun cleanNoise(lines: List<String>): List<String> {
    if (lines.isEmpty()) return lines
    val isSpeed = BooleanArray(lines.size) { i ->
      val t = lines[i].replace(" ", "")
      speedUnitRe.matches(t) || t.contains("/s", ignoreCase = true) || t.contains("KB", ignoreCase = true) && t.contains("/")
    }
    val out = ArrayList<String>(lines.size)
    for (i in lines.indices) {
      if (isSpeed[i]) continue
      if (pureNumberRe.matches(lines[i]) &&
        ((i > 0 && isSpeed[i - 1]) || (i + 1 < lines.size && isSpeed[i + 1]))
      ) continue
      out += lines[i]
    }
    return out
  }

  /**
   * @param lines 微信页面当前可见的文字（text / contentDescription），或 OCR 识别出的文字行
   * @param merchant 根据拉起收银台的 App 得到的商户名（可为空）
   */
  fun parse(lines: List<String>, merchant: String = ""): ScreenPay? {
    val visible = cleanNoise(lines.map { it.trim() }.filter { it.isNotEmpty() })
    if (visible.isEmpty()) return null
    val merged = visible.joinToString(" ")
    if (successWords.none { merged.contains(it) }) return null
    if (notPayWords.any { merged.contains(it) }) return null
    val best = amountFromText(merged)
    if (best <= 0) return null
    return ScreenPay(best, merchant)
  }

  /**
   * 收款成功页解析（收款码 / 二维码收款 / 微信收款到账通知）。
   * 必须命中明确的收款词，同时排除待确认、支出成功、失败/退款以及好友转账页；
   * 收款方昵称尽量从页面文字里找，找不到为空串（商户收款码通常没有对方）。
   */
  fun parseIncome(lines: List<String>): ScreenPay? {
    val visible = cleanNoise(lines.map { it.trim() }.filter { it.isNotEmpty() })
    if (visible.isEmpty()) return null
    val merged = visible.joinToString(" ")
    if (incomeWords.none { merged.contains(it) }) return null
    if (incomeExcludeWords.any { merged.contains(it) }) return null
    val best = amountFromText(merged)
    if (best <= 0) return null
    return ScreenPay(best, "", extractPeer(visible))
  }

  /**
   * 从整段文字里提金额（分）：优先带 ¥/￥，其次「x 元」，都没有才退而认两位小数的裸数字。
   * 自动与手动识屏共用同一套提法。
   */
  fun amountFromText(merged: String): Int {
    var best = 0
    for (m in symbolRe.findAll(merged)) {
      val c = toCents(m.groupValues[1]) ?: continue
      if (c > best) best = c
    }
    for (m in yuanRe.findAll(merged)) {
      val c = toCents(m.groupValues[1]) ?: continue
      if (c > best) best = c
    }
    if (best == 0) {
      for (m in bareDecimalRe.findAll(merged)) {
        val c = toCents(m.groupValues[1]) ?: continue
        if (c > best) best = c
      }
    }
    return best
  }

  private fun toCents(raw: String): Int? {
    val parts = raw.split(".")
    val yuan = parts[0].toIntOrNull() ?: return null
    val fen = if (parts.size > 1) parts[1].padEnd(2, '0').take(2).toIntOrNull() ?: 0 else 0
    return yuan * 100 + fen
  }

  // ---- 从整段会话的 OCR 文字里找「转给谁 / 收款方」 ----

  private val notNameWords = setOf(
    "好友", "朋友", "他人", "自己", "零钱", "银行卡", "微信", "商家", "对方", "你", "我",
    "成功", "金额", "说明", "付款", "支付", "转账", "余额", "零钱通", "信用卡",
    // 「付款给个人」是转账金额页的固定标签，不是收款人名字
    "个人", "企业", "商户", "公司", "二维码", "手机号", "微信号", "昵称", "备注",
    // 手动识屏会对整页 OCR：状态/按钮文案不能当成人名
    "已", "将", "被", "向", "给", "收到", "转入", "转出", "收入", "支出", "完成", "详情",
    "查看", "账单", "记录", "时间", "状态", "待确认", "确认", "结果", "余额宝", "零钱",
    "昨天", "今天", "明天", "刚刚", "已经", "刚才", "当前",
  )
  /** 金额页「付款给 XX」、聊天/详情「转账给 XX」、收款页「XX 向你转账」、转账详情「XX已收款」等句式。 */
  private val peerPatterns = listOf(
    Regex("""转账给\s*([^\s，,。:：¥￥0-9]{1,12})"""),
    Regex("""(?:向|给)\s*([^\s，,。:：¥￥0-9]{1,12}?)\s*转账"""),
    Regex("""转账到\s*([^\s，,。:：¥￥0-9]{1,12})"""),
    Regex("""转给\s*([^\s，,。:：¥￥0-9]{1,12})"""),
    Regex("""(?:收款方|收款人|对方昵称|对方|付款给|付给|转账对象|转给谁|付款方|来自)\s*[:：]?\s*([^\s，,。:：¥￥0-9]{1,12})"""),
    Regex("""([^\s，,。:：¥￥0-9]{1,12}?)\s*(?:向你转账|向您转账|转给你|转账给你)"""),
    Regex("""([^\s，,。:：¥￥0-9]{1,12}?)\s*(?:已收款|已收钱)"""),
    Regex("""([^\s，,。:：¥￥0-9]{1,12}?)\s*(?:向你付款|向您付款)"""),
  )

  /**
   * 从一次转账流程里累计的所有 OCR 行中找对方昵称；找不到返回空串。
   * 真机样本（22:40）：金额页有「付款给个人」标签 + 昵称「李明航(**航)」，密码页「付款给李明航(**航)」，
   * 成功页「支付成功 / 李明航(**航) / 完成」。OCR 偶尔认错同形字（李→季），所以按出现次数投票；
   * 括号里的实名校验后缀「(**航)」去掉只留昵称。
   */
  fun extractPeer(allLines: List<String>): String {
    val votes = LinkedHashMap<String, Int>()
    fun offer(raw: String) {
      var name = raw.trim().trim(':', '：', '.', '。', '·', '-', '“', '”', '"')
      val paren = name.indexOfFirst { it == '(' || it == '（' }
      if (paren > 0) name = name.substring(0, paren).trim()
      if (isNameLike(name)) votes[name] = (votes[name] ?: 0) + 1
    }
    for ((idx, line) in allLines.withIndex()) {
      val t = line.trim()
      // 聊天里的转账卡片：上一行是「转账」，下一行是对方昵称
      if (t == "转账" || t == "微信转账") {
        val next = allLines.getOrNull(idx + 1)?.trim().orEmpty()
        if (isNameLike(next)) offer(next)
      }
      for (re in peerPatterns) for (m in re.findAll(t)) offer(m.groupValues[1])
      // 单独的「昵称(*航) / 昵称(**航)」实名校验样式
      val p = t.indexOfFirst { it == '(' || it == '（' }
      if (p in 1..12) {
        val tail = t.substring(p)
        if (tail.contains('*') && tail.length <= 10) offer(t.substring(0, p))
      }
    }
    return votes.maxByOrNull { it.value }?.key ?: ""
  }

  fun isNameLike(s: String): Boolean {
    if (s.length < 1 || s.length > 12) return false
    if (s in notNameWords) return false
    if (notNameWords.any { s.contains(it) }) return false
    if (s.any { it in "¥￥@#|/\\()（）[]【】<>《》" }) return false
    return s.any { it.code in 0x4E00..0x9FFF || it.isLetter() }
  }
}
