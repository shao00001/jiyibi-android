package com.jiyibi.app.ui

import com.jiyibi.app.ui.components.DsIconKind

enum class Tag { AUTO, MANUAL, PENDING }

/** 一笔钱的三种流向：花出去 / 收进来 / 钱包之间或转给别人。 */
enum class TxKind(val label: String) {
  EXPENSE("支出"),
  INCOME("收入"),
  TRANSFER("转账"),
}

/** 钱包类型决定它对应哪个支付渠道，也决定通知自动入账时落到哪个钱包。 */
enum class WalletKind(val label: String, val channel: String) {
  WECHAT("微信", "微信"),
  ALIPAY("支付宝", "支付宝"),
  BANK("银行卡", "银行卡"),
  CASH("现金", "现金"),
  OTHER("其他", "其他"),
}

data class Wallet(
  val id: String,
  val name: String,
  val kind: WalletKind = WalletKind.OTHER,
  /** 起始余额：第一次使用（或校准）时的余额，之后的每一笔都会自动增减。 */
  val initialCents: Int = 0,
) {
  val initial: String get() = name.trim().take(1).ifEmpty { "钱" }
}

enum class Tab(val label: String, val icon: DsIconKind) {
  Home("账本", DsIconKind.Book),
  Stats("统计", DsIconKind.Chart),
  Auto("自动", DsIconKind.Bolt),
  Guide("设置", DsIconKind.Shield),
}

data class Tx(
  val id: String,
  val merchant: String,
  val amountCents: Int,
  val category: String,
  val tag: Tag,
  val epochMillis: Long,
  /** 支付渠道（微信 / 支付宝 / 银行卡 / 现金 / 其他），由钱包类型得出。 */
  val channel: String = "微信",
  /** 钱包名称快照（旧数据迁移、展示兜底用，真实归属看 walletId）。 */
  val account: String = "微信零钱",
  val source: String = "通知监听",
  val confidence: Int = 92,
  val remark: String = "",
  val kind: TxKind = TxKind.EXPENSE,
  /** 支出/收入：钱进出的钱包；转账：转出的钱包。 */
  val walletId: String = "",
  /** 内部转账的转入钱包；为空表示对外转账（转给别人）。 */
  val toWalletId: String = "",
  /** 对外转账的对方名字，或收款时的对方名字。 */
  val peer: String = "",
  /** 收款方式 / 渠道细节：扫码收款 / 经营码 / 群收款 / 红包 / 赞赏码 / 转账 / 现金… */
  val channelDetail: String = "",
  /** 付款方 / 客户名（收款时记录对方名字，可空）。 */
  val payer: String = "",
  /** 订单金额（未扣手续费）；0 表示等于 [amountCents]。 */
  val grossCents: Int = 0,
  /** 手续费（到账净额 = 订单额 − 手续费）。 */
  val feeCents: Int = 0,
  /** 退款冲减的原收入 id；空表示不是退款行。 */
  val refundOf: String = "",
  /** 原收入已被累计退款金额。 */
  val refundedCents: Int = 0,
  /** 关联的客户档案 id。 */
  val customerId: String = "",
  /** 项目 / 服务名（选填）。 */
  val project: String = "",
  /** 核销的应收单 id（仅应收核销生成的收入有值）。 */
  val receivableId: String = "",
) {
  val initial: String
    get() = if (isInternalTransfer) "转" else merchant.trim().take(1).ifEmpty { "记" }

  val isInternalTransfer: Boolean get() = kind == TxKind.TRANSFER && toWalletId.isNotEmpty()
  val isExternalTransfer: Boolean get() = kind == TxKind.TRANSFER && toWalletId.isEmpty()

  /** 是否是退款冲减行（金额为负的收入行）。 */
  val isRefund: Boolean get() = kind == TxKind.INCOME && (refundOf.isNotEmpty() || amountCents < 0)

  /** 是否能把这个商户记成规则：必须有商户名，且不是「微信支付」这类渠道兜底名。 */
  val canRemember: Boolean get() = canRememberMerchant(merchant)

  /** 订单额：未记录时按到账金额算。 */
  val grossAmountCents: Int get() = if (grossCents > 0) grossCents else amountCents

  /** 是否计入「支出」：普通支出和转给别人的钱都算，钱包互转不算。 */
  val countsAsExpense: Boolean get() = kind == TxKind.EXPENSE || isExternalTransfer
  val countsAsIncome: Boolean get() = kind == TxKind.INCOME
}

