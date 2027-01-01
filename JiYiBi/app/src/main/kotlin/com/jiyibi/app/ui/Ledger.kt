package com.jiyibi.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jiyibi.app.data.PayDirection
import com.jiyibi.app.data.PayEvent
import com.jiyibi.app.service.PlanAlarm
import com.jiyibi.app.service.PlanNotifier
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

// ---------- date & text helpers shared across screens ----------

fun epochAt(daysAgo: Int, hour: Int, minute: Int): Long =
  LocalDate.now().minusDays(daysAgo.toLong())
    .atTime(hour, minute)
    .atZone(ZoneId.systemDefault())
    .toInstant()
    .toEpochMilli()

fun localDate(epoch: Long): LocalDate =
  Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

fun formatClock(epoch: Long): String {
  val t = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
  return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
}

fun weekdayName(date: LocalDate): String = when (date.dayOfWeek) {
  DayOfWeek.MONDAY -> "周一"
  DayOfWeek.TUESDAY -> "周二"
  DayOfWeek.WEDNESDAY -> "周三"
  DayOfWeek.THURSDAY -> "周四"
  DayOfWeek.FRIDAY -> "周五"
  DayOfWeek.SATURDAY -> "周六"
  else -> "周日"
}

fun weekdayShort(date: LocalDate): String = when (date.dayOfWeek) {
  DayOfWeek.MONDAY -> "一"
  DayOfWeek.TUESDAY -> "二"
  DayOfWeek.WEDNESDAY -> "三"
  DayOfWeek.THURSDAY -> "四"
  DayOfWeek.FRIDAY -> "五"
  DayOfWeek.SATURDAY -> "六"
  else -> "日"
}

/** 今天 / 昨天 / 1 月 1 日 */
fun dayLabel(date: LocalDate): String {
  val today = LocalDate.now()
  return when (date) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    else -> "${date.monthValue} 月 ${date.dayOfMonth} 日"
  }
}

fun dayLabel(epoch: Long): String = dayLabel(localDate(epoch))

/** 1 月 1 日 周五 */
fun dateFullLabel(epoch: Long): String {
  val d = localDate(epoch)
  return "${d.monthValue} 月 ${d.dayOfMonth} 日 ${weekdayName(d)}"
}

/**
 * 定期存钱的下一次结算时间（严格晚于 [from]）。
 * - 每月固定日：落在当天本地零点；当月还没到（或正好是今天但已经过了零点）就排当月，否则排下月；小月自动落到月底。
 * - 每 N 天：从 [from] 这一刻起加 N 天（保持同一时刻），设置后满 N 天才会第一次到点，深夜设置也不会隔一小时就扣。
 */
fun nextPlanEpoch(plan: SavePlan, from: Long = System.currentTimeMillis()): Long {
  val zone = ZoneId.systemDefault()
  val base = Instant.ofEpochMilli(from).atZone(zone)
  return when (plan.cycle) {
    SaveCycle.MONTHLY_DAY -> {
      fun at(ym: YearMonth): Long {
        val day = minOf(plan.monthDay.coerceAtLeast(1), ym.lengthOfMonth())
        return ym.atDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
      }
      var ym = YearMonth.from(base)
      var c = at(ym)
      while (c <= from) {
        ym = ym.plusMonths(1)
        c = at(ym)
      }
      c
    }
    SaveCycle.INTERVAL_DAYS -> {
      base.plusDays(plan.intervalDays.coerceAtLeast(1).toLong()).toInstant().toEpochMilli()
    }
  }
}

/**
 * 已经到点的计划扣完这一次之后，下一次结算排在哪天（严格晚于 [now]）。
 * 每月固定日按 now 重新对齐到下一个固定日的零点；每 N 天从上次应结算的那一刻顺延 N 天，错过的周期不补扣。
 */
fun advancePlanAfterSettle(plan: SavePlan, now: Long): Long {
  val zone = ZoneId.systemDefault()
  return when (plan.cycle) {
    SaveCycle.MONTHLY_DAY -> nextPlanEpoch(plan, now)
    SaveCycle.INTERVAL_DAYS -> {
      val step = plan.intervalDays.coerceAtLeast(1).toLong()
      var t = Instant.ofEpochMilli(plan.nextEpochMillis).atZone(zone)
      while (t.toInstant().toEpochMilli() <= now) t = t.plusDays(step)
      t.toInstant().toEpochMilli()
    }
  }
}

/** 计划日期的人话：今天 / 明天 / 2 月 1 日。 */
fun planWhenLabel(epoch: Long): String {
  val d = localDate(epoch)
  val today = LocalDate.now()
  return when (d) {
    today -> "今天"
    today.plusDays(1) -> "明天"
    else -> "${d.monthValue} 月 ${d.dayOfMonth} 日"
  }
}

/** 一次定期存钱自动扣款后给界面的提醒：哪条存款、从哪个钱包、扣了多少。 */
data class PlanSettlement(
  val savingId: String,
  val walletId: String,
  val walletName: String,
  val amountCents: Int,
  val planLabel: String,
)

/** 列表里展示的标题：内部转账显示「从 → 到」，转给别人显示「转给 xx」。 */
fun txTitle(tx: Tx): String = when {
  tx.isInternalTransfer -> "${Ledger.walletName(tx.walletId, tx.account)} → ${Ledger.walletName(tx.toWalletId)}"
  tx.kind == TxKind.TRANSFER -> tx.merchant.ifBlank { if (tx.peer.isNotBlank()) "转给 ${tx.peer}" else "转账" }
  tx.merchant.isNotBlank() -> tx.merchant
  tx.kind == TxKind.INCOME -> "一笔收入"
  else -> Categories.short(tx.category) + "支出"
}

