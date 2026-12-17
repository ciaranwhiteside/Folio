package folio

import org.jsoup.nodes.*

data class TableCell(
    val spans: List<ArticleSpan>,
    val header: Boolean,
    val column: Int,
    val width: Int,
)

data class TableRow(val table: Int, val index: Int, val columns: Int, val cells: List<TableCell>, val pinFirst: Boolean = false)

// Pin only rectangular data tables. A spanning label can otherwise obscure adjacent values.
fun Element.hasRowLabels(): Boolean {
    if (hasClass("infobox") || attr("role") in listOf("presentation", "none") ||
        parent()?.closest("table") != null ||
        selectFirst("table table, [rowspan], [colspan], img, video, audio, pre, ul, ol") != null) return false
    val rows = getElementsByTag("tr")
    val width = rows.firstOrNull()?.childrenSize() ?: return false
    if (width !in 3..48 || rows.size < 2) return false
    var hasData = false
    for ((index, row) in rows.withIndex()) {
        if (row.childrenSize() != width) return false
        val first = row.child(0)
        if (first.normalName() !in listOf("td", "th") || first.text().length > 100) return false
        if (index == 0 && row.children().any { it.normalName() != "th" }) return false
        if (index > 0 && row.child(1).normalName() == "td") hasData = true
    }
    return hasData
}

// Keep a lazy item per row. Complex layout tables with media stay in the
// general block reader so their images and playback controls remain accessible.
internal fun tableBlocks(table: Element, path: String, id: Int, budget: Int, notes: Map<String, String>): List<ArticleBlock>? {
    if (
        table.selectFirst("img,video,audio,pre,ul,ol") != null ||
            table.getElementsByTag("table").size != 1
    )
        return null
    val rows = table.getElementsByTag("tr")
    if (rows.isEmpty() || rows.size > budget - 1) return null
    val pinFirst = table.hasRowLabels()
    val occupied = IntArray(48)
    var columns = 0
    val result = mutableListOf<ArticleBlock>()
    table
        .children()
        .firstOrNull { it.normalName() == "caption" }
        ?.let { result += ArticleBlock("figcaption", cellSpans(it, path, notes), anchor = it.id()) }
    val data = mutableListOf<List<TableCell>>()
    for ((index, row) in rows.withIndex()) {
        val cells = mutableListOf<TableCell>()
        var col = 0
        for (cell in row.children()) {
            if (cell.normalName() !in listOf("td", "th")) continue
            while (col < occupied.size && occupied[col] > index) col++
            val width = cell.attr("colspan").toIntOrNull() ?: 1
            if (width !in 1..occupied.size - col) return null
            val height = cell.attr("rowspan").toIntOrNull() ?: 1
            if (height !in 0..12000) return null
            for (c in col until col + width) {
                if (occupied[c] > index) return null
                occupied[c] = if (height == 0) rows.size else index + height
            }
            cells += TableCell(cellSpans(cell, path, notes), cell.normalName() == "th", col, width)
            col += width
        }
        columns = maxOf(columns, col)
        data += cells
    }
    if (columns < 2) return null
    for ((index, cells) in data.withIndex()) {
        val spans = buildList {
            for (cell in cells) {
                if (isNotEmpty()) add(ArticleSpan(" · "))
                addAll(cell.spans)
            }
        }
        val row = rows[index]
        val anchor = row.id().ifBlank { row.selectFirst("[id]")?.id().orEmpty() }
        result +=
            ArticleBlock("tr", spans, anchor = anchor, row = TableRow(id, index, columns, cells, pinFirst))
    }
    return result
}

private fun cellSpans(cell: Element, path: String, notes: Map<String, String>): List<ArticleSpan> = buildList {
    fun visit(n: Node, href: String?, depth: Int) {
        if (depth > 96) return
        when (n) {
            is TextNode -> add(ArticleSpan(n.text(), href,
                if (href != null && href.startsWith("$path#")) notes[href.substringAfter('#')] else null))
            is Element -> {
                if ((n.normalName() == "br" || n.isBlock) && isNotEmpty()) add(ArticleSpan("\n"))
                val link = if (n.normalName() == "a") localReference(path, n.attr("href")) else href
                for (child in n.childNodes()) visit(child, link, depth + 1)
            }
        }
    }
    visit(cell, null, 0)
}