/** 商户名能不能用作规则：非空，且不是「微信支付 / 支付宝支付」这类渠道兜底名。 */
fun canRememberMerchant(merchant: String): Boolean =
  merchant.isNotBlank() && !merchant.endsWith("支付")

data class Rule(
  val merchant: String,
  val category: String,
  val hits: Int = 0,
  val enabled: Boolean = true,
  /** true = 收入规则（对收入事件生效）；false = 支出规则。 */
  val income: Boolean = false,
) {
  val initial: String get() = merchant.trim().take(1).ifEmpty { "规" }
}

/** 客户 / 常客档案：收入里能拿到名字的人自动建档，也可以手动补充。 */
data class Customer(
  val id: String,
  val name: String,
  val note: String = "",
  val firstAt: Long = 0L,
  val lastAt: Long = 0L,
)

/** 应收 / 赊账单：待收 = 订单金额 − 已收金额。 */
data class Receivable(
  val id: String,
  val customerId: String = "",
  val customerName: String,
  val amountCents: Int,
  val paidCents: Int = 0,
  val createdAt: Long = System.currentTimeMillis(),
  val dueAt: Long = 0L,
  val note: String = "",
  val closed: Boolean = false,
) {
  val outstandingCents: Int get() = (amountCents - paidCents).coerceAtLeast(0)
  val initial: String get() = customerName.trim().take(1).ifEmpty { "应" }
}

/**
 * 存下一笔钱：账本翻面后的「存一笔」页面记录的攒钱进度。
 * 手动存下的只记在存钱罐里、不动钱包；定期存钱计划到点会真的从 [walletId] 钱包扣款（deducted），
 * 扣掉之后还能手动退回原钱包（returned）。
 */
data class Saving(
  val id: String,
  val amountCents: Int,
  /** 为了什么存的，比如「少喝一杯奶茶」；空着就显示「存下一笔」。 */
  val note: String = "",
  /** 从哪个钱包省下的；定期存钱时就是被扣款的那个钱包。 */
  val walletId: String = "",
  val epochMillis: Long = System.currentTimeMillis(),
  /** 是否真的从钱包里扣了钱：定期存钱自动扣款为 true，手动记的为 false。 */
  val deducted: Boolean = false,
  /** 是否来自定期存钱计划。 */
  val auto: Boolean = false,
  /** 定期计划当时的周期快照，比如「每月 1 日」「每 7 天」。 */
  val planLabel: String = "",
  /** 扣掉的钱是否已经手动退回原钱包。 */
  val returned: Boolean = false,
) {
  /** 真正留在存钱罐里的钱：已退回的不算。 */
  val activeCents: Int get() = if (returned) 0 else amountCents
  val initial: String get() = note.trim().take(1).ifEmpty { "存" }
}

/** 定期存钱的周期：每月固定日期 / 每 N 天。 */
enum class SaveCycle(val label: String) {
  MONTHLY_DAY("每月固定日"),
  INTERVAL_DAYS("每 N 天"),
}

/**
 * 某个钱包的定期存钱计划：到点自动从该钱包扣固定金额存入存钱罐，扣掉后可以手动退回。
 * 一个钱包最多一条计划，钱包删除时计划一并清掉。
 */
data class SavePlan(
  val walletId: String,
  /** 每次结算存入的固定金额（分）。 */
  val amountCents: Int,
  val cycle: SaveCycle = SaveCycle.MONTHLY_DAY,
  /** 每月几号结算（1..31，小月自动落到当月最后一天）。 */
  val monthDay: Int = 1,
  /** 每隔多少天结算一次（1..365），按上次结算日顺延。 */
  val intervalDays: Int = 30,
  /** 下次结算时间（毫秒时间戳，当天本地零点）。 */
  val nextEpochMillis: Long = 0L,
) {
  val cycleLabel: String
    get() = when (cycle) {
      SaveCycle.MONTHLY_DAY -> "每月 $monthDay 日"
      SaveCycle.INTERVAL_DAYS -> "每 $intervalDays 天"
    }
}

/** 自动续费的扣费周期：每周 / 每月 / 每季 / 每年。 */
enum class SubCycle(val label: String) {
  WEEKLY("每周"),
  MONTHLY("每月"),
  QUARTERLY("每季"),
  YEARLY("每年"),
}