/** The one-line subtitle under a transaction's title. */
fun txNote(tx: Tx): String {
  val tail = when (tx.tag) {
    Tag.AUTO -> "自动记的"
    Tag.PENDING -> "等你确认分类"
    Tag.MANUAL -> if (tx.source.contains("灵动岛")) "灵动岛确认" else "手动记的"
  }
  val flow = when {
    tx.isInternalTransfer -> "${Ledger.walletName(tx.walletId, tx.account)} → ${Ledger.walletName(tx.toWalletId)}"
    tx.isExternalTransfer && tx.peer.isNotBlank() -> "${Ledger.walletName(tx.walletId, tx.account)} → ${tx.peer}"
    else -> Ledger.walletName(tx.walletId, tx.account)
  }
  return "${formatClock(tx.epochMillis)} · $flow · $tail"
}

/** Parse a yuan string such as "18.5" into cents; null when empty or malformed. */
fun parseYuanToCents(raw: String): Int? {
  val s = raw.trim()
  if (s.isEmpty() || s == ".") return null
  val parts = s.split(".")
  if (parts.size > 2) return null
  val yuan = parts[0].ifEmpty { "0" }.toIntOrNull() ?: return null
  val fen = if (parts.size == 2) parts[1].padEnd(2, '0').take(2).toIntOrNull() ?: 0 else 0
  if (yuan < 0 || yuan > 9_999_999) return null
  return yuan * 100 + fen
}

/** Process-wide ledger shared by the app UI and the floating island overlay, persisted locally. */
object Ledger {
  private const val FILE = "jiyibi_ledger"
  private const val KEY = "data_v2"
  private const val LEGACY_KEY = "data_v1"
  const val DEFAULT_BUDGET = 150000
  const val BUDGET_STEP = 10000
  const val DEFAULT_GOAL_CENTS = 100000
  const val DEFAULT_GOAL_NAME = "心愿目标"

  val txs = mutableStateListOf<Tx>()
  val rules = mutableStateListOf<Rule>()
  val wallets = mutableStateListOf<Wallet>()
  val savings = mutableStateListOf<Saving>()
  /** 每个钱包最多一条定期存钱计划，按钱包 id 关联。 */
  val savePlans = mutableStateListOf<SavePlan>()
  /**
   * 已自动扣款、但用户还没在「定期存钱到点了」提醒里点「知道了」的记录。
   * 会写进账本：App 在后台被系统闹钟叫醒扣款、或者弹提醒时被杀进程，下次打开依然会把提醒弹出来。
   */
  val notices = mutableStateListOf<PlanSettlement>()
  var budgetCents by mutableStateOf(DEFAULT_BUDGET)
    private set
  var savingGoalCents by mutableStateOf(DEFAULT_GOAL_CENTS)
    private set
  var savingGoalName by mutableStateOf(DEFAULT_GOAL_NAME)
    private set

  private var prefs: SharedPreferences? = null
  private var appCtx: Context? = null
  private var loaded = false
  private var seq = 0

  fun init(context: Context) {
    if (loaded) return
    val app = context.applicationContext
    appCtx = app
    val p = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    prefs = p
    val raw = p.getString(KEY, null) ?: p.getString(LEGACY_KEY, null)
    val parsed = raw?.let { runCatching { readJson(it) }.getOrNull() }
    if (parsed == null) {
      seed()
      loaded = true
      persist()
    } else {
      txs.clear(); txs.addAll(parsed.txs)
      rules.clear(); rules.addAll(parsed.rules)
      wallets.clear(); wallets.addAll(parsed.wallets)
      savings.clear(); savings.addAll(parsed.savings)
      savePlans.clear(); savePlans.addAll(parsed.plans)
      notices.clear(); notices.addAll(parsed.notices)
      budgetCents = parsed.budget
      savingGoalCents = parsed.goal
      savingGoalName = parsed.goalName
      loaded = true
      // 旧版本（data_v1）升级上来后立刻写一份 v2，之后老键不再读取。
      if (p.getString(KEY, null) == null) persist()
    }
    // 不管 App 在不在前台，都让系统闹钟在最近一次结算时间叫醒我们扣款并提醒。
    PlanAlarm.schedule(app)
  }

  private fun nextId(prefix: String): String {
    seq += 1
    return "$prefix-${System.currentTimeMillis()}-$seq"
  }

  // ---------- wallets ----------

  fun walletById(id: String): Wallet? = wallets.firstOrNull { it.id == id }

  fun walletName(id: String, fallback: String = ""): String =
    wallets.firstOrNull { it.id == id }?.name ?: fallback.ifEmpty { "钱包" }

  /** 通知只带渠道（微信/支付宝/银行卡），落到该渠道默认的第一个钱包；没有就退回第一个钱包。 */
  fun defaultWalletId(channel: String): String {
    val kind = PayChannels.kindOf(channel)
    return wallets.firstOrNull { it.kind == kind }?.id
      ?: wallets.firstOrNull()?.id
      ?: DefaultWallets.WECHAT_ID
  }

