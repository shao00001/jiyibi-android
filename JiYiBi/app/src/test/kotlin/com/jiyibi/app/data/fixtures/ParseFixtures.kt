package com.jiyibi.app.data.fixtures

import com.jiyibi.app.data.NotifyParser
import com.jiyibi.app.data.PayDirection

/**
 * 统一 fixture 回归集（纯 Kotlin，不依赖 android.jar / org.json / Context / SharedPreferences）。
 *
 * 证据等级：
 *  - [EvidenceLevel.REAL_DEVICE]：真机（小米 15，d83f0261）上实际出现过的通知 / OCR 文本，
 *    样本来自既有单测标注「真机 OCR 样本」的用例与 `.workbuddy/memory/` 记录；姓名已脱敏。
 *  - [EvidenceLevel.REFERENCE_UNTESTED]：来自 docs/通知抓取研究.md、docs/收款场景调研与改进.md 的
 *    社区记录 / 桌面研究「参考样本」，未在本真机上实测，不能算作已实测。
 *
 * 说明：真机 shared_prefs 目录下未发现 jiyibi_parse_log.xml（ParseLog 未持久化记录），
 * 因此「从真机 ParseLog 读样本」这一路为空，未纳入任何 fixture。
 *
 * 脱敏：所有姓名一律以「姓*名 / 张某 / 张三 / 王五」等形式出现，不保留真实完整姓名。
 */

/** 来源类型：通知类走 NotifyParser；页面类走 WeChatPayScreen / ManualPayScreen。 */
enum class SourceType {
  /** 微信通知（包名 com.tencent.mm） */
  NOTIFY_WECHAT,

  /** 支付宝通知（包名 com.eg.android.AlipayGphone） */
  NOTIFY_ALIPAY,

  /** 其它 App 通知（银行短信 / 云闪付 / 抖音等，白名单外） */
  NOTIFY_OTHER,

  /** 微信支付成功页（支出，无障碍读屏 / 端侧 OCR） */
  SCREEN_PAY_PAGE,

  /** 收款成功页（收款码 / 二维码收款到账，读屏 / OCR） */
  INCOME_PAGE,

  /** 手动识屏（通知栏磁贴截屏 OCR，补微信好友转账 / 收款结果页） */
  MANUAL_SCREEN,
}

/** 证据等级：真机实测 / 文档参考样本未实测。 */
enum class EvidenceLevel {
  REAL_DEVICE,
  REFERENCE_UNTESTED,
}

/**
 * 期望结果分类。
 *  - EXPENSE / INCOME / TRANSFER：解析出对应方向的事件；
 *  - REFUND：退款到账事件（方向仍为 INCOME，isRefund = true）；
 *  - IGNORE：解析出方向为 IGNORE 的噪声事件；
 *  - PENDING：待确认（收款方还没确认，解析返回 null，不记）；
 *  - NULL：无匹配 / 白名单外 / 页面被排除，解析返回 null。
 */
enum class Outcome {
  EXPENSE,
  INCOME,
  TRANSFER,
  REFUND,
  IGNORE,
  PENDING,
  NULL,
}

/** 已脱敏的解析输入。通知类填 pkg / title / text / bigText / subText / lines；页面类填 pageLines / pageMerchant。 */
data class FixtureInput(
  val pkg: String = "",
  val title: String = "",
  val text: String = "",
  val bigText: String = "",
  val subText: String = "",
  val lines: List<String> = emptyList(),
  val pageLines: List<String> = emptyList(),
  val pageMerchant: String = "",
)

/** 期望结果；字段为 null 表示不校验该字段（解析器允许为空串时也不强制）。 */
data class FixtureExpect(
  val outcome: Outcome,
  val amountCents: Int? = null,
  val direction: PayDirection? = null,
  val merchant: String? = null,
  val peer: String? = null,
  val incomeType: String? = null,
  val channelDetail: String? = null,
  val isRefund: Boolean? = null,
  val ignoreReason: String = "",
)

data class ParseFixture(
  val id: String,
  val scene: String,
  val source: SourceType,
  val evidence: EvidenceLevel,
  val input: FixtureInput,
  val expect: FixtureExpect,
  /** 现有解析器已知不满足、列入「待补规则」的缺口；汇总时按 xfail 单列，不导致整体失败。 */
  val knownGap: Boolean = false,
  val note: String = "",
)

private val WECHAT = NotifyParser.WECHAT
private val ALIPAY = NotifyParser.ALIPAY

