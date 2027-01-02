package com.jiyibi.app.data

import com.jiyibi.app.data.fixtures.EvidenceLevel
import com.jiyibi.app.data.fixtures.FixtureExpect
import com.jiyibi.app.data.fixtures.Outcome
import com.jiyibi.app.data.fixtures.ParseFixture
import com.jiyibi.app.data.fixtures.SourceType
import com.jiyibi.app.data.fixtures.allFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fixture 回归框架：遍历 [allFixtures]，按来源类型调用现有公开解析 API，
 * 断言期望结果；统计并打印汇总（实测 / 参考 / 分来源 / 失败 / knownGap / 待补规则）。
 *
 * 注意：测试运行在 JVM（android.jar 为 stub），因此只走纯 Kotlin 解析 API，
 * 不调用 org.json / Context / SharedPreferences。
 *
 * knownGap 样本：现有解析器已知不满足，按 xfail 单列，不导致整体失败；
 * 非 knownGap 的失败样本必须为 0，否则断言失败。
 */
class ParseFixturesTest {

  /** 归一化后的实际解析结果，便于与 [FixtureExpect] 逐字段比对。 */
  private data class Actual(
    val outcome: Outcome,
    val amountCents: Int?,
    val direction: PayDirection?,
    val merchant: String?,
    val peer: String?,
    val incomeType: String?,
    val channelDetail: String?,
    val isRefund: Boolean?,
  )

  private fun eventToActual(ev: PayEvent?): Actual {
    if (ev == null) {
      return Actual(Outcome.NULL, null, null, null, null, null, null, null)
    }
    val outcome = when {
      ev.isRefund -> Outcome.REFUND
      ev.direction == PayDirection.IGNORE -> Outcome.IGNORE
      ev.direction == PayDirection.EXPENSE -> Outcome.EXPENSE
      ev.direction == PayDirection.INCOME -> Outcome.INCOME
      ev.direction == PayDirection.TRANSFER -> Outcome.TRANSFER
      else -> Outcome.IGNORE
    }
    return Actual(
      outcome = outcome,
      amountCents = ev.amountCents,
      direction = ev.direction,
      merchant = ev.merchant,
      peer = ev.peer,
      incomeType = ev.incomeType,
      channelDetail = ev.channelDetail,
      isRefund = ev.isRefund,
    )
  }

  private fun evaluate(f: ParseFixture): Actual {
    val inp = f.input
    return when (f.source) {
      SourceType.NOTIFY_WECHAT, SourceType.NOTIFY_ALIPAY, SourceType.NOTIFY_OTHER -> {
        val parts = listOf(inp.title, inp.text, inp.bigText, inp.subText) + inp.lines
        eventToActual(NotifyParser.parse(inp.pkg, parts))
      }
      SourceType.SCREEN_PAY_PAGE -> {
        val sp = WeChatPayScreen.parse(inp.pageLines, inp.pageMerchant)
        Actual(
          outcome = if (sp == null) Outcome.NULL else Outcome.EXPENSE,
          amountCents = sp?.amountCents,
          direction = null,
          merchant = sp?.merchant,
          peer = sp?.peer,
          incomeType = null,
          channelDetail = null,
          isRefund = null,
        )
      }
      SourceType.INCOME_PAGE -> {
        val sp = WeChatPayScreen.parseIncome(inp.pageLines)
        Actual(
          outcome = if (sp == null) Outcome.NULL else Outcome.INCOME,
          amountCents = sp?.amountCents,
          direction = null,
          merchant = null,
          peer = sp?.peer,
          incomeType = null,
          channelDetail = null,
          isRefund = null,
        )
      }
      SourceType.MANUAL_SCREEN -> {
        val mp = ManualPayScreen.parse(inp.pageLines)
        val outcome = when (mp?.direction) {
          null -> Outcome.NULL
          PayDirection.INCOME -> Outcome.INCOME
          PayDirection.TRANSFER -> Outcome.TRANSFER
          PayDirection.EXPENSE -> Outcome.EXPENSE
          PayDirection.IGNORE -> Outcome.IGNORE
        }
        Actual(
          outcome = outcome,
          amountCents = mp?.amountCents,
          direction = mp?.direction,
          merchant = null,
          peer = mp?.peer,
          incomeType = null,
          channelDetail = null,
          isRefund = null,
        )
      }
    }
  }

  /** 返回期望与实际的差异字段列表；空列表表示通过。 */
  private fun diff(exp: FixtureExpect, act: Actual): List<String> {
    val out = mutableListOf<String>()
    if (exp.outcome != act.outcome) out += "outcome 期望=${exp.outcome} 实际=${act.outcome}"
    exp.amountCents?.let { if (it != act.amountCents) out += "amountCents 期望=$it 实际=${act.amountCents}" }
    exp.direction?.let { if (it != act.direction) out += "direction 期望=$it 实际=${act.direction}" }
    exp.merchant?.let { if (it != act.merchant) out += "merchant 期望=\"$it\" 实际=\"${act.merchant}\"" }
    exp.peer?.let { if (it != act.peer) out += "peer 期望=\"$it\" 实际=\"${act.peer}\"" }
    exp.incomeType?.let { if (it != act.incomeType) out += "incomeType 期望=\"$it\" 实际=\"${act.incomeType}\"" }
    exp.channelDetail?.let { if (it != act.channelDetail) out += "channelDetail 期望=\"$it\" 实际=\"${act.channelDetail}\"" }
    exp.isRefund?.let { if (it != act.isRefund) out += "isRefund 期望=$it 实际=${act.isRefund}" }
    return out
  }

