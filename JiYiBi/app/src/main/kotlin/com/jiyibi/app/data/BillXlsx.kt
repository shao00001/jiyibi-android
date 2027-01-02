package com.jiyibi.app.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 极简 XLSX 读取器：只做一件事——把工作簿的第一个工作表读成「二维字符串表」，
 * 供 [BillCsv] 复用同一套表头识别与交易解析。
 *
 * 不依赖第三方库，直接用 `java.util.zip` + DOM：
 * - 支持 sharedStrings（`t="s"` 的索引引用）与 inlineStr（`t="inlineStr"`）；
 * - 富文本 `<si><r><t>…</t></r></si>` 会把各段 `<t>` 拼起来；
 * - 数值单元格（日期序列、金额）原样保留为字符串，由 `BillCsv.parseTime/parseAmount` 解释；
 * - 忽略样式、公式、图表等与账单无关的内容，并对解压大小做上限保护。
 *
 * 纯 JVM 实现（无 Android 依赖），方便单元测试直接跑。
 */
internal object BillXlsx {

  /** ZIP 魔数：普通/空/跨卷包。xlsx 本质就是 zip。 */
  fun isZip(bytes: ByteArray): Boolean =
    bytes.size >= 4 &&
      bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
      (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())

  /** 解析 xlsx 字节流为行列表；不是 xlsx（或没有工作表）时返回 null。 */
  fun rows(bytes: ByteArray): List<List<String>>? {
    val entries = readXmlEntries(bytes) ?: return null
    val shared = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
    val sheetKey = entries.keys
      .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
      .minByOrNull { it.length } ?: return null
    return parseSheet(entries.getValue(sheetKey), shared)
  }

  private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
  private const val MAX_TOTAL_BYTES = 48 * 1024 * 1024
  private const val MAX_ENTRIES = 256

  private fun readXmlEntries(bytes: ByteArray): Map<String, ByteArray>? {
    return try {
      val out = HashMap<String, ByteArray>()
      var total = 0L
      var count = 0
      ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
        while (true) {
          val e = zis.nextEntry ?: break
          count++
          if (count > MAX_ENTRIES) return null
          val name = e.name
          val wanted = name == "xl/sharedStrings.xml" ||
            (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
          if (!e.isDirectory && wanted) {
            val buf = readLimited(zis, MAX_ENTRY_BYTES) ?: return null
            total += buf.size
            if (total > MAX_TOTAL_BYTES) return null
            out[name] = buf
          }
          zis.closeEntry()
        }
      }
      out
    } catch (_: Exception) {
      null
    }
  }

  private fun readLimited(zis: ZipInputStream, limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
      val n = zis.read(buf)
      if (n < 0) break
      total += n
      if (total > limit) return null
      out.write(buf, 0, n)
    }
    return out.toByteArray()
  }

  private fun newBuilder() = DocumentBuilderFactory.newInstance().apply {
    isNamespaceAware = true
    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    runCatching { isExpandEntityReferences = false }
  }.newDocumentBuilder()

  private fun parseSharedStrings(xml: ByteArray): List<String> {
    return try {
      val doc = newBuilder().parse(ByteArrayInputStream(xml))
      val sis = doc.getElementsByTagNameNS("*", "si")
      val list = ArrayList<String>(sis.length)
      for (i in 0 until sis.length) {
        list.add(textOf(sis.item(i)))
      }
      list
    } catch (_: Exception) {
      emptyList()
    }
  }

  /** 取节点内所有 `<t>` 的文本（普通字符串一个 `<t>`，富文本多个 `<t>`）。 */
  private fun textOf(node: Node): String {
    val el = node as? Element ?: return ""
    val ts = el.getElementsByTagNameNS("*", "t")
    if (ts.length == 0) return ""
    val sb = StringBuilder()
    for (i in 0 until ts.length) {
      sb.append(ts.item(i).textContent ?: "")
    }
    return sb.toString()
  }

  private fun parseSheet(xml: ByteArray, shared: List<String>): List<List<String>>? {
    return try {
      val doc = newBuilder().parse(ByteArrayInputStream(xml))
      val rowEls = doc.getElementsByTagNameNS("*", "row")
      val rows = ArrayList<List<String>>(rowEls.length)
      for (i in 0 until rowEls.length) {
        val rowEl = rowEls.item(i) as? Element ?: continue
        val cells = HashMap<Int, String>()
        var next = 0
        val children = rowEl.childNodes
        for (j in 0 until children.length) {
          val c = children.item(j) as? Element ?: continue
          val ln = c.localName ?: c.tagName
          if (ln != "c") continue
          val ref = c.getAttribute("r")
          val col = colIndex(ref).let { if (it >= 0) it else next }
          next = col + 1
          cells[col] = cellText(c, shared)
        }
        if (cells.isEmpty()) {
          rows.add(emptyList())
        } else {
          val max = cells.keys.maxOrNull() ?: 0
          val line = ArrayList<String>(max + 1)
          for (k in 0..max) line.add(cells[k] ?: "")
          rows.add(line)
        }
      }
      if (rows.isEmpty()) null else rows
    } catch (_: Exception) {
      null
    }
  }

  private fun cellText(c: Element, shared: List<String>): String {
    return when (c.getAttribute("t")) {
      "s" -> {
        val idx = firstChildText(c, "v").trim().toIntOrNull()
        if (idx != null && idx in shared.indices) shared[idx] else ""
      }
      "inlineStr" -> textOf(c)
      else -> firstChildText(c, "v")
    }
  }

  private fun firstChildText(parent: Element, localName: String): String {
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val n = children.item(i) as? Element ?: continue
      if ((n.localName ?: n.tagName) == localName) return n.textContent ?: ""
    }
    return ""
  }

  /** "C5" → 列索引 2；没有列引用（如 `r` 缺失）返回 -1。 */
  private fun colIndex(ref: String): Int {
    var n = 0
    var seen = false
    for (ch in ref) {
      if (ch in 'A'..'Z') {
        n = n * 26 + (ch - 'A' + 1)
        seen = true
      } else if (ch in 'a'..'z') {
        n = n * 26 + (ch - 'a' + 1)
        seen = true
      } else {
        break
      }
    }
    return if (seen) n - 1 else -1
  }
}
