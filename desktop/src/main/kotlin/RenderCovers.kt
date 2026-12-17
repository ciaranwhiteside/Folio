import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.*
import folio.landscape
import java.io.File
import javax.imageio.ImageIO

/** Regenerate the Android library artwork from the same drawing code as desktop. */
fun main(args: Array<String>) =
    androidx.compose.ui.window.application {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            render(args)
            exitApplication()
        }
    }

private fun render(args: Array<String>) {
    val directory = File(args.single()).apply { mkdirs() }
    for (theme in listOf("sky", "earth", "past", "sea")) {
        for (wide in listOf(false, true)) {
            val width = if (wide) 1080 else 192
            val height = if (wide) 600 else 192
            val image = ImageBitmap(width, height)
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(image),
                Size(width.toFloat(), height.toFloat()),
            ) {
                landscape(theme)
            }
            val suffix = if (wide) "_wide" else ""
            ImageIO.write(image.toAwtImage(), "png", File(directory, "cover_$theme$suffix.png"))
        }
    }
}
