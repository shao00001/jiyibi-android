package com.jiyibi.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 自动记账识别日志：通知监听 / 无障碍读屏 / 本机 OCR / 手动识屏四条路径在各个决策分支
 * 留下一条轻量记录，供「自动记账」页的「识别日志」卡片排查漏记、误记。
 *
 * 隐私约定：这里只记录截断后的标题 / 商户 / 转账对方等短摘要，**绝不保存通知全文、正文、
 * OCR 整屏文字**；金额以分为单位，方向与结果用短中文枚举。[ParseLogEntry.raw] 是通知原始
 * 字段的脱敏短摘要（长数字串已打码、总长受限），仅用于排查识别失败时对照原文。
 */
object ParseSource {
  /** 通知栏监听（微信 / 支付宝付款通知）。 */
  const val NOTIFICATION = "通知"
  /** 无障碍树读屏（微信收银台页面文字节点）。 */
  const val SCREEN = "读屏"
  /** 截图 + ML Kit 本机 OCR。 */
  const val OCR = "OCR"
  /** 通知栏磁贴手动截屏识屏。 */
  const val MANUAL = "手动识屏"
}

object ParseResult {
  /** 规则匹配 / 转账等直接记入账本。 */
  const val BOOKED = "已入账"
  /** 收入规则命中，静默入账、不弹岛。 */
  const val SILENT_INCOME = "静默收入"
  /** 退款到账，冲减原收入。 */
  const val REFUND = "退款"
  /** 弹岛等用户确认，或悬浮窗不可用落进待确认账本。 */
  const val PENDING = "待确认"
  /** 被跳过：重复、非支付、让位、无金额、超时、无权限等。 */
  const val IGNORED = "忽略"
}

data class ParseLogEntry(
  val at: Long,
  val source: String,
  val app: String,
  val title: String,
  val amountCents: Int,
  val direction: String,
  val result: String,
  val reason: String = "",
  /**
   * 通知原始字段的脱敏短摘要（标题 / 正文 / 详情 / 副标 / 各条文字行），长数字串已打码、
   * 总长受限；旧版本持久化记录没有该字段，读取时回退为空串。
   */
  val raw: String = "",
)

object ParseLog {
  private const val PREFS_FILE = "jiyibi_parse_log"
  private const val KEY_ENTRIES = "entries"
  private const val MAX_ENTRIES = 80
  private const val MAX_TITLE_LEN = 60
  private const val MAX_REASON_LEN = 40
  private const val MAX_RAW_LEN = 120

  private val entries = mutableStateListOf<ParseLogEntry>()
  private val lock = Any()

  @Volatile
  private var loaded = false

  @Volatile
  private var appContext: Context? = null

  /** Compose 直接观察这个列表：record / clear 会触发卡片重组。 */
  fun observe(): SnapshotStateList<ParseLogEntry> = entries

  /** 当前日志快照（新的在前）。 */
  fun all(): List<ParseLogEntry> = synchronized(lock) { entries.toList() }