  /**
   * 灵动岛选钱包用：微信支付只列微信类钱包，支付宝只列支付宝类钱包。
   * 如果这个渠道还没有同类钱包（比如刚装好只留了一个微信钱包），退回列出全部钱包，避免无法入账。
   */
  fun walletsForChannel(channel: String): List<Wallet> {
    val kind = PayChannels.kindOf(channel)
    val same = wallets.filter { it.kind == kind }
    return if (same.isNotEmpty()) same else wallets.toList()
  }

  /**
   * 不含起始余额的净流水（收入、转入为正，支出、转出为负）。
   * 定期存钱已经从钱包扣掉、还没退回的金额也算钱包的流出，钱包余额会跟着变少。
   */
  private fun flowCents(walletId: String): Int {
    var sum = 0
    for (t in txs) {
      if (t.walletId == walletId) {
        sum += if (t.kind == TxKind.INCOME) t.amountCents else -t.amountCents
      }
      if (t.kind == TxKind.TRANSFER && t.toWalletId.isNotEmpty() && t.toWalletId == walletId) {
        sum += t.amountCents
      }
    }
    sum -= savings.filter { it.deducted && !it.returned && it.walletId == walletId }.sumOf { it.amountCents }
    return sum
  }

  /** 这个钱包现在还剩多少：起始余额 + 所有流水 − 还没退回的定期存钱扣款。 */
  fun balanceCents(walletId: String): Int =
    (walletById(walletId)?.initialCents ?: 0) + flowCents(walletId)

  /** 所有钱包合计还剩多少。 */
  fun totalBalanceCents(): Int = wallets.sumOf { balanceCents(it.id) }

  fun walletInUse(walletId: String): Boolean =
    txs.any { it.walletId == walletId || it.toWalletId == walletId } ||
      savings.any { it.walletId == walletId } ||
      savePlans.any { it.walletId == walletId }

  fun addWallet(name: String, kind: WalletKind, balanceCents: Int): Wallet? {
    val n = name.trim()
    if (n.isEmpty()) return null
    if (wallets.any { it.name.equals(n, ignoreCase = true) }) return null
    val w = Wallet(
      id = nextId("w"),
      name = n,
      kind = kind,
      initialCents = balanceCents,
    )
    wallets.add(w)
    persist()
    return w
  }

  fun updateWallet(id: String, name: String, kind: WalletKind): Boolean {
    val i = wallets.indexOfFirst { it.id == id }
    if (i < 0) return false
    val n = name.trim()
    if (n.isEmpty()) return false
    if (wallets.any { it.id != id && it.name.equals(n, ignoreCase = true) }) return false
    wallets[i] = wallets[i].copy(name = n, kind = kind)
    // 同步旧字段快照，保证迁移/展示兜底一致。
    for (j in txs.indices) {
      val t = txs[j]
      if (t.walletId == id && t.account != n) txs[j] = t.copy(account = n, channel = kind.channel)
    }
    persist()
    return true
  }

  /** 按「现在实际还剩多少」校准：反推起始余额，历史记录一条都不用改。 */
  fun calibrateWallet(id: String, actualCents: Int) {
    val i = wallets.indexOfFirst { it.id == id }
    if (i < 0) return
    wallets[i] = wallets[i].copy(initialCents = actualCents - flowCents(id))
    persist()
  }

  /** 长按拖动排序：把钱包从 from 移到 to，顺序写回账本（通知默认钱包也按新顺序取第一个）。 */
  fun moveWallet(from: Int, to: Int): Boolean {
    if (from == to || from !in wallets.indices || to !in wallets.indices) return false
    val w = wallets.removeAt(from)
    wallets.add(to, w)
    persist()
    return true
  }

  fun deleteWallet(id: String): Boolean {
    if (wallets.size <= 1 || walletInUse(id)) return false
    if (wallets.removeAll { it.id == id }) {
      persist()
      return true
    }
    return false
  }

  // ---------- transactions ----------

  fun addManual(entry: ManualEntry): Tx {
    val wallet = walletById(entry.walletId) ?: wallets.firstOrNull()
    val source = wallet ?: Wallet(DefaultWallets.WECHAT_ID, "微信零钱", WalletKind.WECHAT)
    val now = System.currentTimeMillis()
    val to = entry.toWalletId.takeIf { it.isNotEmpty() }?.let { walletById(it) }
    val tx = when (entry.kind) {
      TxKind.EXPENSE -> {
        val name = entry.merchant.trim().ifEmpty { Categories.short(entry.category) + "支出" }
        Tx(
          id = nextId("manual"),
          merchant = name,
          amountCents = entry.amountCents,
          category = entry.category,
          tag = Tag.MANUAL,
          epochMillis = now,
          channel = source.kind.channel,
          account = source.name,
          source = "手动记账",
          confidence = 100,
          remark = entry.remark.trim(),
          kind = TxKind.EXPENSE,
          walletId = source.id,
        )
      }
      TxKind.INCOME -> {
        val name = entry.merchant.trim().ifEmpty { "一笔${Categories.short(entry.category)}" }
        Tx(
          id = nextId("manual"),
          merchant = name,
          amountCents = entry.amountCents,
          category = entry.category,
          tag = Tag.MANUAL,
          epochMillis = now,
          channel = source.kind.channel,
          account = source.name,
          source = "手动记账",
          confidence = 100,
          remark = entry.remark.trim(),
          kind = TxKind.INCOME,
          walletId = source.id,
        )
      }
      TxKind.TRANSFER -> {
        if (to != null && to.id != source.id) {
          Tx(
            id = nextId("manual"),
            merchant = "转账",
            amountCents = entry.amountCents,
            category = Categories.TRANSFER,
            tag = Tag.MANUAL,
            epochMillis = now,
            channel = source.kind.channel,
            account = source.name,
            source = "手动记账",
            confidence = 100,
            remark = entry.remark.trim(),
            kind = TxKind.TRANSFER,
            walletId = source.id,
            toWalletId = to.id,
          )
        } else {
          val person = entry.peer.trim()
          Tx(
            id = nextId("manual"),
            merchant = if (person.isNotEmpty()) "转给 $person" else "转账",
            amountCents = entry.amountCents,
            category = Categories.TRANSFER,
            tag = Tag.MANUAL,
            epochMillis = now,
            channel = source.kind.channel,
            account = source.name,
            source = "手动记账",
            confidence = 100,
            remark = entry.remark.trim(),
            kind = TxKind.TRANSFER,
            walletId = source.id,
            toWalletId = "",
            peer = person,
          )
        }
      }
    }
    txs.add(0, tx)
    persist()
    return tx
  }

