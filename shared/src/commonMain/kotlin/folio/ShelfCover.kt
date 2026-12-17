package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
internal fun ShelfPin(book: Book, pinned: Boolean, pin: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(pin, modifier) {
        Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
            (if (pinned) "Unpin " else "Pin ") + book.title,
            Modifier.size(20.dp).selectionMotion(pinned))
    }
}

@Composable
internal fun ShelfCover(book: Book, pinned: Boolean, pin: () -> Unit) {
    val kind = book.shelfKind()
    val scene = when (kind) {
        ShelfKind.Guide -> book.id
        ShelfKind.Map -> "maps"
        ShelfKind.Archive -> topicCover(book.title)
        else -> null
    }
    Box(Modifier.fillMaxWidth().height(104.dp).clipToBounds()) {
        if (scene != null) Landscape(scene, Modifier.matchParentSize(), true)
        else {
            val (base, thread) = when (kind) {
                ShelfKind.Pdf -> Color(0xff71352f) to Color(0xffffbb84)
                ShelfKind.Epub -> Color(0xff30365e) to Color(0xffb4d6fa)
                else -> Color(0xff124a43) to Color(0xff8be3c0)
            }
            Box(Modifier.matchParentSize().drawWithCache {
                val w = size.width
                val h = size.height
                val crest = .5f + (book.title.hashCode() and 31) / 120f
                val lines = List(25) { i ->
                    val t = i / 24f
                    Path().apply {
                        moveTo(0f, h * (1.02f + t))
                        cubicTo(w * .45f, h * (1f - t), w * crest, h * (1.6f * t - .9f), w, h * (1.1f - t))
                    }
                }
                val pen = Stroke(1.dp.toPx())
                onDrawBehind {
                    drawRect(base)
                    lines.forEach { drawPath(it, thread, alpha = .6f, style = pen) }
                }
            })
            Text(kind.label, Modifier.align(Alignment.CenterStart).padding(start = 22.dp),
                fontFamily = LocalDisplay.current, color = Color.White, fontSize = 26.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        val color = if (pinned) Color(0xffffd589) else Color(0xaa081c19)
        androidx.compose.runtime.CompositionLocalProvider(
            LocalContentColor provides if (pinned) Color(0xff082a23) else Color.White
        ) {
            ShelfPin(book, pinned, pin, Modifier.align(Alignment.TopEnd).padding(6.dp).background(color, CircleShape))
        }
    }
}
