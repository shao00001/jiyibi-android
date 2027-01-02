package com.jiyibi.app.ui

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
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

// ---------- 自动续费日期计算 ----------

private const val DAY_MS = 24L * 60 * 60 * 1000

/** 当天本地零点。 */
fun localMidnight(epoch: Long = System.currentTimeMillis()): Long =
  localDate(epoch).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun addMonthsAnchored(anchor: LocalDate, months: Long): LocalDate {
  val ym = YearMonth.from(anchor).plusMonths(months)
  return ym.atDay(minOf(anchor.dayOfMonth, ym.lengthOfMonth()))
}

/**
 * 自动续费第 [step] 次扣费（0 = 锚点那天）的本地零点时间戳。
 * 按月/季/年时始终从锚点日起算（而不是从上一次的结果顺延），所以 1 月 31 日的续费
 * 是 2 月 28 日 → 3 月 31 日，不会漂成每月 28 日。
 */
fun subOccurrenceAt(anchorEpoch: Long, cycle: SubCycle, step: Int): Long {
  val zone = ZoneId.systemDefault()
  val anchor = Instant.ofEpochMilli(anchorEpoch).atZone(zone).toLocalDate()
  val date = when (cycle) {
    SubCycle.WEEKLY -> anchor.plusDays(7L * step)
    SubCycle.MONTHLY -> addMonthsAnchored(anchor, step.toLong())
    SubCycle.QUARTERLY -> addMonthsAnchored(anchor, 3L * step)
    SubCycle.YEARLY -> addMonthsAnchored(anchor, 12L * step)
  }
  return date.atStartOfDay(zone).toInstant().toEpochMilli()
}

/** 严格晚于 [after] 的下一次扣费日（本地零点）。 */
fun subNextEpoch(anchorEpoch: Long, cycle: SubCycle, after: Long): Long {
  var step = 0
  while (step < 6000) {
    val t = subOccurrenceAt(anchorEpoch, cycle, step)
    if (t > after) return t
    step++
  }
  return after + DAY_MS
}

/**
 * 新加/改期后「下一次扣费日」：选的日期在今天或以后就用它（今天选今天 = 今天扣费），
 * 选了过去的日子则从锚点顺延到下一个还没过的扣费日。
 */
fun subFirstEpoch(anchorEpoch: Long, cycle: SubCycle, now: Long = System.currentTimeMillis()): Long {
  val anchor = localMidnight(anchorEpoch)
  return if (anchor >= localMidnight(now)) anchor else subNextEpoch(anchor, cycle, now)
}

