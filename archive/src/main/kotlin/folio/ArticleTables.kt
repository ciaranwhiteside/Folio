package folio

import org.jsoup.nodes.*

data class TableCell(
    val spans: List<ArticleSpan>,
    val header: Boolean,
    val column: Int,
    val width: Int,
)

data class TableRow(val table: Int, val index: Int, val columns: Int, val cells: List<TableCell>)

// Keep a lazy item per row. Complex layout tables with media stay in the
// general block reader so their images and playback controls remain accessible.
internal fun tableBlocks(table: Element, path: String, id: Int, budget: Int): List<ArticleBlock>? {
    if (
        table.selectFirst("img,video,audio,pre,ul,ol") != null ||
            table.getElementsByTag("table").size != 1
    )
        return null
    val rows = table.getElementsByTag("tr")
    if (rows.isEmpty() || rows.size > budget - 1) return null
    val occupied = IntArray(48)
    var columns = 0
    val result = mutableListOf<ArticleBlock>()
    table
        .children()
        .firstOrNull { it.normalName() == "caption" }
        ?.let { result += ArticleBlock("figcaption", cellSpans(it, path), anchor = it.id()) }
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
            cells += TableCell(cellSpans(cell, path), cell.normalName() == "th", col, width)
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
            ArticleBlock("tr", spans, anchor = anchor, row = TableRow(id, index, columns, cells))
    }
    return result
}

private fun cellSpans(cell: Element, path: String): List<ArticleSpan> = buildList {
    fun visit(n: Node, href: String?, depth: Int) {
        if (depth > 96) return
        when (n) {
            is TextNode -> add(ArticleSpan(n.text(), href))
            is Element -> {
                if ((n.normalName() == "br" || n.isBlock) && isNotEmpty()) add(ArticleSpan("\n"))
                val link = if (n.normalName() == "a") localReference(path, n.attr("href")) else href
                for (child in n.childNodes()) visit(child, link, depth + 1)
            }
        }
    }
    visit(cell, null, 0)
}
