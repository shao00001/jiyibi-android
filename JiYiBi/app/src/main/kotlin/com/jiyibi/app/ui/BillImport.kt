package com.jiyibi.app.ui

import com.jiyibi.app.data.BillDirection
import com.jiyibi.app.data.BillFile
import com.jiyibi.app.data.BillRecord
import com.jiyibi.app.data.BillSource
import kotlin.math.abs

/** 一次账单导入的预演结果：先给用户看清楚，再决定是否真的写进账本。 */
data class BillImportPlan(
  val source: BillSource,
  /** 账单总行数（有效行 + 看似数据但读不出来的行）。 */
  val total: Int,
  /** 将要写入账本的交易（已按时间倒序）。 */
  val toAdd: List<Tx>,
  /** 与现有账本或文件内重复、被跳过的笔数。 */
  val duplicates: Int,
  /** 提现/充值/关闭/全额退款/不计收支等被忽略的行数。 */
  val ignored: Int,
) {
  val importable: Int get() = toAdd.size
}

data class BillImportResult(
  val imported: Int,
  val duplicates: Int,
  val ignored: Int,
)

/**
 * 把官方账单里的交易行翻译成账本里的 Tx：
 * - 微信 / 支付宝的消费 → 支出（按商户猜分类）；
 * - 转账 → 对外转账（转给别人）；红包、群收款、经营收款、退还等 → 对应收入分类；
 * - 提现、充值、信用卡还款、关闭/全额退款、不计收支 → 忽略；
 * - 支付宝「成功退款（元）」会从支出金额里抵扣。
 *
 * 纯函数，不碰 Android 和 Ledger 的状态，方便单测。
 */
object BillMapper {

  fun plan(file: BillFile, wallets: List<Wallet>, existing: List<Tx>): BillImportPlan {
    // 已入账交易按（方向, 金额）分桶，几千条导入时不用每次都全表扫。
    val buckets = HashMap<Int, ArrayList<Tx>>()
    fun bucketKey(kind: TxKind, amountCents: Int): Int = kind.ordinal * 1_000_000_007 + amountCents
    for (t in existing) {
      buckets.getOrPut(bucketKey(t.kind, t.amountCents)) { ArrayList() }.add(t)
    }

    val added = ArrayList<Tx>()
    val seenIds = HashSet<String>()
    var dup = 0
    var ignored = file.invalidRows

    for (rec in file.records) {
      val tx = toTx(rec, file.source, wallets)
      if (tx == null) {
        ignored++
        continue
      }
      if (!seenIds.add(tx.id)) {
        dup++
        continue
      }
      val bucket = buckets[bucketKey(tx.kind, tx.amountCents)]
      if (bucket != null && bucket.any { nearMatch(tx, it) }) {
        dup++
        continue
      }
      added.add(tx)
      if (bucket != null) bucket.add(tx) else buckets[bucketKey(tx.kind, tx.amountCents)] = arrayListOf(tx)
    }
    added.sortByDescending { it.epochMillis }
    return BillImportPlan(file.source, file.totalRows, added, dup, ignored)
  }

  /** 把一条账单记录翻译成账本记账；返回 null 表示这条应忽略。 */
  fun toTx(rec: BillRecord, source: BillSource, wallets: List<Wallet>): Tx? {
    if (rec.direction == BillDirection.NEUTRAL) return null
    if (rec.amountCents <= 0) return null
    return if (source == BillSource.WECHAT) wechat(rec, wallets) else alipay(rec, wallets)
  }

  // ---------- 微信 ----------