/** 把各种周期折算成「每月大约多少钱」，用于列表顶部的月均合计。 */
fun subMonthlyCents(sub: Subscription): Int = when (sub.cycle) {
  SubCycle.WEEKLY -> (sub.amountCents * 52 + 6) / 12
  SubCycle.MONTHLY -> sub.amountCents
  SubCycle.QUARTERLY -> (sub.amountCents + 1) / 3
  SubCycle.YEARLY -> (sub.amountCents + 6) / 12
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
  private const val KEY_BAK = "data_v2_bak"
  private const val LEGACY_KEY = "data_v1"
  private const val KEY_MIGRATED = "migrated_to_sqlite"
  private const val DATA_VERSION = 3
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
  /** 用户自己添加的自动续费 / 会员订阅（长按首页 + 号添加）。 */
  val subscriptions = mutableStateListOf<Subscription>()
  /**
   * 已自动扣款、但用户还没在「定期存钱到点了」提醒里点「知道了」的记录。
   * 会写进账本：App 在后台被系统闹钟叫醒扣款、或者弹提醒时被杀进程，下次打开依然会把提醒弹出来。
   */
  val notices = mutableStateListOf<PlanSettlement>()
  /** 客户 / 常客档案：收入里能拿到名字的人自动建档，也可以手动补充。 */
  val customers = mutableStateListOf<Customer>()
  /** 应收 / 赊账单。 */
  val receivables = mutableStateListOf<Receivable>()
  /** 自定义支出 / 收入分类（Compose 可观察；默认值见 [Categories]，随账本 JSON 持久化）。 */
  val expenseCategories = mutableStateListOf<String>()
  val incomeCategories = mutableStateListOf<String>()
  /** 主键解析失败、从备份恢复时提示用户；null 表示无需提示。 */
  var restoreWarning by mutableStateOf<String?>(null)
    private set
  /** 收款账本模式：开启后首页显示今日收款、统计默认收入视角，并启用客户 / 应收 / 日结入口。 */
  var receiptMode by mutableStateOf(false)
    private set
  /** 自定义日切时间（0..23 点）：设为 4 表示凌晨 4 点前算前一天，方便夜宵摊。 */
  var dayCutHour by mutableStateOf(0)
    private set
  var budgetCents by mutableStateOf(DEFAULT_BUDGET)
    private set
  var savingGoalCents by mutableStateOf(DEFAULT_GOAL_CENTS)
    private set
  var savingGoalName by mutableStateOf(DEFAULT_GOAL_NAME)
    private set

  private var prefs: SharedPreferences? = null
  private var appCtx: Context? = null
  private var store: LedgerStore? = null
  private var storageMode: StorageMode = StorageMode.SQLITE
  private var loaded = false
  private var seq = 0

  /** 写入目标：SQLITE = 加密快照表（默认）；LEGACY = 迁移 / 写回校验失败时回退旧 SharedPreferences。 */
  private enum class StorageMode { SQLITE, LEGACY }

  private fun log(msg: String) {
    runCatching { Log.i(LedgerStoreConst.TAG, msg) }
  }

  fun init(context: Context) {
    if (loaded) return
    val app = context.applicationContext
    appCtx = app
    val p = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    prefs = p

    // ---- 1) 优先读 SQLite 里的加密快照（按 id 倒序；解密 / sha256 失败的自动跳过） ----
    val st = SqliteLedgerStore(app)
    store = st
    var dbError: Throwable? = null
    var loadResult = LedgerLoadResult(emptyList(), 0, 0)
    try {
      loadResult = st.load()
    } catch (t: Throwable) {
      dbError = t
    }
    if (dbError == null && loadResult.snapshots.isNotEmpty()) {
      val picked = pickFirstUsable(loadResult.snapshots) { raw -> runCatching { readJson(raw) }.getOrNull() }
      if (picked != null) {
        applySnapshot(picked)
        loaded = true
        storageMode = StorageMode.SQLITE
        log(
          "init path=sqlite snapshots=${loadResult.snapshots.size} skipped=${loadResult.skipped} " +
            "txs=${txs.size} wallets=${wallets.size} rules=${rules.size} customers=${customers.size}",
        )
        cleanupLegacyPrefs(p, loadResult.snapshots.first().json)
        PlanAlarm.schedule(app)
        return
      }
      log("init sqlite-unparsable snapshots=${loadResult.snapshots.size}")
    } else if (dbError != null) {
      log("init sqlite-load-failed ${dbError.javaClass.simpleName}: ${dbError.message}")
    } else if (loadResult.totalRows > 0) {
      log("init sqlite-all-corrupt rows=${loadResult.totalRows} skipped=${loadResult.skipped}")
    }

    // ---- 2) 回退旧 SharedPreferences data_v2 / data_v2_bak（仍是明文 JSON） ----
    val mainRaw = p.getString(KEY, null)?.takeIf { it.isNotBlank() } ?: p.getString(LEGACY_KEY, null)
    val bakRaw = p.getString(KEY_BAK, null)
    val legacy = pickLegacySnapshot(mainRaw, bakRaw) { raw -> runCatching { readJson(raw) }.isSuccess }
    val parsed = legacy?.let { runCatching { readJson(it.raw) }.getOrNull() }
    if (parsed != null) {
      applySnapshot(parsed)
      loaded = true
      val source = decideStartupPath(0, loadResult.totalRows, dbError != null, legacy)
      val dbBroken = dbError != null || loadResult.totalRows > 0
      val written = migrateAndVerify(p, source)
      if (written) {
        when {
          source == StartupSource.FALLBACK -> restoreWarning = "已从旧存储恢复并重新加密"
          legacy.fromBackup -> restoreWarning = "已从备份恢复"
        }
      } else {
        // 写回 / 读回校验失败：保留 prefs，回退旧行为（继续写 data_v2 + data_v2_bak）。
        storageMode = StorageMode.LEGACY
        when {
          legacy.fromBackup -> {
            restoreWarning = "已从备份恢复"
            // 主键损坏：用刚读回的备份内容把主键补写一遍，避免下次启动又走备份兜底。
            persist()
          }
          dbBroken -> restoreWarning = "已从旧存储恢复"
        }
      }
      log(
        "init path=${source.label} migrated=$written storage=${storageMode.name} " +
          "fromBackup=${legacy.fromBackup} txs=${txs.size} wallets=${wallets.size}",
      )
      PlanAlarm.schedule(app)
      return
    }

    // ---- 3) DB 与 prefs 都没有可用数据：沿用 seed() 逻辑，再写入加密快照 ----
    val hadAnyOldData = loadResult.totalRows > 0 || mainRaw != null || bakRaw != null
    seed()
    loaded = true
    val written = migrateAndVerify(p, StartupSource.SEED)
    if (!written) storageMode = StorageMode.LEGACY
    if (hadAnyOldData) restoreWarning = "数据不可用，已重新初始化"
    log(
      "init path=${StartupSource.SEED.label} storage=${storageMode.name} txs=${txs.size} " +
        "wallets=${wallets.size} hadOldData=$hadAnyOldData",
    )
    // 不管 App 在不在前台，都让系统闹钟在最近一次结算时间叫醒我们扣款并提醒。
    PlanAlarm.schedule(app)
  }

  private fun applySnapshot(parsed: Snapshot) {
    txs.clear(); txs.addAll(parsed.txs)
    rules.clear(); rules.addAll(parsed.rules)
    wallets.clear(); wallets.addAll(parsed.wallets)
    savings.clear(); savings.addAll(parsed.savings)
    savePlans.clear(); savePlans.addAll(parsed.plans)
    subscriptions.clear(); subscriptions.addAll(parsed.subscriptions)
    notices.clear(); notices.addAll(parsed.notices)
    customers.clear(); customers.addAll(parsed.customers)
    receivables.clear(); receivables.addAll(parsed.receivables)
    expenseCategories.clear(); expenseCategories.addAll(parsed.expenseCategories)
    incomeCategories.clear(); incomeCategories.addAll(parsed.incomeCategories)
    receiptMode = parsed.receiptMode
    dayCutHour = parsed.dayCutHour
    budgetCents = parsed.budget
    savingGoalCents = parsed.goal
    savingGoalName = parsed.goalName
  }

  private fun currentCounts(): LedgerCounts =
    LedgerCounts(txs.size, wallets.size, rules.size, customers.size)

  /** 从原始 JSON 里数数组长度（只用于迁移读回校验，不做字段归一化）。 */
  private fun parseCounts(raw: String): LedgerCounts? {
    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    fun len(name: String): Int = root.optJSONArray(name)?.length() ?: 0
    return LedgerCounts(len("txs"), len("wallets"), len("rules"), len("customers"))
  }

  /**
   * 把当前内存状态加密写入 SQLite，立即读回做「解密 + sha256 + 解析计数」校验；
   * 通过才删除旧明文 prefs 并切到 SQLITE 模式，不通过返回 false（调用方保留 prefs、回退旧行为）。
   */
  private fun migrateAndVerify(p: SharedPreferences, source: StartupSource): Boolean {
    val st = store ?: return false
    val expected = currentCounts()
    val json = snapshotJson()
    var saved = runCatching { st.save(json, DATA_VERSION, expected.txs) }.isSuccess
    if (!saved) {
      // Keystore 密钥可能已失效：删掉重建后重试一次。
      log("migrate save-failed source=${source.label} retry-after-key-reset")
      runCatching { st.resetKey() }
      saved = runCatching { st.save(json, DATA_VERSION, expected.txs) }.isSuccess
    }
    if (!saved) {
      log("migrate save-failed source=${source.label}")
      return false
    }
    val readBack = runCatching { st.load() }.getOrNull() ?: return false
    val top = readBack.snapshots.firstOrNull()
    if (top == null) {
      log("migrate verify-failed source=${source.label} reason=no-decryptable-snapshot")
      return false
    }
    val ok = verifyReadBack(expected, top.json) { raw -> parseCounts(raw) }
    if (!ok) {
      log(
        "migrate verify-failed source=${source.label} expected=$expected " +
          "got=${runCatching { parseCounts(top.json) }.getOrNull()}",
      )
      return false
    }
    // 读回校验通过：删除旧明文键，只保留 migrated 标记。
    p.edit().remove(KEY).remove(KEY_BAK).remove(LEGACY_KEY).putBoolean(KEY_MIGRATED, true).apply()
    storageMode = StorageMode.SQLITE
    return true
  }

  /**
   * 已经走 SQLite 路径时，如果 prefs 里还残留旧明文（例如上次迁移写完 DB 但没来得及清理，
   * 或主键损坏被回退过），对比计数后清掉明文，只留 migrated 标记。
   */
  private fun cleanupLegacyPrefs(p: SharedPreferences, dbJson: String) {
    val mainRaw = p.getString(KEY, null)
    val bakRaw = p.getString(KEY_BAK, null)
    val v1Raw = p.getString(LEGACY_KEY, null)
    val hasPlain = mainRaw != null || bakRaw != null || v1Raw != null
    val migrated = p.getBoolean(KEY_MIGRATED, false)
    if (!hasPlain) {
      if (!migrated) p.edit().putBoolean(KEY_MIGRATED, true).apply()
      return
    }
    val dbCounts = runCatching { parseCounts(dbJson) }.getOrNull()
    val legacy = pickLegacySnapshot(mainRaw ?: v1Raw, bakRaw) { raw -> runCatching { parseCounts(raw) != null }.getOrDefault(false) }
    val legacyCounts = legacy?.let { runCatching { parseCounts(it.raw) }.getOrNull() }
    val same = dbCounts != null && dbCounts == legacyCounts
    log("legacy prefs cleanup dbCounts=$dbCounts legacyCounts=$legacyCounts same=$same")
    // SQLite 已是权威数据：旧的明文键无论是迁移残留还是损坏值都清掉。
    p.edit().remove(KEY).remove(KEY_BAK).remove(LEGACY_KEY).putBoolean(KEY_MIGRATED, true).apply()
  }

  private fun nextId(prefix: String): String {
    seq += 1
    return "$prefix-${System.currentTimeMillis()}-$seq"
  }

  // ---------- wallets ----------

  fun walletById(id: String): Wallet? = wallets.firstOrNull { it.id == id }

  fun walletName(id: String, fallback: String = ""): String =
    wallets.firstOrNull { it.id == id }?.name ?: fallback.ifEmpty { "钱包" }

  /** 经营码 / 商户收款：钱通常进银行卡而不是零钱。 */
  private fun isBusinessDetail(channelDetail: String): Boolean =
    channelDetail.contains("经营码") || channelDetail.contains("商户")

  /**
   * 通知只带渠道（微信/支付宝/银行卡），落到该渠道默认的第一个钱包；没有就退回第一个钱包。
   * 带经营码/商户细节时优先落银行卡（或名称含「经营」的钱包），再退化为渠道默认。
   */
  fun defaultWalletId(channel: String, channelDetail: String = ""): String {
    if (isBusinessDetail(channelDetail)) {
      wallets.firstOrNull { it.kind == WalletKind.BANK }?.let { return it.id }
      wallets.firstOrNull { it.name.contains("经营") }?.let { return it.id }
    }
    val kind = PayChannels.kindOf(channel)
    return wallets.firstOrNull { it.kind == kind }?.id
      ?: wallets.firstOrNull()?.id
      ?: DefaultWallets.WECHAT_ID
  }

  /**
   * 灵动岛选钱包用：微信支付只列微信类钱包，支付宝只列支付宝类钱包。
   * 经营码/商户收款且存在银行卡钱包时只列银行卡。
   * 如果这个渠道还没有同类钱包（比如刚装好只留了一个微信钱包），退回列出全部钱包，避免无法入账。
   */
  fun walletsForChannel(channel: String, channelDetail: String = ""): List<Wallet> {
    if (isBusinessDetail(channelDetail)) {
      val banks = wallets.filter { it.kind == WalletKind.BANK }
      if (banks.isNotEmpty()) return banks
    }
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
      savePlans.any { it.walletId == walletId } ||
      subscriptions.any { it.walletId == walletId }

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
        val payer = entry.peer.trim()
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
          peer = payer,
          payer = payer,
          customerId = ensureCustomer(payer, now)?.id ?: "",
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
    val walletId = picked?.id ?: defaultWalletId(event.channel, event.channelDetail)
    val wallet = picked ?: walletById(walletId)
    val channel = wallet?.kind?.channel ?: event.channel
    val account = wallet?.name ?: PayChannels.account(event.channel)
    val source = event.sourceTag.ifEmpty { "通知监听 · 灵动岛" }
    val tx: Tx = when (event.direction) {
      PayDirection.INCOME -> {
        val name = event.merchant.ifBlank { event.peer }.ifBlank { "${event.channel}收款" }
        val payer = event.peer.ifEmpty { event.merchant }.trim()
        Tx(
          id = nextId("island"),
          merchant = name,
          amountCents = event.amountCents,
          // 灵动岛上选的收入类型优先（category 参数），没选时回退到解析器给出的推荐分类。
          category = category.ifBlank { event.incomeType }.ifBlank { "转账收入" },
          tag = Tag.MANUAL,
          epochMillis = System.currentTimeMillis(),
          channel = channel,
          account = account,
          source = source,
          confidence = 92,
          kind = TxKind.INCOME,
          walletId = walletId,
          peer = event.peer.ifEmpty { event.merchant },
          channelDetail = event.channelDetail,
          payer = payer,
          customerId = ensureCustomer(payer)?.id ?: "",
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
          channelDetail = event.channelDetail,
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
          channelDetail = event.channelDetail,
        )
      }
    }
    txs.add(0, tx)
    persist()
    return tx
  }

  /**
   * 待确认入口（通知无法直接归类 / 超时未处理时落到这里）：
   * 生成一条 Tag.PENDING 的记录等用户在灵动岛或账单里确认分类，重复的通知 / 已入账的不再入队。
   */
  fun addPendingFromEvent(event: PayEvent): Tx? {
    if (event.direction == PayDirection.IGNORE) return null
    if (event.amountCents <= 0) return null
    val now = System.currentTimeMillis()
    val kind = when (event.direction) {
      PayDirection.INCOME -> TxKind.INCOME
      PayDirection.TRANSFER -> TxKind.TRANSFER
      else -> TxKind.EXPENSE
    }
    // 同一笔事件被重复兜底（如超时收尾 + 宿主切换）时的时间窗；必须小于 PayGate 的 15 秒，
    // 否则两笔同金额的真实收款（隔十几秒）第二笔会被误判为重复而丢掉。
    val dupPending = txs.any { t ->
      t.tag == Tag.PENDING &&
        t.channel == event.channel &&
        t.kind == kind &&
        t.amountCents == event.amountCents &&
        kotlin.math.abs(now - t.epochMillis) <= 8_000L
    }
    if (dupPending) return null
    // 刚确认入账的同一笔（跨路径重复通知）不再生成待确认；同样只取 8 秒窗，避免吞掉同金额的下一笔。
    val dupBooked = txs.any { t ->
      t.tag != Tag.PENDING &&
        t.channel == event.channel &&
        t.kind == kind &&
        t.amountCents == event.amountCents &&
        kotlin.math.abs(now - t.epochMillis) <= 8_000L
    }
    if (dupBooked) return null
    val source = event.sourceTag.ifEmpty { "待确认 · 通知" }
    val tx: Tx = when (event.direction) {
      PayDirection.INCOME -> {
        val wid = defaultWalletId(event.channel, event.channelDetail)
        val payer = event.peer.ifEmpty { event.merchant }.trim()
        Tx(
          id = nextId("pending"),
          merchant = event.peer.ifBlank { event.merchant }.ifBlank { "${event.channel}收款" },
          amountCents = event.amountCents,
          category = event.incomeType.ifBlank { "转账收入" },
          tag = Tag.PENDING,
          epochMillis = now,
          channel = event.channel,
          account = walletName(wid, PayChannels.account(event.channel)),
          source = source,
          confidence = 60,
          remark = "",
          kind = TxKind.INCOME,
          walletId = wid,
          peer = event.peer.ifEmpty { event.merchant },
          channelDetail = event.channelDetail,
          payer = payer,
          customerId = ensureCustomer(payer, now)?.id ?: "",
        )
      }
      PayDirection.TRANSFER -> {
        val person = event.peer.ifEmpty { event.merchant }.trim()
        val wid = defaultWalletId(event.channel)
        Tx(
          id = nextId("pending"),
          merchant = if (person.isNotEmpty()) "转给 $person" else "转账",
          amountCents = event.amountCents,
          category = Categories.TRANSFER,
          tag = Tag.PENDING,
          epochMillis = now,
          channel = event.channel,
          account = walletName(wid, PayChannels.account(event.channel)),
          source = source,
          confidence = 60,
          remark = "",
          kind = TxKind.TRANSFER,
          walletId = wid,
          toWalletId = "",
          peer = person,
          channelDetail = event.channelDetail,
        )
      }
      else -> {
        val wid = defaultWalletId(event.channel, event.channelDetail)
        Tx(
          id = nextId("pending"),
          merchant = event.merchant.ifBlank { "${event.channel}支付" },
          amountCents = event.amountCents,
          category = Categories.guess(event.merchant),
          tag = Tag.PENDING,
          epochMillis = now,
          channel = event.channel,
          account = walletName(wid, PayChannels.account(event.channel)),
          source = source,
          confidence = 60,
          remark = "",
          kind = TxKind.EXPENSE,
          walletId = wid,
          channelDetail = event.channelDetail,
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
    val saved = remember && old.kind == TxKind.EXPENSE && old.canRemember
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

  // ---------- 账单导入 ----------

  /**
   * 把一次账单导入预演（[BillImportPlan]）真正写进账本：
   * 写入前再按 id 查一次重，写入后按时间倒序排好并持久化。
   */
  fun applyBillImport(plan: BillImportPlan): BillImportResult {
    if (plan.toAdd.isEmpty()) return BillImportResult(0, plan.duplicates, plan.ignored)
    val existingIds = txs.mapTo(HashSet()) { it.id }
    val fresh = plan.toAdd.filter { it.id !in existingIds }.map { t ->
      if (t.kind == TxKind.INCOME && !t.isRefund) {
        val who = t.payer.ifBlank { t.peer }.ifBlank { t.merchant }
        val cus = ensureCustomer(who, t.epochMillis)
        if (cus != null) t.copy(payer = t.payer.ifBlank { who }, customerId = cus.id) else t
      } else {
        t
      }
    }
    if (fresh.isEmpty()) return BillImportResult(0, plan.duplicates + plan.toAdd.size, plan.ignored)
    txs.addAll(fresh)
    txs.sortByDescending { it.epochMillis }
    persist()
    return BillImportResult(fresh.size, plan.duplicates + (plan.toAdd.size - fresh.size), plan.ignored)
  }

  // ---------- 收款账本：设置、客户、应收、退款、快捷收款 ----------

  fun updateReceiptMode(on: Boolean) {
    if (receiptMode == on) return
    receiptMode = on
    persist()
  }

  fun updateDayCutHour(hour: Int) {
    val h = hour.coerceIn(0, 23)
    if (dayCutHour == h) return
    dayCutHour = h
    persist()
  }

  /**
   * 按日切时间算某个时刻所属「营业日」的 [start, end) 毫秒区间。
   * cutHour = 4 表示凌晨 4 点前都算前一天（夜宵摊 / 夜市）。
   */
  fun dayWindow(now: Long = System.currentTimeMillis(), cutHour: Int = dayCutHour): Pair<Long, Long> {
    val zone = ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(now).atZone(zone)
    var start = zdt.toLocalDate().atTime(cutHour.coerceIn(0, 23), 0).atZone(zone).toInstant().toEpochMilli()
    if (now < start) start -= 86_400_000L
    return start to (start + 86_400_000L)
  }

  /** 按名字找客户，没有就建档并更新首次 / 最近时间；空名返回 null（不落盘，由调用方统一 persist）。 */
  fun ensureCustomer(name: String, at: Long = System.currentTimeMillis()): Customer? {
    val n = name.trim()
    if (n.isEmpty()) return null
    val i = customers.indexOfFirst { it.name.equals(n, ignoreCase = true) }
    if (i >= 0) {
      val cur = customers[i]
      val next = cur.copy(
        firstAt = if (cur.firstAt == 0L) at else minOf(cur.firstAt, at),
        lastAt = maxOf(cur.lastAt, at),
      )
      if (next != cur) customers[i] = next
      return next
    }
    val created = Customer(id = nextId("cus"), name = n, firstAt = at, lastAt = at)
    customers.add(0, created)
    return created
  }

  fun addCustomer(name: String, note: String = ""): Customer? {
    val n = name.trim()
    if (n.isEmpty()) return null
    val existing = customers.firstOrNull { it.name.equals(n, ignoreCase = true) }
    if (existing != null) {
      if (note.isNotBlank() && existing.note != note.trim()) {
        updateCustomer(existing.copy(note = note.trim()))
      }
      return existing
    }
    val now = System.currentTimeMillis()
    val c = Customer(id = nextId("cus"), name = n, note = note.trim(), firstAt = now, lastAt = now)
    customers.add(0, c)
    persist()
    return c
  }

  fun updateCustomer(c: Customer) {
    val i = customers.indexOfFirst { it.id == c.id }
    if (i < 0) return
    customers[i] = c
    persist()
  }

  fun deleteCustomer(id: String) {
    if (customers.removeAll { it.id == id }) persist()
  }

  fun addReceivable(
    customerId: String,
    customerName: String,
    amountCents: Int,
    dueAt: Long = 0L,
    note: String = "",
  ): Receivable? {
    if (amountCents <= 0) return null
    val named = customerName.trim()
    val cus = customerId.takeIf { it.isNotBlank() }?.let { cid -> customers.firstOrNull { it.id == cid } }
      ?: customers.firstOrNull { it.name.equals(named, ignoreCase = true) }
    val name = named.ifBlank { cus?.name ?: "" }
    if (name.isEmpty()) return null
    ensureCustomer(name)
    val rec = Receivable(
      id = nextId("recv"),
      customerId = cus?.id ?: "",
      customerName = name,
      amountCents = amountCents,
      createdAt = System.currentTimeMillis(),
      dueAt = dueAt,
      note = note.trim(),
    )
    receivables.add(0, rec)
    persist()
    return rec
  }

  fun deleteReceivable(id: String) {
    if (receivables.removeAll { it.id == id }) persist()
  }

  /** 未结应收合计。 */
  fun outstandingCents(): Int = receivables.filter { !it.closed }.sumOf { it.outstandingCents }

  /** 收到钱时核销应收单：写一笔关联客户 / 应收单的收入，并按实收金额减少待收。 */
  fun settleReceivable(id: String, cents: Int, walletId: String, category: String = "转账收入"): Tx? {
    val idx = receivables.indexOfFirst { it.id == id }
    if (idx < 0) return null
    val rec = receivables[idx]
    if (rec.closed) return null
    val pay = minOf(cents.coerceAtLeast(0), rec.outstandingCents)
    if (pay <= 0) return null
    val wallet = walletById(walletId) ?: walletById(defaultWalletId("现金")) ?: wallets.firstOrNull()
    val wid = wallet?.id ?: walletId
    val cus = rec.customerId.takeIf { it.isNotBlank() }?.let { cid -> customers.firstOrNull { it.id == cid } }
      ?: ensureCustomer(rec.customerName)
    val tx = Tx(
      id = nextId("recv-pay"),
      merchant = rec.customerName,
      amountCents = pay,
      category = category.ifBlank { "转账收入" },
      tag = Tag.MANUAL,
      epochMillis = System.currentTimeMillis(),
      channel = wallet?.kind?.channel ?: "现金",
      account = wallet?.name ?: "现金",
      source = "应收核销",
      confidence = 100,
      remark = rec.note,
      kind = TxKind.INCOME,
      walletId = wid,
      peer = rec.customerName,
      channelDetail = "转账",
      payer = rec.customerName,
      customerId = cus?.id ?: rec.customerId,
      receivableId = rec.id,
    )
    val paid = rec.paidCents + pay
    receivables[idx] = rec.copy(
      paidCents = paid,
      closed = paid >= rec.amountCents,
      customerId = rec.customerId.ifBlank { cus?.id ?: "" },
    )
    txs.add(0, tx)
    persist()
    return tx
  }

  /** 快捷收款：金额 + 分类 + 钱包 + 客户（可选）两步记一笔收入。 */
  fun addQuickReceipt(
    amountCents: Int,
    category: String = "经营收款",
    walletId: String = "",
    payer: String = "",
    project: String = "",
    channelDetail: String = "",
    remark: String = "",
  ): Tx? {
    if (amountCents <= 0) return null
    val wallet = walletById(walletId) ?: walletById(defaultWalletId("")) ?: wallets.firstOrNull()
    val wid = wallet?.id ?: ""
    val who = payer.trim()
    val name = who.ifBlank { if (category == "经营收款") "扫码收款" else "一笔${Categories.short(category)}" }
    val cus = ensureCustomer(who)
    val tx = Tx(
      id = nextId("quick"),
      merchant = name,
      amountCents = amountCents,
      category = category.ifBlank { "经营收款" },
      tag = Tag.MANUAL,
      epochMillis = System.currentTimeMillis(),
      channel = wallet?.kind?.channel ?: "现金",
      account = wallet?.name ?: "现金",
      source = "快捷收款",
      confidence = 100,
      remark = remark.trim(),
      kind = TxKind.INCOME,
      walletId = wid,
      peer = who,
      channelDetail = channelDetail.ifBlank {
        if ((wallet?.kind ?: WalletKind.CASH) == WalletKind.CASH) "现金" else "扫码收款"
      },
      payer = who,
      customerId = cus?.id ?: "",
      project = project.trim(),
    )
    txs.add(0, tx)
    persist()
    return tx
  }

  /**
   * 退款冲减：优先挂到最近 24 小时内金额相符的收入上（累加 refundedCents，原记录金额不动），
   * 同时写一条负向收入（category = 退款）把钱包余额与净收入扣回来。
   * 找不到原收入时也照样写负向收入，保证账实一致。
   */
  fun applyRefundEvent(event: PayEvent): Tx? {
    if (event.amountCents <= 0) return null
    return applyRefund(
      amountCents = event.amountCents,
      channel = event.channel,
      channelDetail = event.channelDetail,
      peer = event.peer,
      source = event.sourceTag.ifEmpty { "退款 · 通知" },
    )
  }

  fun applyRefund(
    amountCents: Int,
    channel: String,
    channelDetail: String = "",
    peer: String = "",
    source: String = "退款",
    walletId: String? = null,
    now: Long = System.currentTimeMillis(),
  ): Tx? {
    if (amountCents <= 0) return null
    val picked = walletId?.let { walletById(it) }
    val wid = picked?.id ?: defaultWalletId(channel, channelDetail)
    val wallet = picked ?: walletById(wid)
    val ch = wallet?.kind?.channel ?: channel
    val original = txs
      .filter {
        it.kind == TxKind.INCOME && it.amountCents > 0 && it.refundedCents < it.amountCents &&
          kotlin.math.abs(now - it.epochMillis) <= 24 * 3_600_000L
      }
      .filter { peer.isBlank() || it.payer.equals(peer, true) || it.peer.equals(peer, true) || it.merchant.contains(peer) }
      .sortedWith(compareByDescending<Tx> { it.amountCents == amountCents }.thenByDescending { it.epochMillis })
      .firstOrNull { it.amountCents - it.refundedCents >= amountCents || it.amountCents == amountCents }
    if (original != null) {
      val i = txs.indexOfFirst { it.id == original.id }
      if (i >= 0) {
        txs[i] = original.copy(refundedCents = (original.refundedCents + amountCents).coerceAtMost(original.amountCents))
      }
    }
    val tx = Tx(
      id = nextId("refund"),
      merchant = if (original != null) "退款 · ${original.merchant}" else "退款",
      amountCents = -amountCents,
      category = "退款",
      tag = Tag.MANUAL,
      epochMillis = now,
      channel = ch,
      account = wallet?.name ?: PayChannels.account(channel),
      source = source,
      confidence = 96,
      remark = "",
      kind = TxKind.INCOME,
      walletId = wid,
      peer = peer,
      channelDetail = channelDetail.ifEmpty { "退款" },
      refundOf = original?.id ?: "",
      payer = peer,
    )
    txs.add(0, tx)
    persist()
    return tx
  }

  /** 收入事件是否该跳过岛确认直接入账：开启收款模式，或命中一条启用的收入规则。 */
  fun shouldAutoBookIncome(event: PayEvent): Boolean {
    if (event.direction != PayDirection.INCOME || event.amountCents <= 0) return false
    val rule = findRule(event.peer.ifBlank { event.merchant }, income = true)
    return receiptMode || rule?.enabled == true
  }

  /** 静默入账一条收入：命中收入规则用规则分类，否则按解析器给的收入类型。 */
  fun autoBookIncome(event: PayEvent): Tx? {
    if (event.direction != PayDirection.INCOME || event.amountCents <= 0) return null
    val rule = findRule(event.peer.ifBlank { event.merchant }, income = true)?.takeIf { it.enabled }
    val category = rule?.category ?: event.incomeType.ifBlank { "经营收款" }
    if (rule != null) putRule(rule.merchant, rule.category, incrementHits = true, income = true)
    return addFromIsland(event, category, saveRule = false)
  }

  // ---------- 备份 / 恢复 ----------

  /** 导出全量备份 JSON（与本地 data_v2 同结构，可原样恢复）。 */
  fun backupJson(): String = snapshotJson()

  /** 从备份 JSON 恢复：解析成功才整库替换；失败返回 false，现有数据不动。 */
  fun restoreBackup(raw: String): Boolean {
    val parsed = runCatching { readJson(raw) }.getOrNull() ?: return false
    txs.clear(); txs.addAll(parsed.txs)
    rules.clear(); rules.addAll(parsed.rules)
    wallets.clear(); wallets.addAll(parsed.wallets)
    savings.clear(); savings.addAll(parsed.savings)
    savePlans.clear(); savePlans.addAll(parsed.plans)
    subscriptions.clear(); subscriptions.addAll(parsed.subscriptions)
    notices.clear(); notices.addAll(parsed.notices)
    customers.clear(); customers.addAll(parsed.customers)
    receivables.clear(); receivables.addAll(parsed.receivables)
    receiptMode = parsed.receiptMode
    dayCutHour = parsed.dayCutHour
    budgetCents = parsed.budget
    savingGoalCents = parsed.goal
    savingGoalName = parsed.goalName
    expenseCategories.clear(); expenseCategories.addAll(parsed.expenseCategories)
    incomeCategories.clear(); incomeCategories.addAll(parsed.incomeCategories)
    loaded = true
    persist()
    return true
  }

  // ---------- rules ----------

  fun findRule(merchant: String, income: Boolean = false): Rule? {
    val key = merchant.trim()
    if (key.isEmpty()) return null
    return rules.firstOrNull { it.income == income && it.merchant.equals(key, ignoreCase = true) }
  }

  fun addRule(merchant: String, category: String, income: Boolean = false) {
    val name = merchant.trim()
    if (name.isEmpty()) return
    putRule(name, category, incrementHits = false, income = income)
    persist()
  }

  /** Rename/re-categorise an existing rule, or create a new one when [oldMerchant] is null. */
  fun saveRule(oldMerchant: String?, merchant: String, category: String, income: Boolean = false) {
    val name = merchant.trim()
    if (name.isEmpty()) return
    val old = oldMerchant?.let { m -> findRule(m, income) }
    if (old != null && !old.merchant.equals(name, ignoreCase = true)) {
      val target = findRule(name, income)
      val hits = old.hits + (target?.hits ?: 0)
      rules.remove(old)
      if (target != null) rules.remove(target)
      rules.add(Rule(name, category, hits = hits, enabled = true, income = income))
    } else {
      val target = findRule(name, income)
      if (target != null) {
        val i = rules.indexOf(target)
        rules[i] = target.copy(category = category, enabled = true)
      } else {
        rules.add(Rule(name, category, hits = 0, enabled = true, income = income))
      }
    }
    persist()
  }

  fun setRuleEnabled(merchant: String, enabled: Boolean, income: Boolean = false) {
    val i = rules.indexOfFirst { it.income == income && it.merchant.equals(merchant, ignoreCase = true) }
    if (i < 0) return
    rules[i] = rules[i].copy(enabled = enabled)
    persist()
  }

  fun deleteRule(merchant: String, income: Boolean = false) {
    if (rules.removeAll { it.income == income && it.merchant.equals(merchant, ignoreCase = true) }) persist()
  }

  private fun putRule(merchant: String, category: String, incrementHits: Boolean, income: Boolean = false) {
    val i = rules.indexOfFirst { it.income == income && it.merchant.equals(merchant, ignoreCase = true) }
    if (i >= 0) {
      val cur = rules[i]
      rules[i] = cur.copy(
        category = category,
        enabled = true,
        hits = if (incrementHits) cur.hits + 1 else cur.hits,
      )
    } else {
      rules.add(Rule(merchant, category, hits = if (incrementHits) 1 else 0, enabled = true, income = income))
    }
  }

  // ---------- 自定义分类 ----------

  /**
   * 校验并规范化分类名：trim 后非空、≤12 字、不含空白 / 控制字符、不与现有分类重名。
   * [exclude] 为重命名时排除自身旧名；返回 null 表示非法，文案由 UI 层给。
   */
  fun normalizeCategory(raw: String, income: Boolean, exclude: String? = null): String? {
    val n = raw.trim()
    if (n.isEmpty()) return null
    if (n.length > 12) return null
    if (n.any { it.isWhitespace() || it.isISOControl() }) return null
    val allowedExtra = setOf('·', '/', '-', '—')
    if (n.any { !(it.isLetterOrDigit() || it in allowedExtra) }) return null
    val taken = categories(income).any {
      it.equals(n, ignoreCase = true) && !it.equals(exclude, ignoreCase = true)
    }
    if (taken) return null
    return n
  }

  /** 新增一个分类；成功返回 true。 */
  fun addCategory(name: String, income: Boolean): Boolean {
    val n = normalizeCategory(name, income) ?: return false
    val list = if (income) incomeCategories else expenseCategories
    list.add(n)
    persist()
    return true
  }

  /** 重命名分类：同步改使用中的流水与规则的分类；成功返回 true。 */
  fun renameCategory(old: String, new: String, income: Boolean): Boolean {
    val list = if (income) incomeCategories else expenseCategories
    val idx = list.indexOfFirst { it.equals(old, ignoreCase = true) }
    if (idx < 0) return false
    if (list[idx].equals(new.trim(), ignoreCase = true)) return true
    val n = normalizeCategory(new, income, exclude = old) ?: return false
    list[idx] = n
    if (income) {
      for (i in txs.indices) {
        val t = txs[i]
        if (t.kind == TxKind.INCOME && t.category.equals(old, ignoreCase = true)) {
          txs[i] = t.copy(category = n)
        }
      }
      for (i in rules.indices) {
        val r = rules[i]
        if (r.income && r.category.equals(old, ignoreCase = true)) rules[i] = r.copy(category = n)
      }
    } else {
      for (i in txs.indices) {
        val t = txs[i]
        if (t.kind != TxKind.INCOME && t.category.equals(old, ignoreCase = true)) {
          txs[i] = t.copy(category = n)
        }
      }
      for (i in rules.indices) {
        val r = rules[i]
        if (!r.income && r.category.equals(old, ignoreCase = true)) rules[i] = r.copy(category = n)
      }
    }
    persist()
    return true
  }

  /** 删除分类：使用中的流水与规则迁到「其他」；禁止删「其他」和最后一项。 */
  fun deleteCategory(name: String, income: Boolean): Boolean {
    val list = if (income) incomeCategories else expenseCategories
    val idx = list.indexOfFirst { it.equals(name, ignoreCase = true) }
    if (idx < 0) return false
    if (list[idx] == "其他") return false
    if (list.size <= 1) return false
    val target = "其他"
    list.removeAt(idx)
    if (income) {
      for (i in txs.indices) {
        val t = txs[i]
        if (t.kind == TxKind.INCOME && t.category.equals(name, ignoreCase = true)) txs[i] = t.copy(category = target)
      }
      for (i in rules.indices) {
        val r = rules[i]
        if (r.income && r.category.equals(name, ignoreCase = true)) rules[i] = r.copy(category = target)
      }
    } else {
      for (i in txs.indices) {
        val t = txs[i]
        if (t.kind != TxKind.INCOME && t.category.equals(name, ignoreCase = true)) txs[i] = t.copy(category = target)
      }
      for (i in rules.indices) {
        val r = rules[i]
        if (!r.income && r.category.equals(name, ignoreCase = true)) rules[i] = r.copy(category = target)
      }
    }
    persist()
    return true
  }

  /** 上移 / 下移一个分类（delta = -1 上移，1 下移）；成功返回 true。 */
  fun moveCategory(name: String, income: Boolean, delta: Int): Boolean {
    val list = if (income) incomeCategories else expenseCategories
    val from = list.indexOfFirst { it.equals(name, ignoreCase = true) }
    if (from < 0) return false
    val to = (from + delta).coerceIn(0, list.size - 1)
    if (to == from) return false
    val item = list.removeAt(from)
    list.add(to, item)
    persist()
    return true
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

  // ---------- 自动续费（用户自己添加） ----------

  /**
   * 新建（[id] 为 null）或修改一条自动续费。
   * 只改名称 / 金额 / 钱包 / 分类时保留原来的下次扣费日；改了扣费周期或扣费日才重新排期。
   */
  fun saveSubscription(
    id: String?,
    name: String,
    amountCents: Int,
    cycle: SubCycle,
    anchorEpochMillis: Long,
    walletId: String,
    category: String,
    note: String,
    enabled: Boolean = true,
  ): Subscription? {
    val n = name.trim().take(20)
    if (n.isEmpty() || amountCents <= 0) return null
    val wid = walletById(walletId)?.id ?: return null
    val now = System.currentTimeMillis()
    val anchor = localMidnight(anchorEpochMillis)
    val old = id?.let { sid -> subscriptions.firstOrNull { it.id == sid } }
    val keepSchedule = old != null &&
      old.cycle == cycle &&
      localDate(old.anchorEpochMillis) == localDate(anchor) &&
      old.nextEpochMillis > 0L
    val next = when {
      // 只改金额/名字：原样保留排期（哪怕今天刚好到点，也交给到点结算去记）。
      keepSchedule && (old!!.enabled || !enabled) -> old.nextEpochMillis
      // 从停用改回启用：停用期间错过的扣费不补记，下次扣费直接排到现在之后。
      keepSchedule -> subNextEpoch(anchor, cycle, now)
      else -> subFirstEpoch(anchor, cycle, now)
    }
    val sub = Subscription(
      id = old?.id ?: nextId("sub"),
      name = n,
      amountCents = amountCents.coerceAtMost(99_999_900),
      cycle = cycle,
      anchorEpochMillis = anchor,
      nextEpochMillis = next,
      walletId = wid,
      category = category.ifBlank { "其他" },
      note = note.trim().take(40),
      enabled = enabled,
    )
    if (old != null) {
      subscriptions[subscriptions.indexOfFirst { it.id == old.id }] = sub
    } else {
      subscriptions.add(sub)
    }
    persist()
    return sub
  }

  fun deleteSubscription(id: String) {
    if (subscriptions.removeAll { it.id == id }) persist()
  }

  /** 停用 / 重新启用：停用期间不自动记账，重新启用时错过的周期不补记。 */
  fun setSubscriptionEnabled(id: String, enabled: Boolean): Boolean {
    val i = subscriptions.indexOfFirst { it.id == id }
    if (i < 0) return false
    val s = subscriptions[i]
    val now = System.currentTimeMillis()
    val next = if (enabled && s.nextEpochMillis <= now) {
      subNextEpoch(s.anchorEpochMillis, s.cycle, now)
    } else {
      s.nextEpochMillis
    }
    subscriptions[i] = s.copy(enabled = enabled, nextEpochMillis = next)
    persist()
    return true
  }

  /**
   * 检查所有到点的自动续费：到扣费日就从对应钱包自动记一笔支出（Tag.AUTO，来源「自动续费」），
   * 扣费日仍记为当天零点，所以补记也落在正确的日期上。错过的周期会逐期补记（最多 24 期）。
   * 同一钱包、同金额、扣费日前后 3 天内已经有支出记录的，视为通知/手动已经记过，不重复记。
   */
  fun settleDueSubscriptions(now: Long = System.currentTimeMillis()): List<Tx> {
    if (subscriptions.isEmpty()) return emptyList()
    val out = mutableListOf<Tx>()
    var changed = false
    for (i in subscriptions.indices) {
      val sub = subscriptions[i]
      if (!sub.enabled || sub.amountCents <= 0) continue
      val wallet = walletById(sub.walletId) ?: continue
      var next = sub.nextEpochMillis
      if (next <= 0L || next > now) continue
      var moved = false
      var guard = 0
      while (next > 0L && next <= now && guard < 24) {
        guard++
        if (!subAlreadyBooked(sub, next)) {
          val tx = Tx(
            id = nextId("sub"),
            merchant = sub.name.trim().ifEmpty { "自动续费" },
            amountCents = sub.amountCents,
            category = sub.category.ifBlank { "其他" },
            tag = Tag.AUTO,
            epochMillis = next,
            channel = wallet.kind.channel,
            account = wallet.name,
            source = "自动续费",
            confidence = 90,
            remark = sub.note.trim().ifEmpty { "自动续费 · ${sub.cycle.label}" },
            kind = TxKind.EXPENSE,
            walletId = wallet.id,
          )
          // 保持账本按时间倒序：补记的旧日期要插到正确的位置。
          val at = txs.indexOfFirst { it.epochMillis < tx.epochMillis }
          if (at < 0) txs.add(tx) else txs.add(at, tx)
          out += tx
        }
        next = subNextEpoch(sub.anchorEpochMillis, sub.cycle, next)
        moved = true
      }
      if (moved) {
        subscriptions[i] = sub.copy(nextEpochMillis = next)
        changed = true
      }
    }
    if (changed) persist()
    return out
  }

  /** 到期这笔是不是已经被记过了：同钱包、同金额、扣费日 ±3 天内的支出（通知自动记 / 手动记）。 */
  private fun subAlreadyBooked(sub: Subscription, dueEpoch: Long): Boolean =
    txs.any { t ->
      t.kind == TxKind.EXPENSE &&
        t.walletId == sub.walletId &&
        t.amountCents == sub.amountCents &&
        kotlin.math.abs(t.epochMillis - dueEpoch) <= 3 * DAY_MS
    }

  // ---------- budget & data ----------

  fun setBudget(cents: Int) {
    budgetCents = cents.coerceIn(0, 99_999_900)
    persist()
  }

  fun clearLedger() {
    txs.clear()
    expenseCategories.clear(); expenseCategories.addAll(Categories.all)
    incomeCategories.clear(); incomeCategories.addAll(Categories.income)
    persist()
  }

  /** 取某一组分类：true = 收入，false = 支出。 */
  fun categories(income: Boolean): List<String> = if (income) incomeCategories else expenseCategories

  /** 收起备份恢复提示。 */
  fun dismissRestoreWarning() {
    restoreWarning = null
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
    val subscriptions: List<Subscription>,
    val customers: List<Customer> = emptyList(),
    val receivables: List<Receivable> = emptyList(),
    val receiptMode: Boolean = false,
    val dayCutHour: Int = 0,
    val expenseCategories: List<String> = Categories.all,
    val incomeCategories: List<String> = Categories.income,
  )

  /** 首次启动就是干净的账本：没有示例流水、示例规则和示例存钱记录，只保留默认钱包和默认预算/目标。 */
  private fun seed() {
    txs.clear()
    rules.clear()
    wallets.clear(); wallets.addAll(DefaultWallets.list())
    budgetCents = DEFAULT_BUDGET
    savings.clear()
    savePlans.clear()
    subscriptions.clear()
    notices.clear()
    customers.clear()
    receivables.clear()
    expenseCategories.clear(); expenseCategories.addAll(Categories.all)
    incomeCategories.clear(); incomeCategories.addAll(Categories.income)
    receiptMode = false
    dayCutHour = 0
    savingGoalCents = DEFAULT_GOAL_CENTS
    savingGoalName = DEFAULT_GOAL_NAME
  }

  private fun snapshotJson(): String {
    val root = JSONObject()
    root.put("version", DATA_VERSION)
    root.put("budget", budgetCents)
    root.put("wallets", JSONArray().apply { wallets.forEach { put(it.toJson()) } })
    root.put("txs", JSONArray().apply { txs.forEach { put(it.toJson()) } })
    root.put("rules", JSONArray().apply { rules.forEach { put(it.toJson()) } })
    root.put("savings", JSONArray().apply { savings.forEach { put(it.toJson()) } })
    root.put("savingGoalCents", savingGoalCents)
    root.put("savingGoalName", savingGoalName)
    root.put("savePlans", JSONArray().apply { savePlans.forEach { put(it.toJson()) } })
    root.put("planNotices", JSONArray().apply { notices.forEach { put(it.toJson()) } })
    root.put("subscriptions", JSONArray().apply { subscriptions.forEach { put(it.toJson()) } })
    root.put("customers", JSONArray().apply { customers.forEach { put(it.toJson()) } })
    root.put("receivables", JSONArray().apply { receivables.forEach { put(it.toJson()) } })
    root.put("receiptMode", receiptMode)
    root.put("dayCutHour", dayCutHour)
    root.put("expenseCategories", JSONArray().apply { expenseCategories.forEach { put(it) } })
    root.put("incomeCategories", JSONArray().apply { incomeCategories.forEach { put(it) } })
    return root.toString()
  }

  private fun persist() {
    if (!loaded) return
    val json = snapshotJson()
    if (storageMode == StorageMode.SQLITE) {
      // 迁移完成后只写加密 SQLite 快照，不再写明文 prefs。
      val st = store
      if (st == null) {
        log("persist skipped: store is null")
        return
      }
      var ok = runCatching { st.save(json, DATA_VERSION, txs.size) }.isSuccess
      if (!ok) {
        // Keystore 密钥可能失效：重建后重试一次。
        log("persist sqlite-failed retry-after-key-reset txs=${txs.size}")
        runCatching { st.resetKey() }
        ok = runCatching { st.save(json, DATA_VERSION, txs.size) }.isSuccess
      }
      if (!ok) log("persist sqlite-failed txs=${txs.size}")
      return
    }
    // LEGACY 模式（迁移 / 读回校验失败时回退旧行为）：保持 data_v2 + data_v2_bak 明文写入。
    val p = prefs ?: return
    // 写新 JSON 前，把当前有效的上一份主键内容先备份；损坏 / 空的旧值不覆盖备份键。
    val currentPrimary = p.getString(KEY, null)
    val backupValid = !currentPrimary.isNullOrBlank() &&
      runCatching { JSONObject(currentPrimary) }.isSuccess
    val edit = p.edit()
    if (backupValid) edit.putString(KEY_BAK, currentPrimary)
    edit.putString(KEY, json).apply()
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
        channelDetail = o.optString("channelDetail", ""),
        payer = o.optString("payer", ""),
        grossCents = o.optInt("grossCents", 0),
        feeCents = o.optInt("feeCents", 0),
        refundOf = o.optString("refundOf", ""),
        refundedCents = o.optInt("refundedCents", 0),
        customerId = o.optString("customerId", ""),
        project = o.optString("project", ""),
        receivableId = o.optString("receivableId", ""),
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
        income = o.optBoolean("income", false),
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
    val subList = mutableListOf<Subscription>()
    val subArr = root.optJSONArray("subscriptions") ?: JSONArray()
    for (i in 0 until subArr.length()) {
      val o = subArr.optJSONObject(i) ?: continue
      val sn = o.optString("name", "").trim()
      val cents = o.optInt("amountCents", 0)
      val wid = o.optString("walletId", "").trim()
      if (sn.isEmpty() || cents <= 0) continue
      if (walletList.none { it.id == wid }) continue
      val cycle = runCatching { SubCycle.valueOf(o.optString("cycle", "MONTHLY")) }.getOrDefault(SubCycle.MONTHLY)
      val rawAnchor = o.optLong("anchorEpochMillis", 0L)
      val rawNext = o.optLong("nextEpochMillis", 0L)
      val anchor = if (rawAnchor > 0L) localMidnight(rawAnchor) else localMidnight(now)
      val next = if (rawNext > 0L) rawNext else subFirstEpoch(anchor, cycle, now)
      subList += Subscription(
        id = o.optString("id").ifEmpty { "sub-$i" },
        name = sn,
        amountCents = cents,
        cycle = cycle,
        anchorEpochMillis = anchor,
        nextEpochMillis = next,
        walletId = wid,
        category = o.optString("category", "其他").ifBlank { "其他" },
        note = o.optString("note", ""),
        enabled = o.optBoolean("enabled", true),
      )
    }
    return Snapshot(
      txs = txList,
      rules = ruleList,
      wallets = walletList,
      budget = root.optInt("budget", DEFAULT_BUDGET),
      savings = savingList,
      goal = goalCents,
      goalName = goalName,
      plans = planList,
      notices = noticeList,
      subscriptions = subList,
      customers = parseCustomers(root),
      receivables = parseReceivables(root),
      receiptMode = root.optBoolean("receiptMode", false),
      dayCutHour = root.optInt("dayCutHour", 0).coerceIn(0, 23),
      expenseCategories = parseCategoryList(root.optJSONArray("expenseCategories"), Categories.all),
      incomeCategories = parseCategoryList(root.optJSONArray("incomeCategories"), Categories.income),
    )
  }

  /** 读分类数组：trim、去空、保序去重；缺字段 / 空列表回退默认；缺「其他」时保底补上。 */
  private fun parseCategoryList(raw: JSONArray?, default: List<String>): List<String> {
    if (raw == null) return default.toList()
    val out = mutableListOf<String>()
    for (i in 0 until raw.length()) {
      val s = raw.optString(i).trim()
      if (s.isEmpty()) continue
      if (out.none { it.equals(s, ignoreCase = true) }) out.add(s)
    }
    if (out.isEmpty()) return default.toList()
    if (out.none { it == "其他" }) out.add("其他")
    return out
  }

  private fun parseCustomers(root: JSONObject): List<Customer> {
    val list = mutableListOf<Customer>()
    val arr = root.optJSONArray("customers") ?: return list
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      val name = o.optString("name", "").trim()
      if (name.isEmpty()) continue
      val id = o.optString("id", "").trim().ifEmpty { "cus-$i" }
      if (list.any { it.id == id }) continue
      list += Customer(
        id = id,
        name = name,
        note = o.optString("note", ""),
        firstAt = o.optLong("firstAt", 0L),
        lastAt = o.optLong("lastAt", 0L),
      )
    }
    return list
  }

  private fun parseReceivables(root: JSONObject): List<Receivable> {
    val list = mutableListOf<Receivable>()
    val arr = root.optJSONArray("receivables") ?: return list
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      val name = o.optString("customerName", "").trim()
      val amount = o.optInt("amountCents", 0)
      if (name.isEmpty() || amount <= 0) continue
      val id = o.optString("id", "").trim().ifEmpty { "recv-$i" }
      if (list.any { it.id == id }) continue
      list += Receivable(
        id = id,
        customerId = o.optString("customerId", ""),
        customerName = name,
        amountCents = amount,
        paidCents = o.optInt("paidCents", 0).coerceIn(0, amount),
        createdAt = o.optLong("createdAt", 0L),
        dueAt = o.optLong("dueAt", 0L),
        note = o.optString("note", ""),
        closed = o.optBoolean("closed", false),
      )
    }
    return list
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
    put("channelDetail", channelDetail)
    put("payer", payer)
    put("grossCents", grossCents)
    put("feeCents", feeCents)
    put("refundOf", refundOf)
    put("refundedCents", refundedCents)
    put("customerId", customerId)
    put("project", project)
    put("receivableId", receivableId)
  }

  private fun Rule.toJson() = JSONObject().apply {
    put("merchant", merchant)
    put("category", category)
    put("hits", hits)
    put("enabled", enabled)
    put("income", income)
  }

  private fun Customer.toJson() = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("note", note)
    put("firstAt", firstAt)
    put("lastAt", lastAt)
  }

  private fun Receivable.toJson() = JSONObject().apply {
    put("id", id)
    put("customerId", customerId)
    put("customerName", customerName)
    put("amountCents", amountCents)
    put("paidCents", paidCents)
    put("createdAt", createdAt)
    put("dueAt", dueAt)
    put("note", note)
    put("closed", closed)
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

  private fun Subscription.toJson() = JSONObject().apply {
    put("id", id)
    put("name", name)
    put("amountCents", amountCents)
    put("cycle", cycle.name)
    put("anchorEpochMillis", anchorEpochMillis)
    put("nextEpochMillis", nextEpochMillis)
    put("walletId", walletId)
    put("category", category)
    put("note", note)
    put("enabled", enabled)
  }
}
