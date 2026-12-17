package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
internal fun ArticleTableRow(
    row: TableRow,
    scroll: ScrollState,
    zoom: Int,
    annotate: (List<ArticleSpan>) -> AnnotatedString,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val column = maxOf(maxWidth / row.columns, (zoom * 1.6f).dp)
        val wide = column * row.columns > maxWidth
        val pinned = wide && row.pinFirst && maxWidth >= column * 2
        Column {
            if (wide && row.index == 0) {
                Text(
                    "Scroll sideways for all ${row.columns} columns",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                HorizontalScrollbar(
                    rememberScrollbarAdapter(scroll),
                    Modifier.fillMaxWidth().height(12.dp),
                )
            }
            SelectionContainer {
                Row(
                    Modifier.horizontalScroll(scroll)
                        .width(column * row.columns)
                        .height(IntrinsicSize.Min)
                        .background(
                            if (row.index % 2 == 0) colors.surfaceContainerLow else colors.surface
                        )
                ) {
                    var position = 0
                    for (cell in row.cells) {
                        if (cell.column > position)
                            Spacer(Modifier.width(column * (cell.column - position)))
                        val fixed = pinned && cell.column == 0
                        val fill =
                            if (cell.header) colors.primaryContainer
                            else if (fixed) colors.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent
                        Text(
                            annotate(cell.spans),
                            Modifier.then(if (fixed) Modifier.zIndex(1f).offset { IntOffset(scroll.value, 0) } else Modifier)
                                .width(column * cell.width)
                                .fillMaxHeight()
                                .background(fill)
                                .border(.5.dp, colors.outlineVariant)
                                .padding(12.dp),
                            color =
                                if (cell.header) colors.onPrimaryContainer else colors.onSurface,
                            fontWeight =
                                if (cell.header || fixed) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = (zoom * .16f).sp,
                            lineHeight = (zoom * .23f).sp,
                        )
                        position = cell.column + cell.width
                    }
                }
            }
        }
    }
}