  private fun wechat(rec: BillRecord, wallets: List<Wallet>): Tx? {
    val type = rec.tradeType
    val status = rec.status
    val d = rec.direction

    // 退款完成 / 关闭 / 失败的交易不算花钱。
    if (status.contains("已全额退款") || status.contains("交易关闭") || status.contains("已取消") ||
      status.contains("支付失败") || status.contains("已过期") || status.contains("未支付")
    ) return null

    // 零钱内部流转不算收入也不支出；零钱通收益算利息收入。
    if (type.contains("提现") || type.contains("充值") || type.contains("信用卡还款")) return null
    if (type.contains("零钱通") || type.contains("理财通")) {
      if (!(d == BillDirection.INCOME && type.contains("收益"))) return null
    }

    val wallet = walletFor(rec, BillSource.WECHAT, wallets)
    val base = baseFields(rec, wallet, "微信账单导入")

    if (d == BillDirection.INCOME) {
      val category = when {
        type.contains("红包") || rec.product.contains("红包") -> "红包"
        type.contains("退款") -> "退款"
        type.contains("工资") || type.contains("薪资") || rec.product.contains("工资") -> "工资"
        type.contains("群收款") || type.contains("AA") -> "AA 代收"
        type.contains("转账") -> "转账收入"
        type.contains("经营") || type.contains("收款") || type.contains("二维码") -> "经营收款"
        type.contains("收益") || type.contains("利息") || type.contains("零钱通") || type.contains("理财通") -> "利息"
        else -> "其他"
      }
      val name = rec.counterparty.ifBlank {
        when (category) {
          "经营收款" -> "微信经营收款"
          "红包" -> "微信红包"
          "退款" -> "微信退款"
          "利息" -> "零钱通收益"
          else -> "微信收款"
        }
      }
      return base.copy(
        merchant = name,
        category = category,
        kind = TxKind.INCOME,
        peer = rec.counterparty,
        channelDetail = when (category) {
          "经营收款" -> "扫码收款"
          "转账收入" -> "转账"
          "红包" -> "红包"
          "AA 代收" -> "群收款"
          else -> ""
        },
        remark = remarkOf(rec, name),
      )
    }

    if (type.contains("转账")) {
      val person = rec.counterparty.ifBlank { "对方" }
      return base.copy(
        merchant = "转给 $person",
        category = Categories.TRANSFER,
        kind = TxKind.TRANSFER,
        peer = person,
        remark = remarkOf(rec, ""),
      )
    }

    val name = rec.counterparty.ifBlank { type.ifBlank { "微信消费" } }
    val guess = if (type.contains("红包")) "其他" else Categories.guess("$name ${rec.product}")
    return base.copy(
      merchant = name,
      category = guess,
      kind = TxKind.EXPENSE,
      remark = remarkOf(rec, name),
    )
  }

  // ---------- 支付宝 ----------

  private fun alipay(rec: BillRecord, wallets: List<Wallet>): Tx? {
    val type = rec.tradeType
    val status = rec.status
    val d = rec.direction

    if (status.contains("交易关闭") || status.contains("等待付款") || status.contains("已取消") ||
      status.contains("失败") || status.contains("未付款")
    ) return null
    if (type.contains("提现") || type.contains("充值") || type.contains("还款")) return null

    // 成功退款金额直接从支出里抵扣；全额退款整笔忽略。
    var cents = rec.amountCents
    if (rec.refundCents > 0) {
      if (rec.refundCents >= cents) return null
      cents -= rec.refundCents
    }

    val wallet = walletFor(rec, BillSource.ALIPAY, wallets)
    val base = baseFields(rec, wallet, "支付宝账单导入").copy(amountCents = cents)

    val isRedPacket = rec.product.contains("红包")
    val isTransfer = !isRedPacket && (type.contains("转账") || rec.product.contains("转账"))

    if (d == BillDirection.INCOME) {
      val category = when {
        isRedPacket -> "红包"
        type.contains("退款") || rec.product.contains("退款") -> "退款"
        isTransfer -> "转账收入"
        type.contains("经营") || rec.product.contains("收款") || rec.product.contains("经营") -> "经营收款"
        type.contains("工资") || rec.product.contains("工资") -> "工资"
        type.contains("投资理财") || type.contains("余额宝") || rec.product.contains("收益") ||
          rec.product.contains("利息") -> "利息"
        rec.product.contains("报销") || type.contains("报销") -> "报销"
        else -> "其他"
      }
      val name = rec.counterparty.ifBlank {
        when (category) {
          "经营收款" -> "支付宝经营收款"
          "红包" -> "支付宝红包"
          "退款" -> "支付宝退款"
          "利息" -> "余额宝收益"
          else -> "支付宝收款"
        }
      }
      return base.copy(
        merchant = name,
        category = category,
        kind = TxKind.INCOME,
        peer = rec.counterparty,
        channelDetail = when (category) {
          "经营收款" -> "扫码收款"
          "转账收入" -> "转账"
          "红包" -> "红包"
          else -> ""
        },
        remark = remarkOf(rec, name),
      )
    }

    if (isTransfer) {
      val person = rec.counterparty.ifBlank { "对方" }
      return base.copy(
        merchant = "转给 $person",
        category = Categories.TRANSFER,
        kind = TxKind.TRANSFER,
        peer = person,
        remark = remarkOf(rec, ""),
      )
    }

    val name = rec.counterparty.ifBlank { rec.product.ifBlank { type.ifBlank { "支付宝消费" } } }
    val category = if (isRedPacket) "其他" else alipayExpenseCategory(type, name, rec.product)
    return base.copy(
      merchant = name,
      category = category,
      kind = TxKind.EXPENSE,
      remark = remarkOf(rec, name),
    )
  }

  // ---------- 公共 ----------