  /** Called by the floating island after the user confirms a detected payment / transfer / income. */
  fun addFromIsland(event: PayEvent, category: String, saveRule: Boolean, walletId: String? = null): Tx {
    val picked = walletId?.let { walletById(it) }
    val walletId = picked?.id ?: defaultWalletId(event.channel)
    val wallet = picked ?: walletById(walletId)
    val channel = wallet?.kind?.channel ?: event.channel
    val account = wallet?.name ?: PayChannels.account(event.channel)
    val source = "通知监听 · 灵动岛"
    val tx: Tx = when (event.direction) {
      PayDirection.INCOME -> {
        val name = event.merchant.ifEmpty { "${event.channel}收款" }
        Tx(
          id = nextId("island"),
          merchant = name,
          amountCents = event.amountCents,
          category = "转账收入",
          tag = Tag.MANUAL,
          epochMillis = System.currentTimeMillis(),
          channel = channel,
          account = account,
          source = source,
          confidence = 92,
          kind = TxKind.INCOME,
          walletId = walletId,
          peer = event.merchant,
        )
      }
      PayDirection.TRANSFER -> {
        val person = event.peer.ifEmpty { event.merchant }.trim()
        Tx(
          id = nextId("island"),
          merchant = if (person.isNotEmpty()) "转给 $person" else "转账",
          amountCents = event.amountCents,
          category = Categories.TRANSFER,
          tag = Tag.MANUAL,
          epochMillis = System.currentTimeMillis(),
          channel = channel,
          account = account,
          source = source,
          confidence = 92,
          kind = TxKind.TRANSFER,
          walletId = walletId,
          toWalletId = "",
          peer = person,
        )
      }
      else -> {
        val name = event.merchant.ifEmpty { "${event.channel}支付" }
        val remember = saveRule && event.merchant.isNotBlank()
        if (remember) putRule(event.merchant.trim(), category, incrementHits = true)
        Tx(
          id = nextId("island"),
          merchant = name,
          amountCents = event.amountCents,
          category = category,
          tag = if (remember) Tag.AUTO else Tag.MANUAL,
          epochMillis = System.currentTimeMillis(),
          channel = channel,
          account = account,
          source = source,
          confidence = 96,
          kind = TxKind.EXPENSE,
          walletId = walletId,
        )
      }
    }
    txs.add(0, tx)
    persist()
    return tx
  }

  fun updateTx(updated: Tx) {
    val i = txs.indexOfFirst { it.id == updated.id }
    if (i < 0) return
    txs[i] = updated
    persist()
  }

  fun deleteTx(id: String) {
    if (txs.removeAll { it.id == id }) persist()
  }

  /** Confirm a pending transaction and optionally remember its merchant category. */
  fun confirmPending(id: String, category: String, remember: Boolean): Tx? {
    val i = txs.indexOfFirst { it.id == id }
    if (i < 0) return null
    val old = txs[i]
    val saved = remember && old.merchant.isNotBlank()
    if (saved) putRule(old.merchant.trim(), category, incrementHits = true)
    val updated = old.copy(
      category = category,
      tag = if (saved) Tag.AUTO else Tag.MANUAL,
      confidence = if (saved) 96 else old.confidence,
    )
    txs[i] = updated
    persist()
    return updated
  }

  // ---------- rules ----------

  fun findRule(merchant: String): Rule? {
    val key = merchant.trim()
    if (key.isEmpty()) return null
    return rules.firstOrNull { it.merchant.equals(key, ignoreCase = true) }
  }

  fun addRule(merchant: String, category: String) {
    val name = merchant.trim()
    if (name.isEmpty()) return
    putRule(name, category, incrementHits = false)
    persist()
  }

  /** Rename/re-categorise an existing rule, or create a new one when [oldMerchant] is null. */
  fun saveRule(oldMerchant: String?, merchant: String, category: String) {
    val name = merchant.trim()
    if (name.isEmpty()) return
    val old = oldMerchant?.let { m -> rules.firstOrNull { it.merchant.equals(m.trim(), ignoreCase = true) } }
    if (old != null && !old.merchant.equals(name, ignoreCase = true)) {
      val target = findRule(name)
      val hits = old.hits + (target?.hits ?: 0)
      rules.remove(old)
      if (target != null) rules.remove(target)
      rules.add(Rule(name, category, hits = hits, enabled = true))
    } else {
      val target = findRule(name)
      if (target != null) {
        val i = rules.indexOf(target)
        rules[i] = target.copy(category = category, enabled = true)
      } else {
        rules.add(Rule(name, category, hits = 0, enabled = true))
      }
    }
    persist()
  }