  /**
   * 懒加载持久化日志。多次调用安全；读不到 / 解析失败时回退空列表，不抛异常。
   * 纯内存的 [record] 不依赖 context，单测 / 未初始化环境下也能正常写入。
   */
  fun ensureLoaded(context: Context?) {
    val ctx = context?.applicationContext ?: return
    synchronized(lock) {
      if (loaded) return
      loaded = true
      appContext = ctx
      runCatching {
        val raw = ctx.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
          .getString(KEY_ENTRIES, null) ?: return
        val arr = JSONArray(raw)
        val restored = ArrayList<ParseLogEntry>(arr.length())
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          restored += ParseLogEntry(
            at = o.optLong("at"),
            source = o.optString("source"),
            app = o.optString("app"),
            title = o.optString("title"),
            amountCents = o.optInt("amount"),
            direction = o.optString("direction"),
            result = o.optString("result"),
            reason = o.optString("reason"),
            raw = o.optString("raw"),
          )
        }
        entries.clear()
        entries.addAll(restored.take(MAX_ENTRIES))
      }
    }
  }

  /**
   * 写一条识别记录。新记录插在最前，超过上限丢弃最旧的一条。
   * 标题 / 原因 / 原始摘要截断后再保存，避免把整段文案落盘。
   */
  fun record(
    source: String,
    app: String,
    title: String,
    amountCents: Int = 0,
    direction: String = "",
    result: String,
    reason: String = "",
    at: Long = System.currentTimeMillis(),
    raw: String = "",
  ) {
    val entry = ParseLogEntry(
      at = at,
      source = source,
      app = app.trim().take(20),
      title = title.trim().take(MAX_TITLE_LEN),
      amountCents = amountCents,
      direction = direction,
      result = result,
      reason = reason.trim().take(MAX_REASON_LEN),
      raw = raw.trim().take(MAX_RAW_LEN),
    )
    synchronized(lock) {
      entries.add(0, entry)
      while (entries.size > MAX_ENTRIES) entries.removeAt(entries.size - 1)
      persistLocked()
    }
  }

  /** 清空内存与持久化日志。 */
  fun clear() {
    synchronized(lock) {
      entries.clear()
      runCatching {
        appContext?.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
          ?.edit()?.remove(KEY_ENTRIES)?.apply()
      }
    }
  }

  /**
   * 把一组识别记录格式化为纯文本（每条一行），便于整段复制到反馈 / 排查渠道。
   * 空列表返回提示文案；纯函数，不触碰内存与持久化状态。
   */
  fun formatDiagnostics(entries: List<ParseLogEntry>): String {
    if (entries.isEmpty()) return "暂无识别记录"
    return entries.joinToString("\n") { e ->
      val segs = mutableListOf<String>()
      segs += formatStamp(e.at)
      if (e.source.isNotEmpty()) segs += e.source
      if (e.app.isNotEmpty()) segs += e.app
      if (e.title.isNotEmpty()) segs += e.title
      if (e.amountCents > 0) {
        segs += "¥${String.format(Locale.US, "%.2f", e.amountCents / 100.0)}（${e.amountCents} 分）"
      }
      if (e.direction.isNotEmpty()) segs += e.direction
      if (e.result.isNotEmpty()) segs += e.result
      if (e.reason.isNotEmpty()) segs += e.reason
      if (e.raw.isNotEmpty()) segs += "原文:${e.raw}"
      segs.joinToString(" · ")
    }
  }

  /** 当前日志快照的纯文本导出（等价于 [formatDiagnostics] 作用于 [all]）。 */
  fun exportText(): String = synchronized(lock) { formatDiagnostics(entries.toList()) }

  /**
   * 把当前识别日志复制到系统剪贴板，返回实际复制的条数。
   * 先懒加载持久化日志；无记录或剪贴板不可用时返回 0（不写剪贴板）。
   */
  fun copyToClipboard(context: Context?): Int {
    val ctx = context?.applicationContext ?: return 0
    ensureLoaded(ctx)
    val snapshot = all()
    if (snapshot.isEmpty()) return 0
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return 0
    cm.setPrimaryClip(ClipData.newPlainText("记一笔 · 识别日志", formatDiagnostics(snapshot)))
    return snapshot.size
  }

  private fun persistLocked() {
    val ctx = appContext ?: return
    runCatching {
      val arr = JSONArray()
      for (e in entries) {
        arr.put(
          JSONObject().apply {
            put("at", e.at)
            put("source", e.source)
            put("app", e.app)
            put("title", e.title)
            put("amount", e.amountCents)
            put("direction", e.direction)
            put("result", e.result)
            put("reason", e.reason)
            put("raw", e.raw)
          },
        )
      }
      ctx.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_ENTRIES, arr.toString())
        .apply()
    }
  }

  /** PayDirection → 短中文方向标签。 */
  fun directionLabel(direction: PayDirection): String = when (direction) {
    PayDirection.EXPENSE -> "支出"
    PayDirection.INCOME -> "收入"
    PayDirection.TRANSFER -> "转账"
    PayDirection.IGNORE -> "忽略"
  }

  /** 毫秒时间戳 → `yyyy-MM-dd HH:mm:ss`（系统时区）。 */
  private fun formatStamp(at: Long): String {
    val ldt = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime()
    return String.format(
      Locale.US,
      "%04d-%02d-%02d %02d:%02d:%02d",
      ldt.year, ldt.monthValue, ldt.dayOfMonth, ldt.hour, ldt.minute, ldt.second,
    )
  }
}
