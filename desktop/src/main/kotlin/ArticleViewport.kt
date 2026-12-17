import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextLayoutResult
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

// A line's first UTF-16 offset survives different line widths and type sizes.
// Keep pixel offsets for images, tables, old positions and gaps between blocks.
internal class ArticleViewport(
    val state: LazyListState,
    saved: String?,
    private val scope: CoroutineScope,
) {
    private class Paragraph(val layout: TextLayoutResult, val gap: Int) {
        var retained: Int? = null

        fun character(y: Int): Int? {
            if (y <= gap) return null
            val line = layout.getLineForVerticalPosition((y - gap).toFloat())
            // Repeated rewraps must not move the anchor back one word each time.
            retained?.let { if (layout.getLineForOffset(it) == line) return it }
            return layout.getLineStart(line)
        }

        fun offset(character: Int): Int {
            val line = layout.getLineForOffset(character.coerceIn(0, layout.layoutInput.text.length))
            // Skia assigns an exact line boundary to the preceding line.
            return gap + layout.getLineTop(line).toInt() + 1
        }
    }

    // Retain only the visible neighbourhood, including the last layout during disposal.
    private val paragraphs = linkedMapOf<Int, Paragraph>()
    private var opening = saved?.split(':')?.takeIf { it.size == 3 }
    private var pending: Job? = null

    fun layout(index: Int, text: TextLayoutResult, gap: Int) {
        val current = Paragraph(text, gap)
        val old = paragraphs.remove(index)
        if (old != null && old.layout.layoutInput.text.text == text.layoutInput.text.text) {
            current.retained = old.retained
        }
        paragraphs[index] = current
        if (paragraphs.size > 64) paragraphs.remove(paragraphs.keys.first())
        if (index != state.firstVisibleItemIndex) return
        val initial = opening
        opening = null
        val y = state.firstVisibleItemScrollOffset
        val character = if (initial?.first()?.toIntOrNull() == index) {
            initial.last().toIntOrNull()?.takeIf { it in 0 until text.layoutInput.text.length }
        } else {
            if (old == null || state.isScrollInProgress ||
                old.layout.size == text.size && old.gap == gap) return
            old.character(y)
        } ?: return
        if (character !in 0 until text.layoutInput.text.length) return
        current.retained = character
        val target = current.offset(character)
        pending?.cancel()
        if (target == y) return
        pending = scope.launch {
            withFrameNanos { }
            if (!state.isScrollInProgress && state.firstVisibleItemIndex == index &&
                state.firstVisibleItemScrollOffset == y) state.scrollToItem(index, target)
        }
    }

    fun position(): String {
        val index = state.firstVisibleItemIndex
        val y = state.firstVisibleItemScrollOffset
        val character = paragraphs[index]?.character(y)
        return if (character == null) "$index:$y" else "$index:$y:$character"
    }
}

@Composable
internal fun SaveArticlePosition(viewport: ArticleViewport, session: PositionSessions.Session?, ref: String) {
    if (session == null) return
    val writer = remember(viewport, session, ref) {
        object {
            private var closed = false
            private var previous: String? = null

            @Synchronized fun save(value: String, final: Boolean) {
                if (closed) return
                closed = final
                if (value == previous) return
                try {
                    session.save(ref, value)
                    previous = value
                } catch (_: IOException) {
                    Desktop.notice.value = "Could not save your reading position. Check available disk space."
                }
            }
        }
    }
    LaunchedEffect(writer) {
        snapshotFlow { viewport.state.isScrollInProgress to viewport.position() }.collectLatest { (moving, _) ->
            if (!moving) {
                delay(600)
                val value = viewport.position()
                withContext(Dispatchers.IO) { writer.save(value, false) }
            }
        }
    }
    DisposableEffect(writer) {
        onDispose { writer.save(viewport.position(), true) }
    }
}