  fun setRuleEnabled(merchant: String, enabled: Boolean) {
    val i = rules.indexOfFirst { it.merchant.equals(merchant, ignoreCase = true) }
    if (i < 0) return
    rules[i] = rules[i].copy(enabled = enabled)
    persist()
  }

  fun deleteRule(merchant: String) {
    if (rules.removeAll { it.merchant.equals(merchant, ignoreCase = true) }) persist()
  }

  private fun putRule(merchant: String, category: String, incrementHits: Boolean) {
    val i = rules.indexOfFirst { it.merchant.equals(merchant, ignoreCase = true) }
    if (i >= 0) {
      val cur = rules[i]
      rules[i] = cur.copy(
        category = category,
        enabled = true,
        hits = if (incrementHits) cur.hits + 1 else cur.hits,
      )
    } else {
      rules.add(Rule(merchant, category, hits = if (incrementHits) 1 else 0, enabled = true))
    }
  }

  // ---------- savings（存一笔） ----------

  /** 存钱罐里真正还在的钱：已退回原钱包的不算。 */
  fun totalSavedCents(): Int = savings.sumOf { it.activeCents }

  /** 手动存下一笔：只是把攒下来的钱记进存钱罐，不改动任何钱包余额。 */
  fun addSaving(amountCents: Int, note: String, walletId: String): Saving? {
    if (amountCents <= 0) return null
    val s = Saving(
      id = nextId("save"),
      amountCents = amountCents,
      note = note.trim().take(24),
      walletId = walletId,
      epochMillis = System.currentTimeMillis(),
    )
    savings.add(0, s)
    persist()
    return s
  }

  fun deleteSaving(id: String) {
    if (savings.removeAll { it.id == id }) persist()
  }

  /**
   * 把定期存钱已经扣掉、还没退回的一笔钱退回原钱包：
   * 标记 returned 后不再计入存钱罐累计，也不再从钱包余额里扣（等价于钱回到钱包）。
   */
  fun returnSaving(id: String): Boolean {
    val i = savings.indexOfFirst { it.id == id }
    if (i < 0) return false
    val s = savings[i]
    if (!s.deducted || s.returned) return false
    savings[i] = s.copy(returned = true)
    persist()
    return true
  }

  /**
   * 退回后又反悔：把同一笔定期存钱重新扣回钱包（只对已退回、来源钱包还在的记录有效）。
   */
  fun redepositSaving(id: String): Boolean {
    val i = savings.indexOfFirst { it.id == id }
    if (i < 0) return false
    val s = savings[i]
    if (!s.deducted || !s.returned || walletById(s.walletId) == null) return false
    savings[i] = s.copy(returned = false)
    persist()
    return true
  }

  /** 用户在提醒里点了「知道了」：清掉未确认提醒，顺手撤掉通知栏里的同一条提醒。 */
  fun dismissNotices() {
    if (notices.isEmpty()) return
    notices.clear()
    persist()
    appCtx?.let { PlanNotifier.cancel(it) }
  }

  fun setSavingGoal(name: String, cents: Int) {
    if (cents <= 0) return
    savingGoalName = name.trim().ifEmpty { DEFAULT_GOAL_NAME }
    savingGoalCents = cents.coerceAtMost(99_999_900)
    persist()
  }

  // ---------- 定期存钱计划（每个钱包一条） ----------

  fun planFor(walletId: String): SavePlan? = savePlans.firstOrNull { it.walletId == walletId }

  /**
   * 新建或修改某个钱包的定期存钱计划。
   * 只改金额、周期没变时保留原来的下次结算时间；周期改了就从现在重新排下一次。
   */
  fun setSavePlan(walletId: String, amountCents: Int, cycle: SaveCycle, monthDay: Int, intervalDays: Int): SavePlan? {
    if (amountCents <= 0 || walletById(walletId) == null) return null
    val now = System.currentTimeMillis()
    val base = SavePlan(
      walletId = walletId,
      amountCents = amountCents.coerceAtMost(99_999_900),
      cycle = cycle,
      monthDay = monthDay.coerceIn(1, 31),
      intervalDays = intervalDays.coerceIn(1, 365),
      nextEpochMillis = 0L,
    )
    val old = planFor(walletId)
    val keepNext = old != null &&
      old.cycle == base.cycle &&
      old.monthDay == base.monthDay &&
      old.intervalDays == base.intervalDays &&
      old.nextEpochMillis > now
    val plan = base.copy(nextEpochMillis = if (keepNext) old.nextEpochMillis else nextPlanEpoch(base, now))
    val i = savePlans.indexOfFirst { it.walletId == walletId }
    if (i >= 0) savePlans[i] = plan else savePlans.add(plan)
    persist()
    appCtx?.let { PlanAlarm.schedule(it) }
    return plan
  }

  fun deleteSavePlan(walletId: String) {
    if (savePlans.removeAll { it.walletId == walletId }) {
      persist()
      appCtx?.let { PlanAlarm.schedule(it) }
    }
  }

  /** 所有计划里最近的一次结算时间；没有计划返回 null。系统闹钟按它来定。 */
  fun nextPlanDueAt(): Long? =
    savePlans.map { it.nextEpochMillis }.filter { it > 0L }.minOrNull()

