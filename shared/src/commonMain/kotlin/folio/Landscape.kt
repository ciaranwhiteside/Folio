package folio

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import kotlin.math.*
import kotlin.random.Random

// Pre-rendered covers avoid hundreds of draw calls at launch on Android.
val LocalCover =
    staticCompositionLocalOf<(@Composable (String, Modifier, Boolean) -> Unit)?> { null }

// A seeded illustration. Cache the recorded geometry across recompositions.
@Composable
fun Landscape(theme: String, modifier: Modifier, cover: Boolean? = null) {
    val painter = LocalCover.current
    if (painter != null && cover != null && theme != "maps") {
        painter(theme, modifier, cover)
        return
    }
    Box(
        modifier.drawWithCache {
            val layer = obtainGraphicsLayer()
            layer.record { landscape(theme) }
            onDrawBehind { drawLayer(layer) }
        }
    )
}

fun DrawScope.landscape(theme: String) {
    val r = Random(472)
    val w = size.width
    val h = size.height
    val wide = w > h * 1.25
    if (theme == "maps") {
        drawRect(Color(0xffb9d7a4))
        val side = min(w, h)
        val river =
            Path().apply {
                moveTo(0f, h * .23f)
                cubicTo(w * .45f, -h * .2f, w * .43f, h * 1.1f, w, h * .74f)
            }
        drawPath(river, Color(0xff4597b4), style = Stroke(side * .16f))
        for (i in -2..5) {
            drawLine(
                Color(0xfff5edcd),
                Offset(w * i / 4, 0f),
                Offset(w * (i - 1) / 4, h),
                side * .036f,
            )
            drawLine(
                Color(0xfff5edcd),
                Offset(0f, h * i / 3),
                Offset(w, h * (i + 1) / 3),
                side * .036f,
            )
        }
        val road =
            Path().apply {
                moveTo(0f, h * .86f)
                lineTo(w * .53f, h * .59f)
                lineTo(w * .76f, h * .22f)
                lineTo(w, 0f)
            }
        drawPath(road, Color.White, style = Stroke(side * .1f))
        drawPath(road, Color(0xffecac5f), style = Stroke(side * .065f))
        val p = Offset(w * if (wide) .76f else .52f, h * .38f)
        val pin = Color(0xff994331)
        drawPath(
            Path().apply {
                moveTo(p.x - side * .17f, p.y + side * .1f)
                lineTo(p.x, p.y + side * .36f)
                lineTo(p.x + side * .17f, p.y + side * .1f)
                close()
            },
            pin,
        )
        drawCircle(pin, side * .20f, p)
        drawCircle(Color.White, side * .083f, p)
        return
    }
    val colors =
        when (theme) {
            "earth" ->
                listOf(0xff28675d, 0xff91d6b3, 0xffffe4a1, 0xff5b9886, 0xff296c62, 0xff0c3837)
            "sea" -> listOf(0xff125a98, 0xff39b9cc, 0xffb3f6e2, 0xff2b94ae, 0xff125686, 0xff092e61)
            "past" -> listOf(0xffc34b3b, 0xffff9761, 0xffffdc91, 0xffcb6843, 0xffa43d33, 0xff5f2730)
            else -> listOf(0xff17154b, 0xff7563cf, 0xffffa790, 0xff765796, 0xff473d86, 0xff17183f)
        }.map { Color(it) }
    val (sky, haze, light, far, hill) = colors
    val ink = colors.last()
    val sun = Offset(w * if (wide) .794f else .61f, h * .38f)
    val radius = h * if (wide) .104f else .156f
    drawRect(Brush.verticalGradient(0f to sky, .46f to haze, .72f to light, 1f to hill))
    drawRect(Brush.radialGradient(listOf(light.copy(.5f), Color.Transparent), sun, h * .62f))
    if (theme == "sky") {
        repeat(if (wide) 490 else 45) {
            val x = r.nextFloat() * w
            val y = r.nextFloat() * h * .62f
            val a = r.nextFloat()
            drawCircle(Color.White.copy(.2f + .8f * a), h * (.0009f + .0025f * a), Offset(x, y))
            if (a > .973f) {
                drawLine(Color.White, Offset(x, y - h * .013f), Offset(x, y + h * .013f), h * .002f)
                drawLine(Color.White, Offset(x - h * .009f, y), Offset(x + h * .009f, y), h * .002f)
            }
        }
        if (wide)
            for ((x, y) in listOf(.56f to .25f, .91f to .39f, .37f to .13f)) {
                val start = Offset(w * x, h * y)
                val end = start + Offset(h * .28f, -h * .15f)
                drawLine(
                    Brush.linearGradient(listOf(Color.White, Color.Transparent), start, end),
                    start,
                    end,
                    h * .004f,
                )
            }
    }
    drawCircle(
        Brush.radialGradient(listOf(Color(0xffffebca), Color.Transparent), sun, radius * 2.1f),
        radius * 2.1f,
        sun,
    )
    drawCircle(Color(0xffffefd2), radius, sun)
    fun ridge(y: Float, amplitude: Float, colour: Color, points: Int) {
        val path =
            Path().apply {
                moveTo(0f, h)
                for (i in 0..points) {
                    val x = i.toFloat() / points
                    val peak = abs(x - .72f) + r.nextFloat() * .5f
                    lineTo(w * x, h * (y - amplitude * peak))
                }
                lineTo(w, h)
                close()
            }
        drawPath(path, colour)
    }
    ridge(.69f, .2f, far, 32)
    ridge(.73f, .18f, hill, 19)
    drawRect(Brush.verticalGradient(listOf(light, haze, hill), h * .695f, h), Offset(0f, h * .695f))
    repeat(145) {
        val y = r.nextFloat()
        val x =
            if (it % 2 == 0) sun.x + (r.nextFloat() - .5f) * h * (.12f + y * .36f)
            else r.nextFloat() * w
        drawLine(
            if (it % 2 == 0) Color(0xffffe3b5).copy(.7f) else hill.copy(.38f),
            Offset(x, h * (.7f + y * .3f)),
            Offset(x + w * r.nextFloat() * .064f, h * (.7f + y * .3f)),
            h * .004f,
        )
    }
    fun pine(x: Float, y: Float, height: Float) {
        val p = Path()
        for (i in 0..7) {
            val half = height * (.038f + i * .017f)
            val top = y - height + i * height * .105f
            p.moveTo(x, top)
            p.lineTo(x + half, top + height * .256f)
            p.lineTo(x, top + height * .21f)
            p.lineTo(x - half, top + height * .256f)
            p.close()
        }
        drawPath(p, ink)
        drawLine(ink, Offset(x, y - height * .3f), Offset(x, y), height * .03f)
    }
    for (side in 0..1) {
        val length = if (side == 0) .61f else .19f
        val path = Path()
        for (i in 0..80) {
            val t = i / 80f
            val x = w * if (side == 0) length * t else 1f - length * t
            val y = h * (.76f + t * .235f + .025f * sin(t * 9))
            if (i == 0) path.moveTo(x, h)
            path.lineTo(x, y)
            if (theme != "sea" && theme != "past")
                pine(x, y, h * (1f - t) * (.08f + r.nextFloat() * .32f))
        }
        path.lineTo(w * if (side == 0) length else 1f - length, h)
        drawPath(path, ink)
    }
    if (theme == "past") {
        // A pair of sandstone pyramids above the river.
        fun pyramid(x: Float, y: Float, s: Float) {
            val rock =
                Path().apply {
                    moveTo(x - s, y)
                    lineTo(x, y - s)
                    lineTo(x + s, y)
                    close()
                }
            drawPath(rock, hill)
            drawPath(
                Path().apply {
                    moveTo(x, y - s)
                    lineTo(x - s, y)
                    lineTo(x + s * .23f, y)
                    close()
                },
                Color(0xfff7ad68),
            )
            for (j in 1..10) {
                val d = s * j / 11f
                drawLine(
                    far.copy(.4f),
                    Offset(x - d, y - s + d),
                    Offset(x + .23f * d, y - s + d),
                    s * .016f,
                )
            }
        }
        pyramid(w * (if (wide) .86f else .72f), h * .7f, h * .22f)
        pyramid(w * (if (wide) .68f else .32f), h * .73f, h * .39f)
    }
    if (theme == "sea") {
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xff9ce7de), Color(0xff32b2c1), Color(0xff0d5483), Color(0xff102757))
            )
        )
        repeat(12) {
            val x = w * r.nextFloat()
            drawPath(
                Path().apply {
                    moveTo(x, 0f)
                    lineTo(x + h * .06f, 0f)
                    lineTo(x - h * .44f, h)
                    lineTo(x - h * .52f, h)
                    close()
                },
                Brush.verticalGradient(listOf(light.copy(.24f), Color.Transparent)),
            )
        }
        fun fish(x: Float, y: Float, s: Float) {
            val shape =
                Path().apply {
                    moveTo(x - s, y)
                    quadraticTo(x, y - s * .84f, x + s, y)
                    quadraticTo(x, y + s * .84f, x - s, y)
                    lineTo(x - s * 1.6f, y - s * .41f)
                    lineTo(x - s * 1.6f, y + s * .41f)
                    close()
                }
            drawPath(shape, ink)
            drawCircle(light, s * .048f, Offset(x + s * .52f, y - s * .05f))
        }
        fish(w * (if (wide) .79f else .57f), h * .42f, h * .225f)
        fish(w * (if (wide) .71f else .35f), h * .67f, h * .13f)
        fish(w * (if (wide) .93f else .87f), h * .19f, h * .08f)
        repeat(24) {
            drawCircle(light.copy(.6f), h * .008f, Offset(w * r.nextFloat(), h * r.nextFloat()))
        }
    }
    if (theme == "earth") {
        pine(w * .17f, h * .97f, h * .82f)
        pine(w * .38f, h * .99f, h * .55f)
        pine(w * .95f, h * .92f, h * .6f)
        for ((x, y) in listOf(.56f to .19f, .73f to .25f, .68f to .13f)) {
            val d = h * .04f
            drawPath(
                Path().apply {
                    moveTo(w * x - d, h * y)
                    quadraticTo(w * x - d * .35f, h * y, w * x, h * y + d * .44f)
                    quadraticTo(w * x + d * .35f, h * y, w * x + d, h * y)
                    quadraticTo(w * x + d * .3f, h * y - d * .16f, w * x, h * y + d * .16f)
                    quadraticTo(w * x - d * .3f, h * y - d * .16f, w * x - d, h * y)
                },
                ink,
            )
        }
    }
    if (wide)
        drawRect(
            Brush.horizontalGradient(
                0f to ink.copy(.96f),
                .35f to ink.copy(.81f),
                .72f to Color.Transparent,
            )
        )
}