/**
 * 用户自己添加的自动续费 / 会员订阅（视频会员、网盘、iCloud…）。
 * App 不会真的去扣款：只在扣费日从 [walletId] 自动记一笔支出（[category]），
 * 并提醒「这笔钱到期了」；若同钱包同金额的扣款已经被通知/手动记过，则不重复记。
 *
 * [anchorEpochMillis] 是用户选的扣费日锚点（本地零点），按月/季/年续费时日期天数锚定它，
 * 小月落到月末（31 日 → 2 月 28 日），下个月仍回到 31 日，不会越扣越早。
 * [nextEpochMillis] 是下一次还没记账的扣费日（本地零点）。
 */
data class Subscription(
  val id: String,
  val name: String,
  val amountCents: Int,
  val cycle: SubCycle = SubCycle.MONTHLY,
  val anchorEpochMillis: Long = System.currentTimeMillis(),
  val nextEpochMillis: Long = System.currentTimeMillis(),
  val walletId: String = "",
  val category: String = "其他",
  val note: String = "",
  val enabled: Boolean = true,
) {
  val initial: String get() = name.trim().take(1).ifEmpty { "续" }
}

/** 「记一笔」面板交出来的草稿，由 Ledger.addManual 统一落账。 */
data class ManualEntry(
  val kind: TxKind,
  val amountCents: Int,
  val merchant: String,
  val category: String,
  val walletId: String,
  val toWalletId: String = "",
  val peer: String = "",
  val remark: String = "",
)

/** Single source of truth for categories — used by the island, sheets and stats. */
object Categories {
  val all = listOf(
    "餐饮 · 食堂", "餐饮 · 外卖", "餐饮 · 饮品",
    "网购", "交通", "学习",
    "日用", "娱乐", "其他",
  )

  /** 转账的固定分类（不进入普通支出分类网格）。 */
  const val TRANSFER = "转账"

  /** 收入分类：既覆盖个人（生活费 / 工资 / 红包），也覆盖收款人（经营收款 / AA 代收 / 报销 等）。 */
  val income = listOf(
    "生活费", "工资", "兼职", "奖学金", "红包", "转账收入",
    "经营收款", "AA 代收", "报销", "退款", "利息", "其他",
  )

  fun short(category: String): String = category.substringBefore(" · ")

  fun guess(merchant: String): String {
    val m = merchant.trim()
    return when {
      m.isEmpty() -> "其他"
      m.contains("食堂") -> "餐饮 · 食堂"
      m.contains("外卖") || m.contains("美团") || m.contains("饿了么") -> "餐饮 · 外卖"
      m.contains("咖啡") || m.contains("奶茶") || m.contains("茶") || m.contains("蜜雪") || m.contains("瑞幸") -> "餐饮 · 饮品"
      m.contains("拼多多") || m.contains("淘宝") || m.contains("京东") || m.contains("天猫") -> "网购"
      m.contains("地铁") || m.contains("公交") || m.contains("滴滴") || m.contains("高德") -> "交通"
      m.contains("书") || m.contains("课") || m.contains("培训") || m.contains("学习") -> "学习"
      m.contains("超市") || m.contains("便利店") || m.contains("日用") -> "日用"
      m.contains("电影") || m.contains("游戏") || m.contains("娱乐") -> "娱乐"
      else -> "其他"
    }
  }
}

object PayChannels {
  val all = listOf("微信", "支付宝", "银行卡")

  fun account(channel: String): String = when (channel) {
    "微信" -> "微信零钱"
    "支付宝" -> "支付宝余额"
    "现金" -> "现金"
    else -> "银行卡"
  }

  fun kindOf(channel: String): WalletKind = when (channel) {
    "微信" -> WalletKind.WECHAT
    "支付宝" -> WalletKind.ALIPAY
    "银行卡" -> WalletKind.BANK
    "现金" -> WalletKind.CASH
    else -> WalletKind.OTHER
  }
}

/** 默认钱包：首次使用或迁移旧账本时补上，用户可以改名、校准余额或再加新的。 */
object DefaultWallets {
  const val WECHAT_ID = "w-wechat"
  const val ALIPAY_ID = "w-alipay"
  const val BANK_ID = "w-bank"
  const val CASH_ID = "w-cash"

  fun list(): List<Wallet> = listOf(
    Wallet(WECHAT_ID, "微信零钱", WalletKind.WECHAT, 0),
    Wallet(ALIPAY_ID, "支付宝余额", WalletKind.ALIPAY, 0),
    Wallet(BANK_ID, "银行卡", WalletKind.BANK, 0),
    Wallet(CASH_ID, "现金", WalletKind.CASH, 0),
  )
}