  private fun rate(pass: Int, total: Int): String =
    if (total == 0) "—" else String.format("%.1f%%", pass * 100.0 / total)

  @Test
  fun `fixtures 回归解析并打印汇总`() {
    val results = allFixtures.map { f -> f to evaluate(f) }
    val withDiff = results.map { (f, a) -> Triple(f, a, diff(f.expect, a)) }
    val pass = withDiff.filter { it.third.isEmpty() }
    val fail = withDiff.filter { it.third.isNotEmpty() }
    val gap = fail.filter { it.first.knownGap }
    val realFail = fail.filter { !it.first.knownGap }

    val realAll = allFixtures.filter { it.evidence == EvidenceLevel.REAL_DEVICE }
    val refAll = allFixtures.filter { it.evidence == EvidenceLevel.REFERENCE_UNTESTED }
    val realPass = pass.count { it.first.evidence == EvidenceLevel.REAL_DEVICE }
    val refPass = pass.count { it.first.evidence == EvidenceLevel.REFERENCE_UNTESTED }

    println("===== ParseFixtures 回归汇总 =====")
    println("fixture 总数: ${allFixtures.size}")
    println("已真机实测: n=${realAll.size} 通过=$realPass 通过率=${rate(realPass, realAll.size)}")
    println("参考样本未实测: n=${refAll.size} 通过=$refPass 通过率=${rate(refPass, refAll.size)}")
    println("合计: n=${allFixtures.size} 通过=${pass.size} 通过率=${rate(pass.size, allFixtures.size)}")
    println()

    println("----- 按来源类型分组 -----")
    SourceType.entries.forEach { type ->
      val group = allFixtures.filter { it.source == type }
      val gReal = group.filter { it.evidence == EvidenceLevel.REAL_DEVICE }
      val gRef = group.filter { it.evidence == EvidenceLevel.REFERENCE_UNTESTED }
      val gPass = pass.filter { it.first.source == type }
      val gRealPass = gPass.count { it.first.evidence == EvidenceLevel.REAL_DEVICE }
      val gRefPass = gPass.count { it.first.evidence == EvidenceLevel.REFERENCE_UNTESTED }
      println(
        "[$type] 实测 ${gRealPass}/${gReal.size} · 参考 ${gRefPass}/${gRef.size} · " +
          "通过率=${rate(gPass.size, group.size)}",
      )
    }
    println()

    if (gap.isNotEmpty()) {
      println("----- knownGap（xfail，已知缺口，不导致整体失败） -----")
      gap.forEach { (f, _, d) ->
        println("  ${f.id} | ${f.scene} | 期望=${f.expect.outcome} | 实际差异: ${d.joinToString("; ")} | 原因: ${f.note}")
      }
      println()
    }

    if (realFail.isNotEmpty()) {
      println("----- 待补规则（非 knownGap 失败，必须修复或修正 fixture 期望） -----")
      realFail.forEach { (f, _, d) ->
        println("  ${f.id} | ${f.scene} | 期望=${f.expect.outcome} | 实际差异: ${d.joinToString("; ")} | 原因: ${f.expect.ignoreReason.ifBlank { f.note }}")
      }
      println()
    } else {
      println("----- 待补规则：除已知缺口外无意外失败 -----")
    }

    val failureReport = realFail.joinToString("\n") { (f, _, d) ->
      "${f.id} | ${f.scene} | ${d.joinToString("; ")}"
    }
    assertTrue("非 knownGap 的 fixture 失败样本必须为 0:\n$failureReport", realFail.isEmpty())
  }

  @Test
  fun `结构性：fixture id 唯一`() {
    val ids = allFixtures.map { it.id }
    assertEquals("id 存在重复", ids.size, ids.distinct().size)
  }

  @Test
  fun `结构性：证据等级与来源类型合法`() {
    allFixtures.forEach { f ->
      assertTrue("${f.id} 证据等级非法", f.evidence in EvidenceLevel.entries)
      assertTrue("${f.id} 来源类型非法", f.source in SourceType.entries)
    }
  }

  @Test
  fun `结构性：每种来源类型至少一条样本`() {
    SourceType.entries.forEach { type ->
      assertTrue("来源类型 $type 没有 fixture", allFixtures.any { it.source == type })
    }
  }

  @Test
  fun `结构性：fixture 文本已脱敏（不含真实完整姓名）`() {
    val forbidden = listOf("李明航", "季明航")
    allFixtures.forEach { f ->
      val inp = f.input
      val haystack = listOf(
        inp.pkg, inp.title, inp.text, inp.bigText, inp.subText,
      ) + inp.lines + inp.pageLines
      forbidden.forEach { name ->
        assertFalse("${f.id} 仍含未脱敏姓名 $name", haystack.any { it.contains(name) })
      }
    }
  }

  @Test
  fun `结构性：fixture 数量不少于 30 条`() {
    assertTrue("fixture 数量=${allFixtures.size}，少于 30", allFixtures.size >= 30)
  }
}
