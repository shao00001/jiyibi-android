package com.jiyibi.app.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 自定义分类纯 JVM 单测：校验规则、增删改、上移下移、重命名 / 删除时同步迁移流水与规则。
 * Ledger 是单例，这里不调 init（persist 在无 prefs 时自动跳过），每个用例前后手动把分类重置为默认。
 */
class LedgerCategoryTest {

  @Before
  fun setUp() = reset()

  @After
  fun tearDown() = reset()

  private fun reset() {
    Ledger.txs.clear()
    Ledger.rules.clear()
    Ledger.expenseCategories.clear()
    Ledger.expenseCategories.addAll(Categories.all)
    Ledger.incomeCategories.clear()
    Ledger.incomeCategories.addAll(Categories.income)
  }

  private fun tx(
    id: String,
    category: String,
    kind: TxKind = TxKind.EXPENSE,
    amountCents: Int = 100,
  ) = Tx(
    id = id,
    merchant = "测试商户",
    amountCents = amountCents,
    category = category,
    tag = Tag.MANUAL,
    epochMillis = 1_700_000_000_000L,
    kind = kind,
  )

  @Test
  fun normalizeRejectsEmptyTooLongAndInvalid() {
    assertNull(Ledger.normalizeCategory("", false))
    assertNull(Ledger.normalizeCategory("   ", false))
    assertNull(Ledger.normalizeCategory("一二三四五六七八九十十一十二", false)) // 13 字
    assertNull(Ledger.normalizeCategory("含 空格", false))
    assertNull(Ledger.normalizeCategory("坏@字符", false))
    // 与现有分类重名（忽略大小写 / 前后空白）
    assertNull(Ledger.normalizeCategory(" 网购 ", false))
    // 合法：trim + 允许 · / - —
    assertEquals("宠物", Ledger.normalizeCategory("  宠物  ", false))
    assertEquals("猫·粮", Ledger.normalizeCategory("猫·粮", false))
    // 收支两组互不影响：收入里没有「网购」，可作为收入分类
    assertEquals("网购", Ledger.normalizeCategory("网购", true))
  }

  @Test
  fun addCategoryAppendsAndRejectsDuplicate() {
    assertTrue(Ledger.addCategory("宠物", false))
    assertEquals("宠物", Ledger.expenseCategories.last())
    assertFalse(Ledger.addCategory("宠物", false))
    assertFalse(Ledger.expenseCategories.contains("宠物").not())

    assertTrue(Ledger.addCategory("稿费", true))
    assertEquals("稿费", Ledger.incomeCategories.last())
    assertFalse(Ledger.incomeCategories.contains("宠物"))
  }

  @Test
  fun renameMigratesExpenseTransactionsAndRulesOnly() {
    val expTx = tx("t1", "网购")
    val incomeTx = tx("t2", "网购", kind = TxKind.INCOME)
    val expRule = Rule("拼多多", "网购", hits = 3, enabled = true, income = false)
    val incomeRule = Rule("拼多多", "网购", hits = 1, enabled = true, income = true)
    Ledger.txs.addAll(listOf(expTx, incomeTx))
    Ledger.rules.addAll(listOf(expRule, incomeRule))

    assertTrue(Ledger.renameCategory("网购", "线上购物", false))

    assertTrue(Ledger.expenseCategories.contains("线上购物"))
    assertFalse(Ledger.expenseCategories.contains("网购"))
    // 支出流水与支出规则迁移，收入流水 / 收入规则不动
    assertEquals("线上购物", Ledger.txs.first { it.id == "t1" }.category)
    assertEquals("网购", Ledger.txs.first { it.id == "t2" }.category)
    assertEquals("线上购物", Ledger.rules.first { !it.income }.category)
    assertEquals("网购", Ledger.rules.first { it.income }.category)

    // 改成自己（大小写无关）不报错；不存在的旧名返回 false；与已有分类冲突返回 false
    assertTrue(Ledger.renameCategory("线上购物", "线上购物", false))
    assertFalse(Ledger.renameCategory("不存在", "别的", false))
    assertFalse(Ledger.renameCategory("线上购物", "交通", false))
  }

  @Test
  fun deleteMigratesToOtherAndProtectsOther() {
    Ledger.txs.add(tx("t1", "娱乐"))
    Ledger.rules.add(Rule("电影院", "娱乐", hits = 2, enabled = true, income = false))

    assertTrue(Ledger.deleteCategory("娱乐", false))
    assertFalse(Ledger.expenseCategories.contains("娱乐"))
    assertEquals("其他", Ledger.txs.first { it.id == "t1" }.category)
    assertEquals("其他", Ledger.rules.first().category)

    // 保底分类「其他」不可删
    assertFalse(Ledger.deleteCategory("其他", false))
    assertTrue(Ledger.expenseCategories.contains("其他"))
    // 不存在的分类
    assertFalse(Ledger.deleteCategory("不存在", false))
  }

  @Test
  fun deleteRefusesLastRemainingCategory() {
    val list = Ledger.expenseCategories
    Ledger.expenseCategories.clear()
    Ledger.expenseCategories.add("其他")
    assertFalse(Ledger.deleteCategory("其他", false))
    // 即便列表里只剩一个非「其他」项，也不允许删到空
    Ledger.expenseCategories.clear()
    Ledger.expenseCategories.add("唯一")
    assertFalse(Ledger.deleteCategory("唯一", false))
    assertEquals(1, Ledger.expenseCategories.size)

    list.clear()
  }

  @Test
  fun moveCategorySwapsWithinBounds() {
    val first = Ledger.expenseCategories.first()
    // 第一项上移失败，第二项下移可以
    assertFalse(Ledger.moveCategory(first, false, -1))
    val second = Ledger.expenseCategories[1]
    assertTrue(Ledger.moveCategory(second, false, -1))
    assertEquals(second, Ledger.expenseCategories.first())
    assertEquals(first, Ledger.expenseCategories[1])
    // 下移到末尾后再下移失败
    assertTrue(Ledger.moveCategory(second, false, 1))
    assertEquals(second, Ledger.expenseCategories[1])
    val last = Ledger.expenseCategories.last()
    assertFalse(Ledger.moveCategory(last, false, 1))
    assertFalse(Ledger.moveCategory("不存在", false, 1))
  }
}
