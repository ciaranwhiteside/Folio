import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import folio.Landscape
import folio.LocalCover

private object DesktopCovers {
    private val topics = setOf("wikipedia", "gutenberg", "ted", "wikivoyage", "wiktionary", "library")
    private val images = topics.flatMap { listOf(it, it + "_wide") }.associateWith { name ->
        lazy {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/covers/topic_$name.webp")).use { it.readBytes() }
            org.jetbrains.skia.Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
        }
    }
    fun get(theme: String, wide: Boolean) = images[if (wide) theme + "_wide" else theme]?.value
}

@Composable
internal fun WithDesktopCovers(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCover provides { theme, modifier, wide ->
        val image = remember(theme, wide) { DesktopCovers.get(theme, wide) }
        if (image == null) Landscape(theme, modifier)
        else Image(image, null, modifier, contentScale = ContentScale.Crop)
    }, content = content)
}