/** 全部 fixture 回归样本。 */
val allFixtures: List<ParseFixture> = listOf(
  // ---------- 微信通知（NotifyParser，白名单 com.tencent.mm） ----------

  ParseFixture(
    id = "N01",
    scene = "微信支出通知（仅金额，无商户名）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "已支付 ¥13.10"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 1310, direction = PayDirection.EXPENSE, peer = ""),
    note = "docs/通知抓取研究.md §3 社区样本：微信通知基本不带商户名。",
  ),
  ParseFixture(
    id = "N02",
    scene = "微信转出转账通知（带对方昵称）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "你已成功向张三转账 ¥50.00"),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 5000, direction = PayDirection.TRANSFER, peer = "张三"),
  ),
  ParseFixture(
    id = "N03",
    scene = "微信转入转账通知（对方转给我）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "张三向你转账 ¥200.00"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 20000, direction = PayDirection.INCOME,
      peer = "张三", incomeType = "转账收入", channelDetail = "转账",
    ),
  ),
  ParseFixture(
    id = "N04",
    scene = "微信扫码收款通知（微信支付收款）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "微信支付收款 0.01元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 1, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "扫码收款",
    ),
  ),
  ParseFixture(
    id = "N05",
    scene = "转账到账通知（带「已到账」，不算噪声）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "张三向你转账 ¥200.00 已到账"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 20000, direction = PayDirection.INCOME,
      peer = "张三", incomeType = "转账收入", channelDetail = "转账",
    ),
  ),
  ParseFixture(
    id = "N06",
    scene = "微信经营收款到账通知（经营码）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "经营收款到账 100.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 10000, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "经营码",
    ),
  ),
  ParseFixture(
    id = "N07",
    scene = "微信红包收入通知",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信红包", text = "微信红包 8.88元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 888, direction = PayDirection.INCOME,
      incomeType = "红包", channelDetail = "红包",
    ),
    knownGap = true,
    note = "已知缺口：纯红包文案不含「收款」词，通知路径会落到 IGNORE；收入类型推断分支已覆盖，但 parse 入口未放行。",
  ),
  ParseFixture(
    id = "N08",
    scene = "微信群收款到账（AA 代收）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "群收款到账 30.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 3000, direction = PayDirection.INCOME,
      incomeType = "AA 代收", channelDetail = "群收款",
    ),
  ),
  ParseFixture(
    id = "N09",
    scene = "AA 收款通知",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "AA收款 20.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 2000, direction = PayDirection.INCOME,
      incomeType = "AA 代收", channelDetail = "群收款",
    ),
  ),
  ParseFixture(
    id = "N10",
    scene = "经营账户结算通知（经营码 / 次日到账语境）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "经营账户到账 50.00元 已结算"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 5000, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "经营码",
    ),
    note = "docs/收款场景调研与改进.md §4.3.1 商户版参考样本（待真机确认）；订单额 / 手续费三值拆分未做（P1 缺口）。",
  ),
  ParseFixture(
    id = "N11",
    scene = "收款到账通知（收款码 / 扫码收款）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "收款到账 100.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 10000, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "扫码收款",
    ),
  ),
  ParseFixture(
    id = "N12",
    scene = "合并折叠通知（[4条] 聚合标题正文）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "[4条]微信支付：已支付 ¥21.12"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 2112, direction = PayDirection.EXPENSE, peer = ""),
    note = "docs/通知抓取研究.md §3 合并态样本。",
  ),
  ParseFixture(
    id = "N13",
    scene = "微信退款到账通知",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "已退款 ¥13.10"),
    expect = FixtureExpect(
      Outcome.REFUND, amountCents = 1310, direction = PayDirection.INCOME,
      incomeType = "退款", channelDetail = "退款", isRefund = true,
    ),
  ),
  ParseFixture(
    id = "N14",
    scene = "营销话术里的「退款」不算退款事件",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "本店支持7天无理由退款 ¥0.01"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "退款营销话术（refundNoise 命中）"),
  ),
  ParseFixture(
    id = "N15",
    scene = "零钱提现（普通提现，不算收入）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "零钱提现 100.00元 已到账"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "条件噪声：提现且无经营 / 商户 / 收款语境"),
  ),
  ParseFixture(
    id = "N16",
    scene = "余额宝 / 理财搬运噪声",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "余额宝收益 10.00元"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "硬噪声：理财搬运"),
  ),
  ParseFixture(
    id = "N17",
    scene = "待支付订单噪声",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "您有一笔待支付的订单 ¥29.90"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "硬噪声：未完成交易"),
  ),
  ParseFixture(
    id = "N18",
    scene = "支付失败噪声",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "支付失败 ¥10.00"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "硬噪声：交易失败"),
  ),
  ParseFixture(
    id = "N19",
    scene = "已取消交易噪声",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信支付", text = "已取消 ¥5.00"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "硬噪声：已取消"),
  ),
  ParseFixture(
    id = "N20",
    scene = "待接收的转账通知（无金额，不记）",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信", text = "[转账] 你有一笔待接收的转账，将于2小时后过期"),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "无金额 token，解析返回 null"),
  ),

  // ---------- 支付宝通知（NotifyParser，白名单 com.eg.android.AlipayGphone） ----------

  ParseFixture(
    id = "A01",
    scene = "支付宝支出通知（带商户名）",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "你有一笔 32.00 元的支出，牛肉面馆"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 3200, direction = PayDirection.EXPENSE, merchant = "牛肉面馆"),
  ),
  ParseFixture(
    id = "A02",
    scene = "支付宝扫码向你付款（收款）",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "扫码向你付款 12.50元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 1250, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "扫码收款",
    ),
  ),
  ParseFixture(
    id = "A03",
    scene = "支付宝付款成功通知（无商户名）",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "支付宝", text = "付款成功 ¥9.90"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 990, direction = PayDirection.EXPENSE),
    note = "docs/通知抓取研究.md §3 社区样本。",
  ),
  ParseFixture(
    id = "A04",
    scene = "支付宝成功收款通知",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "成功收款 20.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 2000, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "扫码收款",
    ),
  ),
  ParseFixture(
    id = "A05",
    scene = "报销到账通知",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "报销到账 120.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 12000, direction = PayDirection.INCOME,
      incomeType = "报销", channelDetail = "收款",
    ),
    knownGap = true,
    note = "已知缺口：文案不含「收款 / 转账 / 付款」词，parse 入口未放行，会落到 IGNORE；收入类型推断分支已覆盖。",
  ),
  ParseFixture(
    id = "A06",
    scene = "代发工资到账通知",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "代发工资 8000.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 800000, direction = PayDirection.INCOME,
      incomeType = "工资", channelDetail = "收款",
    ),
    knownGap = true,
    note = "已知缺口：文案不含「收款 / 转账 / 付款」词，parse 入口未放行，会落到 IGNORE；收入类型推断分支已覆盖。",
  ),
  ParseFixture(
    id = "A07",
    scene = "商户收款到账通知（经营码）",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "支付宝", text = "商户收款到账 50.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 5000, direction = PayDirection.INCOME,
      incomeType = "经营收款", channelDetail = "经营码",
    ),
  ),
  ParseFixture(
    id = "A08",
    scene = "赞赏码收款通知",
    source = SourceType.NOTIFY_WECHAT,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = WECHAT, title = "微信收款助手", text = "赞赏码收款 5.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 500, direction = PayDirection.INCOME,
      incomeType = "红包", channelDetail = "赞赏码",
    ),
  ),
  ParseFixture(
    id = "A09",
    scene = "收到一笔转账通知（无对方名）",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "收到一笔 10.00元"),
    expect = FixtureExpect(
      Outcome.INCOME, amountCents = 1000, direction = PayDirection.INCOME,
      incomeType = "转账收入", channelDetail = "收款",
    ),
  ),
  ParseFixture(
    id = "A10",
    scene = "支付宝退款到账通知",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "退款 12.50 元 已退回余额"),
    expect = FixtureExpect(
      Outcome.REFUND, amountCents = 1250, direction = PayDirection.INCOME, isRefund = true,
      incomeType = "退款", channelDetail = "退款",
    ),
  ),
  ParseFixture(
    id = "A11",
    scene = "支出通知夹带积分营销尾巴",
    source = SourceType.NOTIFY_ALIPAY,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = ALIPAY, title = "交易提醒", text = "你有一笔6.98元的支出，点击领取10个支付宝积分"),
    expect = FixtureExpect(Outcome.IGNORE, direction = PayDirection.IGNORE, ignoreReason = "硬噪声：积分 / 营销"),
  ),

  // ---------- 白名单外通知 ----------

  ParseFixture(
    id = "O01",
    scene = "银行短信入账通知（白名单外包名）",
    source = SourceType.NOTIFY_OTHER,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pkg = "com.android.mms", title = "银行短信", text = "您尾号1234账户入账 ¥100.00"),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "包名不在微信 / 支付宝白名单，解析返回 null"),
    note = "覆盖矩阵第三档：银行卡 / 银行短信通道当前不监听。",
  ),

  // ---------- 微信支付成功页（支出，WeChatPayScreen.parse） ----------

  ParseFixture(
    id = "P01",
    scene = "拼多多微信收银台 OCR 成功页（¥2.97，真机）",
    source = SourceType.SCREEN_PAY_PAGE,
    evidence = EvidenceLevel.REAL_DEVICE,
    input = FixtureInput(pageLines = listOf("支付成功", "拼多多", "2.97", "返回商家"), pageMerchant = "拼多多"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 297, merchant = "拼多多"),
    note = "真机 2027-01-01 22:13，OCR「支付成功 | 拼多多 | 2.97 | 返回商家」；微信全程未发系统通知，靠无障碍截屏 + ML Kit OCR。",
  ),
  ParseFixture(
    id = "P02",
    scene = "拼多多微信收银台 OCR 成功页（¥8.00，真机；¥ 被 OCR 认成 *）",
    source = SourceType.SCREEN_PAY_PAGE,
    evidence = EvidenceLevel.REAL_DEVICE,
    input = FixtureInput(pageLines = listOf("支付成功", "拼多多", "*8.00", "返回商家"), pageMerchant = "拼多多"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 800, merchant = "拼多多"),
    note = "真机 2027-01-01 22:08，OCR「支付成功 | 拼多多 | *8.00 | 返回商家」；裸小数兜底正则识别金额。",
  ),
  ParseFixture(
    id = "P03",
    scene = "微信收银台支出成功页（标准文案）",
    source = SourceType.SCREEN_PAY_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("支付成功", "¥13.10", "完成"), pageMerchant = "拼多多"),
    expect = FixtureExpect(Outcome.EXPENSE, amountCents = 1310, merchant = "拼多多"),
  ),
  ParseFixture(
    id = "P04",
    scene = "收款成功页不能被支出规则误吃",
    source = SourceType.SCREEN_PAY_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("收款成功", "¥13.10", "已存入零钱")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "含收款词，支出规则排除"),
  ),

  // ---------- 收款成功页（WeChatPayScreen.parseIncome） ----------

  ParseFixture(
    id = "I01",
    scene = "收款码收款成功页（无对方昵称）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("收款成功", "¥13.10", "已存入零钱")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1310, peer = ""),
  ),
  ParseFixture(
    id = "I02",
    scene = "好友转账收款页（带对方昵称）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("已收款", "¥0.01", "来自 李*航", "收款到账")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1, peer = "李*航"),
    note = "收款方「确认收款」流程真机尚未抓样，按参考样本标注。",
  ),
  ParseFixture(
    id = "I03",
    scene = "「向你付款」句式收款页",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("二维码收款", "张三向你付款 ¥12.50", "已存入零钱")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1250, peer = "张三"),
  ),
  ParseFixture(
    id = "I04",
    scene = "收款方待确认收款页（钱未到账，不记）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("待你确认收款", "¥0.01", "确认收款")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "待确认收款页：钱未到账，排除词命中，解析返回 null（不记）"),
  ),
  ParseFixture(
    id = "I05",
    scene = "支出成功页不能被收款规则误吃",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("支付成功", "¥13.10", "完成")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "含支出成功词，收款规则排除"),
  ),
  ParseFixture(
    id = "I06",
    scene = "收款失败 / 已退还页",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("收款失败", "¥13.10", "已退还")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "失败 / 退还页，排除词命中"),
  ),
  ParseFixture(
    id = "I07",
    scene = "已收款但附带退款页",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("已收款", "¥13.10", "已退款")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "退款词，收款规则排除"),
  ),
  ParseFixture(
    id = "I08",
    scene = "交易关闭收款页",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("收款成功", "¥13.10", "交易关闭")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "交易关闭，排除词命中"),
  ),
  ParseFixture(
    id = "I09",
    scene = "好友转账页（含「转账」，交其它路径）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("转账", "李*航", "¥0.01", "已收款")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "含转账词，收款页规则排除"),
  ),
  ParseFixture(
    id = "I10",
    scene = "状态栏网速 / 时间混入 OCR 行（金额不带偏）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("14:19", "5G", "1.23", "KB/s", "收款成功", "¥13.10", "已存入零钱")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1310),
  ),
  ParseFixture(
    id = "I11",
    scene = "已收钱收款页（无对方昵称）",
    source = SourceType.INCOME_PAGE,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("已收钱", "¥8.80")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 880, peer = ""),
  ),

  // ---------- 手动识屏（ManualPayScreen.parse） ----------

  ParseFixture(
    id = "M01",
    scene = "好友转账成功页（支付成功 + 实名校验昵称，真机）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REAL_DEVICE,
    input = FixtureInput(pageLines = listOf("支付成功", "李*航(**航)", "0.01", "完成")),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 1, peer = "李*航"),
    note = "真机 2027-01-01 22:40 微信好友转账成功页；OCR 偶把姓认错，按会话出现次数投票取昵称。",
  ),
  ParseFixture(
    id = "M02",
    scene = "转账成功显式文案（转给对方）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("转账成功", "转给 张三", "¥50.00")),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 5000, peer = "张三"),
  ),
  ParseFixture(
    id = "M03",
    scene = "付款方等待对方确认收款（钱已扣，记转账）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("等待对方确认收款", "转账给 李*航", "¥0.01")),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 1, peer = "李*航"),
  ),
  ParseFixture(
    id = "M04",
    scene = "付款方转账详情页（对方已收款，真机）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REAL_DEVICE,
    input = FixtureInput(
      pageLines = listOf(
        "く", "14:41", "转账时间", "收款时间", "微信", "¥0.10 144 4",
        "李*航已收款", "0.10", "2027年01月01日22:25:42", "2027年01月01日22:25:52", "账单详情",
      ),
    ),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 10, peer = "李*航"),
    note = "真机 2027-01-02 14:41 付款方详情页；「名字+已收款」表示对方收下，对付款方是转出。",
  ),
  ParseFixture(
    id = "M05",
    scene = "付款方聊天转账卡片（已被接收，真机）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REAL_DEVICE,
    input = FixtureInput(
      pageLines = listOf("14:41", "转账", "转账", "李*航", "0.10", "已被接收", "¥0.10", "昨天 22:25", "已收款"),
    ),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 10, peer = "李*航"),
    note = "真机 2027-01-02 14:41 聊天卡片；已被接收 = 对方收下，判转出。",
  ),
  ParseFixture(
    id = "M06",
    scene = "付款方详情页「对方已收钱」",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("当前状态", "对方已收钱", "转账说明", "转账时间", "¥30.00", "收款时间")),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 3000, peer = ""),
  ),
  ParseFixture(
    id = "M07",
    scene = "收款方待确认收款页（不记）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("李*航", "¥0.01", "待你确认收款", "确认收款")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "收款方待确认收款页：解析返回 null（不记）"),
  ),
  ParseFixture(
    id = "M08",
    scene = "收款方已存入零钱（带对方昵称）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("已收款", "¥0.01", "来自 李*航", "已存入零钱")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1, peer = "李*航"),
  ),
  ParseFixture(
    id = "M09",
    scene = "普通支出成功页（无昵称无转账语境，交自动路径）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("14:19", "5G", "支付成功", "¥13.10", "完成")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "普通支出页，手动磁贴不接手"),
  ),
  ParseFixture(
    id = "M10",
    scene = "收款码收款成功页（无对方昵称，记收入）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("收款成功", "¥13.10", "已存入零钱")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 1310, peer = ""),
  ),
  ParseFixture(
    id = "M11",
    scene = "已收钱收款页（无对方昵称）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("14:19", "5G", "已收钱", "¥8.80")),
    expect = FixtureExpect(Outcome.INCOME, amountCents = 880, peer = ""),
  ),
  ParseFixture(
    id = "M12",
    scene = "支付失败页",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("支付失败", "¥10.00")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "失败页，badWords 命中"),
  ),
  ParseFixture(
    id = "M13",
    scene = "支付密码页（FLAG_SECURE，非结果页）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("请输入密码", "¥10.00")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "密码页，badWords 命中"),
  ),
  ParseFixture(
    id = "M14",
    scene = "聊天页（无交易结论，不记）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("和 李*航 的聊天", "¥0.01", "转账")),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "无结果页信号，返回 null"),
  ),
  ParseFixture(
    id = "M15",
    scene = "空页面文本",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = emptyList()),
    expect = FixtureExpect(Outcome.NULL, ignoreReason = "无可见文本"),
  ),
  ParseFixture(
    id = "M16",
    scene = "状态栏网速混入 OCR 行（转账金额不带偏）",
    source = SourceType.MANUAL_SCREEN,
    evidence = EvidenceLevel.REFERENCE_UNTESTED,
    input = FixtureInput(pageLines = listOf("14:19", "5G", "23.4", "KB/s", "转账成功", "¥13.10")),
    expect = FixtureExpect(Outcome.TRANSFER, amountCents = 1310),
  ),
)
