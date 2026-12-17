package io.folio.reader

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*

internal fun decodePhoto(
    source: ArticleSource,
    photo: ArchivePhoto,
    preview: Boolean = false,
    thumbnail: Boolean = false,
): ImageBitmap? {
    val (type, bytes) = source.resource(photo.path)
    if (!type.startsWith("image/")) return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth !in 1..65536 || options.outHeight !in 1..65536) return null
    with(options) {
        inJustDecodeBounds = false
        inSampleSize = 1
        while (
            maxOf(outWidth, outHeight) / inSampleSize > (if (thumbnail) 320 else if (preview) 960 else 3000) ||
                outWidth.toLong() * outHeight / inSampleSize / inSampleSize >
                    (if (preview) 500000 else 4000000)
        ) inSampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

@Composable
internal fun PhotoViewer(
    source: ArticleSource,
    photos: List<ArchivePhoto>,
    index: Int,
    select: (Int) -> Unit,
    close: () -> Unit,
) {
    Dialog(
        close,
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            Modifier.fillMaxSize(),
            color = Color(0xff081a18),
            contentColor = Color(0xfffbf8ef),
        ) {
            key(index) {
                val photo = photos[index]
                var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
                var loading by remember { mutableStateOf(true) }
                LaunchedEffect(photo) {
                    bitmap =
                        withContext(Dispatchers.IO) {
                            try {
                                decodePhoto(source, photo)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                    loading = false
                }
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                fun toggle() {
                    scale = if (scale > 1f) 1f else 2.5f
                    offset = Offset.Zero
                }
                fun move(delta: Int) {
                    if (index + delta in photos.indices) select(index + delta)
                }
                Column(Modifier.safeDrawingPadding().padding(vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(close) { Icon(Icons.Outlined.Close, "Close images") }
                        Text(
                            "Image ${index+1} of ${photos.size}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        folio.GalleryButton(remember(photos) { photos.map { it.caption } }, index, select) { i ->
                            withContext(Dispatchers.IO) { decodePhoto(source, photos[i], thumbnail = true) }
                        }
                        IconButton(::toggle, enabled = bitmap != null) {
                            if (scale > 1) Icon(Icons.Outlined.ZoomOut, "Reset zoom")
                            else Icon(Icons.Outlined.ZoomIn, "Zoom in")
                        }
                    }
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().weight(1f).graphicsLayer { clip = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        val w = constraints.maxWidth
                        val h = constraints.maxHeight
                        val image = bitmap
                        if (loading) CircularProgressIndicator(color = Color(0xff8ee2bd))
                        else if (image == null)
                            Text("Image unavailable in this archive", Modifier.padding(24.dp))
                        else {
                            val bounds = ReaderZoom(w, h, image.width, image.height)
                            LaunchedEffect(w, h, image) { offset = bounds.offset(offset, scale, scale) }
                            var drag by remember { mutableFloatStateOf(0f) }
                            val state = rememberTransformableState { focus, zoom, pan, _ ->
                                val next = (scale * zoom).coerceIn(1f, 6f)
                                offset = bounds.offset(offset, scale, next, focus, pan)
                                scale = next
                                if (scale == 1f && zoom == 1f) drag += pan.x else drag = 0f
                            }
                            LaunchedEffect(state.isTransformInProgress) {
                                if (!state.isTransformInProgress) {
                                    if (kotlin.math.abs(drag) > w * .16f)
                                        move(if (drag < 0) 1 else -1)
                                    drag = 0f
                                }
                            }
                            Image(
                                image,
                                photo.caption.ifBlank { "Image ${index+1}" },
                                Modifier.fillMaxSize()
                                    .pointerInput(w, h, image) {
                                        detectTapGestures(onDoubleTap = { point ->
                                            val next = if (scale > 1f) 1f else 2.5f
                                            offset = bounds.offset(offset, scale, next, point)
                                            scale = next
                                        })
                                    }
                                    .transformable(state)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x + drag * .35f
                                        translationY = offset.y
                                    },
                            )
                        }
                    }
                    if (photo.caption.isNotBlank())
                        Text(
                            photo.caption,
                            Modifier.padding(22.dp, 12.dp)
                                .heightIn(max = 128.dp)
                                .verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton({ move(-1) }, enabled = index > 0) {
                            Icon(Icons.Outlined.ChevronLeft, "Previous image")
                        }
                        LinearProgressIndicator(
                            { (index + 1f) / photos.size },
                            Modifier.weight(1f).padding(horizontal = 14.dp),
                            color = Color(0xff8ee2bd),
                            trackColor = Color(0xff324b44),
                        )
                        IconButton({ move(1) }, enabled = index < photos.lastIndex) {
                            Icon(Icons.Outlined.ChevronRight, "Next image")
                        }
                    }
                }
            }
        }
    }
}