  /**
   * 检查所有到点的定期存钱计划：到点就从对应钱包自动扣一笔固定金额，存进存钱罐。
   * 每次调用每个计划最多结算一次，错过的周期不补扣；返回本次新扣的记录，界面用它弹提醒（可退回）。
   */
  fun settleDuePlans(now: Long = System.currentTimeMillis()): List<PlanSettlement> {
    if (savePlans.isEmpty()) return emptyList()
    val out = mutableListOf<PlanSettlement>()
    var changed = false
    var i = 0
    while (i < savePlans.size) {
      val plan = savePlans[i]
      val wallet = walletById(plan.walletId)
      if (wallet == null) {
        // 钱包已经不存在：清掉孤立计划，不动任何钱
        savePlans.removeAt(i)
        changed = true
        continue
      }
      if (plan.amountCents <= 0 || plan.nextEpochMillis <= 0L || plan.nextEpochMillis > now) {
        i++
        continue
      }
      val s = Saving(
        id = nextId("save"),
        amountCents = plan.amountCents,
        note = "定期存钱",
        walletId = wallet.id,
        epochMillis = now,
        deducted = true,
        auto = true,
        planLabel = plan.cycleLabel,
      )
      savings.add(0, s)
      savePlans[i] = plan.copy(nextEpochMillis = advancePlanAfterSettle(plan, now))
      val item = PlanSettlement(s.id, wallet.id, wallet.name, plan.amountCents, plan.cycleLabel)
      out += item
      // 还没确认过的提醒一直留着，下次打开 App 仍会弹出（然后才被「知道了」清掉）。
      if (notices.none { it.savingId == item.savingId }) notices.add(item)
      changed = true
      i++
    }
    if (changed) {
      persist()
      appCtx?.let { PlanAlarm.schedule(it) }
    }
    return out
  }

  // ---------- budget & data ----------

  fun setBudget(cents: Int) {
    budgetCents = cents.coerceIn(0, 99_999_900)
    persist()
  }

  fun clearLedger() {
    txs.clear()
    persist()
  }

  /**
   * 恢复首次启动时的示例数据：账本、规则、预算。
   * 用户自建的钱包、存钱记录和存钱目标都不动；示例账本用到的默认钱包如果被删过就补回来。
   */
  fun restoreSample() {
    txs.clear(); txs.addAll(sampleTx())
    rules.clear(); rules.addAll(sampleRules())
    budgetCents = DEFAULT_BUDGET
    for (w in DefaultWallets.list()) {
      if (wallets.none { it.id == w.id }) wallets.add(w)
    }
    persist()
  }

  // ---------- persistence ----------

  private data class Snapshot(
    val txs: List<Tx>,
    val rules: List<Rule>,
    val wallets: List<Wallet>,
    val budget: Int,
    val savings: List<Saving>,
    val goal: Int,
    val goalName: String,
    val plans: List<SavePlan>,
    val notices: List<PlanSettlement>,
  )

  private fun seed() {
    txs.clear(); txs.addAll(sampleTx())
    rules.clear(); rules.addAll(sampleRules())
    wallets.clear(); wallets.addAll(DefaultWallets.list())
    budgetCents = DEFAULT_BUDGET
    savings.clear(); savings.addAll(sampleSavings())
    savingGoalCents = DEFAULT_GOAL_CENTS
    savingGoalName = "换一副降噪耳机"
  }

  private fun persist() {
    val p = prefs ?: return
    if (!loaded) return
    val root = JSONObject()
    root.put("budget", budgetCents)
    root.put("wallets", JSONArray().apply { wallets.forEach { put(it.toJson()) } })
    root.put("txs", JSONArray().apply { txs.forEach { put(it.toJson()) } })
    root.put("rules", JSONArray().apply { rules.forEach { put(it.toJson()) } })
    root.put("savings", JSONArray().apply { savings.forEach { put(it.toJson()) } })
    root.put("savingGoalCents", savingGoalCents)
    root.put("savingGoalName", savingGoalName)
    root.put("savePlans", JSONArray().apply { savePlans.forEach { put(it.toJson()) } })
    root.put("planNotices", JSONArray().apply { notices.forEach { put(it.toJson()) } })
    p.edit().putString(KEY, root.toString()).apply()
  }

