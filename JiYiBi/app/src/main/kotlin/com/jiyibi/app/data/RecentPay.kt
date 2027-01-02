package com.jiyibi.app.data

/**
 * 自动路径（通知监听 / 收银台读屏）与手动路径（通知栏磁贴截屏）之间的「同一笔」登记。
 *
 * 同渠道、同金额在 [WINDOW_MS] 内大概率是同一张结果页被两条路先后看到。这里故意
 * **不比较方向**：自动靠 Activity 类名判「转账」，手动靠页面文案判，同一页在两条路
 * 上可能一个判成支出、一个判成转给好友；只要金额和渠道相同就让后到的一方让位。
 *
 * 规则：自动优先，手动只补自动没认到的；谁先处理谁登记，后到的一方查到这里就放弃。
 * 只保留最近几秒，进程重启即清空，不落盘。
 */
object RecentPay {
  enum class Source { AUTO, MANUAL }

  data class Entry(
    val channel: String,
    val amountCents: Int,
    val direction: PayDirection,
    val source: Source,
    val at: Long,
  )

  const val WINDOW_MS = 12_000L

  private val entries = ArrayDeque<Entry>()

  /** 最近一次同渠道同金额的登记（不区分方向与来源）；过期或在窗口外返回 null。 */
  @Synchronized
  fun recent(channel: String, amountCents: Int, now: Long = System.currentTimeMillis()): Entry? {
    prune(now)
    var found: Entry? = null
    for (e in entries) {
      if (e.channel == channel && e.amountCents == amountCents) found = e
    }
    return found
  }

  @Synchronized
  fun record(
    channel: String,
    amountCents: Int,
    direction: PayDirection,
    source: Source,
    now: Long = System.currentTimeMillis(),
  ) {
    prune(now)
    entries.addLast(Entry(channel, amountCents, direction, source, now))
    while (entries.size > 32) entries.removeFirst()
  }

  /** 手动识屏让位：同渠道同金额最近已经被自动路径处理过（弹岛或静默入账都算）。 */
  fun autoAlreadyHandled(channel: String, amountCents: Int, now: Long = System.currentTimeMillis()): Boolean =
    recent(channel, amountCents, now)?.source == Source.AUTO

  /** 自动路径让位：同渠道同金额刚被手动识屏接管，别再把同一张页面记第二遍。 */
  fun manualAlreadyHandled(channel: String, amountCents: Int, now: Long = System.currentTimeMillis()): Boolean =
    recent(channel, amountCents, now)?.source == Source.MANUAL

  @Synchronized
  fun clear() {
    entries.clear()
  }

  private fun prune(now: Long) {
    while (entries.isNotEmpty() && now - entries.first().at > WINDOW_MS) entries.removeFirst()
  }
}