  private fun baseFields(rec: BillRecord, wallet: Wallet, source: String): Tx = Tx(
    id = txId(rec.source, rec),
    merchant = "",
    amountCents = rec.amountCents,
    category = "其他",
    tag = Tag.MANUAL,
    epochMillis = rec.epochMillis,
    channel = wallet.kind.channel,
    account = wallet.name,
    source = source,
    confidence = 100,
    remark = "",
    kind = TxKind.EXPENSE,
    walletId = wallet.id,
  )

  /**
   * 稳定的导入 id：同一笔交易（订单号 + 时间 + 金额）每次导出、每次导入都得到同一个 id，
   * 用来挡住「同一份账单导两遍」。没有订单号时退化为时间 + 金额。
   */
  private fun txId(source: BillSource, rec: BillRecord): String {
    val prefix = if (source == BillSource.WECHAT) "wx" else "ali"
    val key = if (rec.orderNo.isNotBlank()) {
      "${rec.orderNo}-${rec.epochMillis}-${rec.amountCents}"
    } else {
      "${rec.epochMillis}-${rec.amountCents}-${rec.counterparty.hashCode()}"
    }
    return "$prefix-bill-$key"
  }

  /**
   * 账单里的钱包归属：
   * - 支付方式是银行卡 / 储蓄卡 / 信用卡 → 银行卡钱包（优先名称里含这家银行的）；
   * - 交易类型或支付方式带「经营」→ 银行钱包 / 名称含「经营」的钱包（经营码收款进银行卡）；
   * - 其余落到账单来源渠道对应的钱包。
   */
  private fun walletFor(rec: BillRecord, source: BillSource, wallets: List<Wallet>): Wallet {
    val kind = if (source == BillSource.WECHAT) WalletKind.WECHAT else WalletKind.ALIPAY
    val pm = rec.payMethod

    val business = rec.tradeType.contains("经营") || rec.tradeType.contains("商户收款") || pm.contains("经营")
    if (business) {
      wallets.firstOrNull { it.kind == WalletKind.BANK }?.let { return it }
      wallets.firstOrNull { it.name.contains("经营") }?.let { return it }
    }
    if (pm.contains("银行") || pm.contains("储蓄卡") || pm.contains("信用卡")) {
      val bankName = BANK_RE.find(pm)?.groupValues?.getOrNull(1)
      if (bankName != null && bankName.length >= 2) {
        val hint = bankName.take(2)
        wallets.firstOrNull { it.kind == WalletKind.BANK && it.name.contains(hint) }?.let { return it }
      }
      wallets.firstOrNull { it.kind == WalletKind.BANK }?.let { return it }
    }
    return wallets.firstOrNull { it.kind == kind }
      ?: wallets.firstOrNull()
      ?: Wallet(DefaultWallets.WECHAT_ID, "微信零钱", WalletKind.WECHAT)
  }

  private val BANK_RE = Regex("([\\u4e00-\\u9fa5]{2,10}?银行)")

  private fun alipayExpenseCategory(type: String, name: String, product: String): String {
    val g = Categories.guess("$name $product")
    if (g != "其他") return g
    return when {
      type.contains("餐饮") -> "餐饮 · 外卖"
      type.contains("交通") || type.contains("爱车") || type.contains("出行") -> "交通"
      type.contains("教育") || type.contains("培训") || type.contains("学习") -> "学习"
      type.contains("日用") || type.contains("家居") || type.contains("百货") -> "日用"
      type.contains("服饰") || type.contains("数码") || type.contains("电器") ||
        type.contains("购物") || type.contains("电商") -> "网购"
      type.contains("文化") || type.contains("休闲") || type.contains("运动") ||
        type.contains("娱乐") || type.contains("旅游") || type.contains("酒店") -> "娱乐"
      else -> "其他"
    }
  }

  private fun remarkOf(rec: BillRecord, merchant: String): String {
    val p = rec.product.trim().trim('/')
    val n = rec.note.trim().trim('/')
    val parts = listOf(p, n).filter { it.isNotEmpty() && it != merchant && it != "/" }
    return parts.distinct().joinToString(" · ").take(60)
  }

  /**
   * 是否算同一笔：
   * - 商户名相似（相同或互相包含）→ 2 分钟内同方向同金额视为重复（自动入账与账单时间可能有误差）；
   * - 商户名对不上 → 只认 30 秒内同方向同金额，避免误伤同一分钟内的两笔同价消费。
   */
  private fun nearMatch(a: Tx, b: Tx): Boolean {
    if (a.kind != b.kind || a.amountCents != b.amountCents) return false
    val diff = abs(a.epochMillis - b.epochMillis)
    if (diff > 120_000L) return false
    return if (nameSimilar(a.merchant, b.merchant)) diff <= 120_000L else diff <= 30_000L
  }

  private fun nameSimilar(a: String, b: String): Boolean {
    val x = a.trim()
    val y = b.trim()
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || x.contains(y) || y.contains(x)
  }
}