  private fun readJson(raw: String): Snapshot {
    val root = JSONObject(raw)

    val walletList = mutableListOf<Wallet>()
    val warr = root.optJSONArray("wallets")
    if (warr != null) {
      for (i in 0 until warr.length()) {
        val o = warr.optJSONObject(i) ?: continue
        val id = o.optString("id").trim()
        val name = o.optString("name").trim()
        if (id.isEmpty() || name.isEmpty()) continue
        val kind = runCatching { WalletKind.valueOf(o.optString("kind", "OTHER")) }.getOrDefault(WalletKind.OTHER)
        walletList += Wallet(id, name, kind, o.optInt("initialCents", 0))
      }
    }
    if (walletList.isEmpty()) walletList.addAll(DefaultWallets.list())

    fun resolveWallet(account: String, channel: String): String {
      walletList.firstOrNull { it.name.equals(account.trim(), ignoreCase = true) }?.let { return it.id }
      val kind = PayChannels.kindOf(channel)
      walletList.firstOrNull { it.kind == kind }?.let { return it.id }
      return walletList.first().id
    }

    val txList = mutableListOf<Tx>()
    val arr = root.optJSONArray("txs") ?: JSONArray()
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      val tag = runCatching { Tag.valueOf(o.optString("tag", "MANUAL")) }.getOrDefault(Tag.MANUAL)
      val kind = runCatching { TxKind.valueOf(o.optString("kind", "EXPENSE")) }.getOrDefault(TxKind.EXPENSE)
      val channel = o.optString("channel", "微信")
      val account = o.optString("account", "微信零钱")
      val rawWallet = o.optString("walletId", "")
      val walletId = if (walletList.any { it.id == rawWallet }) rawWallet else resolveWallet(account, channel)
      val rawTo = o.optString("toWalletId", "")
      val toWalletId = if (kind == TxKind.TRANSFER && rawTo.isNotEmpty() && rawTo != walletId && walletList.any { it.id == rawTo }) rawTo else ""
      txList += Tx(
        id = o.optString("id"),
        merchant = o.optString("merchant"),
        amountCents = o.optInt("amountCents"),
        category = o.optString("category", "其他"),
        tag = tag,
        epochMillis = o.optLong("epochMillis", System.currentTimeMillis()),
        channel = channel,
        account = account,
        source = o.optString("source", "通知监听"),
        confidence = o.optInt("confidence", 92),
        remark = o.optString("remark", ""),
        kind = kind,
        walletId = walletId,
        toWalletId = toWalletId,
        peer = o.optString("peer", ""),
      )
    }
    val ruleList = mutableListOf<Rule>()
    val rarr = root.optJSONArray("rules") ?: JSONArray()
    for (i in 0 until rarr.length()) {
      val o = rarr.optJSONObject(i) ?: continue
      val merchant = o.optString("merchant").trim()
      if (merchant.isEmpty()) continue
      ruleList += Rule(
        merchant = merchant,
        category = o.optString("category", "其他"),
        hits = o.optInt("hits", 0),
        enabled = o.optBoolean("enabled", true),
      )
    }
    val savingList = mutableListOf<Saving>()
    val sarr = root.optJSONArray("savings") ?: JSONArray()
    for (i in 0 until sarr.length()) {
      val o = sarr.optJSONObject(i) ?: continue
      val cents = o.optInt("amountCents", 0)
      if (cents <= 0) continue
      savingList += Saving(
        id = o.optString("id").ifEmpty { "save-$i" },
        amountCents = cents,
        note = o.optString("note", ""),
        walletId = o.optString("walletId", ""),
        epochMillis = o.optLong("epochMillis", System.currentTimeMillis()),
        deducted = o.optBoolean("deducted", false),
        auto = o.optBoolean("auto", false),
        planLabel = o.optString("planLabel", ""),
        returned = o.optBoolean("returned", false),
      )
    }
    val goalCents = root.optInt("savingGoalCents", DEFAULT_GOAL_CENTS).let { if (it > 0) it else DEFAULT_GOAL_CENTS }
    val goalName = root.optString("savingGoalName", "").trim().ifEmpty { DEFAULT_GOAL_NAME }
    val planList = mutableListOf<SavePlan>()
    val parr = root.optJSONArray("savePlans") ?: JSONArray()
    val now = System.currentTimeMillis()
    for (i in 0 until parr.length()) {
      val o = parr.optJSONObject(i) ?: continue
      val wid = o.optString("walletId", "").trim()
      val cents = o.optInt("amountCents", 0)
      if (wid.isEmpty() || cents <= 0) continue
      if (walletList.none { it.id == wid }) continue
      if (planList.any { it.walletId == wid }) continue
      val cycle = runCatching { SaveCycle.valueOf(o.optString("cycle", "MONTHLY_DAY")) }.getOrDefault(SaveCycle.MONTHLY_DAY)
      val rawNext = o.optLong("nextEpochMillis", 0L)
      val draft = SavePlan(
        walletId = wid,
        amountCents = cents,
        cycle = cycle,
        monthDay = o.optInt("monthDay", 1).coerceIn(1, 31),
        intervalDays = o.optInt("intervalDays", 30).coerceIn(1, 365),
        nextEpochMillis = rawNext,
      )
      planList += draft.copy(nextEpochMillis = if (rawNext > 0L) rawNext else nextPlanEpoch(draft, now))
    }
    val noticeList = mutableListOf<PlanSettlement>()
    val narr = root.optJSONArray("planNotices") ?: JSONArray()
    for (i in 0 until narr.length()) {
      val o = narr.optJSONObject(i) ?: continue
      val sid = o.optString("savingId", "").trim()
      val wid = o.optString("walletId", "").trim()
      val cents = o.optInt("amountCents", 0)
      if (sid.isEmpty() || wid.isEmpty() || cents <= 0) continue
      // 记录已经被删掉的提醒不再弹；退回状态以 savings 里的最新数据为准。
      if (savingList.none { it.id == sid }) continue
      if (noticeList.any { it.savingId == sid }) continue
      noticeList += PlanSettlement(
        savingId = sid,
        walletId = wid,
        walletName = o.optString("walletName", "").ifBlank { "钱包" },
        amountCents = cents,
        planLabel = o.optString("planLabel", ""),
      )
    }
    return Snapshot(txList, ruleList, walletList, root.optInt("budget", DEFAULT_BUDGET), savingList, goalCents, goalName, planList, noticeList)
  }

  private fun Tx.toJson() = JSONObject().apply {
    put("id", id)
    put("merchant", merchant)
    put("amountCents", amountCents)
    put("category", category)
    put("tag", tag.name)
    put("epochMillis", epochMillis)
    put("channel", channel)
    put("account", account)
    put("source", source)
    put("confidence", confidence)
    put("remark", remark)
    put("kind", kind.name)
    put("walletId", walletId)
    put("toWalletId", toWalletId)
    put("peer", peer)
  }

  private fun Rule.toJson() = JSONObject().apply {
    put("merchant", merchant)
    put("category", category)
    put("hits", hits)
    put("enabled", enabled)
  }

  private fun Wallet.toJson() = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("kind", kind.name)
    put("initialCents", initialCents)
  }

  private fun Saving.toJson() = JSONObject().apply {
    put("id", id)
    put("amountCents", amountCents)
    put("note", note)
    put("walletId", walletId)
    put("epochMillis", epochMillis)
    put("deducted", deducted)
    put("auto", auto)
    put("planLabel", planLabel)
    put("returned", returned)
  }

  private fun SavePlan.toJson() = JSONObject().apply {
    put("walletId", walletId)
    put("amountCents", amountCents)
    put("cycle", cycle.name)
    put("monthDay", monthDay)
    put("intervalDays", intervalDays)
    put("nextEpochMillis", nextEpochMillis)
  }

  private fun PlanSettlement.toJson() = JSONObject().apply {
    put("savingId", savingId)
    put("walletId", walletId)
    put("walletName", walletName)
    put("amountCents", amountCents)
    put("planLabel", planLabel)
  }

  // ---------- sample data (first launch only) ----------

  private fun sampleTx(): List<Tx> = listOf(
    Tx(
      id = "t1", merchant = "老三食堂", amountCents = 1850, category = "餐饮 · 食堂", tag = Tag.AUTO,
      epochMillis = epochAt(0, 12, 3), channel = "微信", account = "微信零钱", source = "通知监听", confidence = 92,
      walletId = DefaultWallets.WECHAT_ID,
    ),
    Tx(
      id = "t2", merchant = "美团外卖", amountCents = 2240, category = "餐饮 · 外卖", tag = Tag.AUTO,
      epochMillis = epochAt(0, 12, 47), channel = "微信", account = "微信零钱", source = "通知监听", confidence = 92,
      walletId = DefaultWallets.WECHAT_ID,
    ),
    Tx(
      id = "t3", merchant = "瑞幸咖啡", amountCents = 990, category = "餐饮 · 饮品", tag = Tag.MANUAL,
      epochMillis = epochAt(0, 10, 40), channel = "支付宝", account = "支付宝余额", source = "通知监听 · 手动校正", confidence = 100,
      walletId = DefaultWallets.ALIPAY_ID,
    ),
    Tx(
      id = "t4", merchant = "拼多多", amountCents = 3990, category = "网购", tag = Tag.PENDING,
      epochMillis = epochAt(1, 21, 18), channel = "微信", account = "微信零钱", source = "通知监听", confidence = 64,
      walletId = DefaultWallets.WECHAT_ID,
    ),
    Tx(
      id = "t5", merchant = "公交卡", amountCents = 200, category = "交通", tag = Tag.AUTO,
      epochMillis = epochAt(1, 8, 12), channel = "支付宝", account = "支付宝余额", source = "通知监听", confidence = 92,
      walletId = DefaultWallets.ALIPAY_ID,
    ),
    Tx(
      id = "t6", merchant = "爸妈转的生活费", amountCents = 150000, category = "生活费", tag = Tag.MANUAL,
      epochMillis = epochAt(0, 9, 0), channel = "银行卡", account = "银行卡", source = "手动记账", confidence = 100,
      kind = TxKind.INCOME, walletId = DefaultWallets.BANK_ID,
    ),
    Tx(
      id = "t7", merchant = "转账", amountCents = 20000, category = "转账", tag = Tag.MANUAL,
      epochMillis = epochAt(0, 9, 10), channel = "银行卡", account = "银行卡", source = "手动记账", confidence = 100,
      kind = TxKind.TRANSFER, walletId = DefaultWallets.BANK_ID, toWalletId = DefaultWallets.WECHAT_ID,
      remark = "这周零花",
    ),
    Tx(
      id = "t8", merchant = "转给 李雷", amountCents = 2000, category = "转账", tag = Tag.MANUAL,
      epochMillis = epochAt(1, 19, 30), channel = "微信", account = "微信零钱", source = "手动记账", confidence = 100,
      kind = TxKind.TRANSFER, walletId = DefaultWallets.WECHAT_ID, peer = "李雷", remark = "AA 奶茶",
    ),
  )

  private fun sampleRules(): List<Rule> = listOf(
    Rule("老三食堂", "餐饮 · 食堂", 23, true),
    Rule("美团外卖", "餐饮 · 外卖", 9, true),
    Rule("拼多多", "网购", 6, true),
    Rule("瑞幸咖啡", "餐饮 · 饮品", 4, false),
  )

  private fun sampleSavings(): List<Saving> = listOf(
    Saving(
      id = "s1", amountCents = 1500, note = "少喝一杯奶茶",
      walletId = DefaultWallets.WECHAT_ID, epochMillis = epochAt(0, 10, 5),
    ),
    Saving(
      id = "s2", amountCents = 6000, note = "这周没打车",
      walletId = DefaultWallets.ALIPAY_ID, epochMillis = epochAt(2, 20, 30),
    ),
    Saving(
      id = "s3", amountCents = 11000, note = "家教工资存一半",
      walletId = DefaultWallets.BANK_ID, epochMillis = epochAt(5, 9, 12),
    ),
  )
}
