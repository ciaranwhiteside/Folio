import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import kotlinx.coroutines.*
import java.io.File
import folio.*

private val imageDispatcher = Dispatchers.IO.limitedParallelism(2)

internal suspend fun articleImage(file: File, src: String, maxEdge: Int = Int.MAX_VALUE): ImageBitmap? =
    withContext(imageDispatcher) {
        try {
            val bytes = file.source { it.resource(src).second }
            org.jetbrains.skia.Image.makeFromEncoded(bytes).use { image ->
                require(image.width.toLong() * image.height <= 16_000_000)
                val factor = maxEdge.toFloat() / maxOf(image.width, image.height)
                if (factor >= 1f) image.toComposeImageBitmap()
                else {
                    val w = (image.width * factor).toInt().coerceAtLeast(1)
                    val h = (image.height * factor).toInt().coerceAtLeast(1)
                    org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { surface ->
                        surface.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()))
                        surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

@Composable
internal fun ArticlePhoto(file: File, pictures: List<ArticleBlock>, index: Int, select: (Int) -> Unit, close: () -> Unit) {
    val captions = remember(pictures) { pictures.map { it.caption.ifBlank { it.text } } }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        key(index) {
            val alt = captions[index]
            var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
            var loading by remember { mutableStateOf(true) }
            LaunchedEffect(index) {
                bitmap = articleImage(file, pictures[index].image!!)
                loading = false
            }
            var scale by remember { mutableFloatStateOf(1f) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(index) { focus.requestFocus() }
            val shortcuts = Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.isCtrlPressed ||
                    event.isMetaPressed || event.isAltPressed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.PageUp -> if (index > 0) select(index - 1)
                    Key.DirectionRight, Key.PageDown -> if (index < pictures.lastIndex) select(index + 1)
                    Key.MoveHome -> select(0)
                    Key.MoveEnd -> select(pictures.lastIndex)
                    Key.Equals, Key.Plus, Key.NumPadAdd -> scale = (scale + .5f).coerceAtMost(5f)
                    Key.Minus, Key.NumPadSubtract -> scale = (scale - .5f).coerceAtLeast(1f)
                    Key.Zero, Key.NumPad0 -> scale = 1f
                    Key.Escape -> close()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }.focusable()
            Surface(shortcuts, color = Color(0xff091b19), contentColor = Color.White) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ select(index - 1) }, enabled = index > 0) { Icon(Icons.Outlined.ChevronLeft, "Previous image") }
                        Text("Image ${index + 1} of ${pictures.size}", Modifier.weight(1f))
                        GalleryButton(captions, index, select) { articleImage(file, pictures[it].image!!, 320) }
                        IconButton({ select(index + 1) }, enabled = index < pictures.lastIndex) { Icon(Icons.Outlined.ChevronRight, "Next image") }
                    }
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bitmap = bitmap
                        if (bitmap == null) {
                            if (loading) CircularProgressIndicator() else Text("Image unavailable in this archive")
                            return@BoxWithConstraints
                        }
                        val w =
                            minOf(
                                maxWidth,
                                maxHeight * bitmap.width.toFloat() / bitmap.height.toFloat(),
                            ) * scale
                        Box(
                            Modifier.horizontalScroll(rememberScrollState())
                                .verticalScroll(rememberScrollState())
                        ) {
                            Image(
                                bitmap,
                                alt,
                                Modifier.width(w)
                                    .aspectRatio(bitmap.width.toFloat() / bitmap.height),
                            )
                        }
                    }
                    if (alt.isNotBlank()) Text(alt, Modifier.fillMaxWidth().heightIn(max = 120.dp)
                        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        TextButton({ scale -= .5f }, enabled = scale > 1f) {
                            Text("−", color = Color.White)
                        }
                        TextButton({ scale = 1f }) {
                            Text("${(scale*100).toInt()}%", color = Color.White)
                        }
                        TextButton({ scale += .5f }, enabled = scale < 5f) {
                            Text("+", color = Color.White)
                        }
                        FilledTonalButton(close) { Text("Done") }
                    }
                }
            }
        }
    }
}
