package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.delay

internal data class MapFix(val point: MapPoint, val accuracy: Float, val bearing: Float?)

internal class MapGps(
    val active: Boolean,
    val fix: MapFix?,
    val waiting: String,
    val start: () -> Unit,
    val stop: () -> Unit,
)

internal val MapPoint.latitude
    get() = atan(sinh(PI * (1 - 2 * y))) * 180 / PI
internal val MapPoint.longitude
    get() = x * 360 - 180

internal fun MapPoint.coordinates() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

internal fun MapPoint.distanceTo(other: MapPoint): Double {
    val a = latitude * PI / 180
    val b = other.latitude * PI / 180
    val h = sin((b - a) / 2).pow(2) + cos(a) * cos(b) * sin((other.x - x) * PI).pow(2)
    return 12742017.6 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

internal fun distanceLabel(m: Double) =
    if (m < 1000) "${m.roundToInt()} m"
    else String.format(Locale.US, if (m < 10000) "%.2f km" else "%.1f km", m / 1000)

internal fun DrawScope.drawPosition(fix: MapFix, p: Offset, metresPerPixel: Double) {
    val blue = Color(0xff1266dc)
    val radius = (fix.accuracy / metresPerPixel).toFloat().coerceAtMost(size.maxDimension * 3)
    if (radius > 8.dp.toPx()) {
        drawCircle(blue.copy(alpha = .13f), radius, p)
        drawCircle(blue.copy(alpha = .55f), radius, p, style = Stroke(1.dp.toPx()))
    }
    fix.bearing?.let { angle ->
        rotate(angle, p) {
            drawPath(
                Path().apply {
                    moveTo(p.x, p.y - 27.dp.toPx())
                    lineTo(p.x - 10.dp.toPx(), p.y - 9.dp.toPx())
                    lineTo(p.x + 10.dp.toPx(), p.y - 9.dp.toPx())
                    close()
                },
                blue,
            )
        }
    }
    drawCircle(Color.Black.copy(alpha = .19f), 12.dp.toPx(), p + Offset(0f, 2.dp.toPx()))
    drawCircle(Color.White, 11.dp.toPx(), p)
    drawCircle(blue, 8.dp.toPx(), p)
}

internal fun DrawScope.drawRuler(points: List<Offset>) {
    val ink = Color(0xff7b3fb0)
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        drawLine(Color.White, a, b, 5.dp.toPx())
        drawLine(ink, a, b, 3.dp.toPx())
    }
    points.forEach {
        drawCircle(Color.White, 7.dp.toPx(), it)
        drawCircle(ink, 4.5.dp.toPx(), it)
    }
}

@Composable
internal fun GpsStatus(gps: MapGps, inside: Boolean, following: Boolean, showDetails: () -> Unit) {
    val text =
        when {
            gps.fix == null -> gps.waiting
            !inside -> "Outside this map"
            else ->
                (if (following) "Following" else "GPS on") +
                    " · ±${gps.fix.accuracy.roundToInt()} m"
        }
    Surface(
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 3.dp,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (gps.fix == null)
                CircularProgressIndicator(
                    Modifier.padding(start = 12.dp).size(16.dp),
                    strokeWidth = 2.dp,
                )
            else Icon(Icons.Outlined.GpsFixed, null, Modifier.padding(start = 12.dp).size(18.dp))
            Text(
                text,
                Modifier.weight(1f, false)
                    .clickable(enabled = gps.fix != null, onClickLabel = "GPS details") {
                        showDetails()
                    }
                    .padding(start = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
            )
            IconButton(gps.stop) { Icon(Icons.Outlined.Close, "Stop GPS", Modifier.size(19.dp)) }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun PointDetails(
    modifier: Modifier,
    stop: MapStop,
    fix: MapFix?,
    saved: Boolean,
    edit: (() -> Unit)?,
    center: () -> Unit,
    clear: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(stop) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }
    Surface(modifier, shape = RoundedCornerShape(20.dp), shadowElevation = 5.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f)
                    .clickable(onClickLabel = "Center pin", onClick = center)
                    .padding(start = 15.dp, top = 12.dp, bottom = 12.dp)
            ) {
                Text(
                    if (copied) "Coordinates copied" else stop.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stop.point.coordinates(),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
                if (fix != null)
                    Text(
                        distanceLabel(fix.point.distanceTo(stop.point)) + " away · direct",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
            }
            if (edit != null)
                IconButton(edit) {
                    Icon(
                        if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) "Edit saved place" else "Save pin",
                    )
                }
            IconButton({
                clipboard.setText(AnnotatedString(stop.point.coordinates()))
                copied = true
            }) {
                Icon(Icons.Outlined.ContentCopy, "Copy coordinates", Modifier.size(20.dp))
            }
            IconButton(clear) { Icon(Icons.Outlined.Close, "Clear pin", Modifier.size(20.dp)) }
        }
    }
}

@Composable
internal fun MeasureDetails(
    modifier: Modifier,
    points: List<MapPoint>,
    undo: () -> Unit,
    finish: () -> Unit,
) {
    val total = points.zipWithNext { a, b -> a.distanceTo(b) }.sum()
    Surface(modifier, shape = RoundedCornerShape(20.dp), shadowElevation = 5.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 15.dp, top = 12.dp, bottom = 12.dp)) {
                Text(
                    if (points.size < 2) "Measure distance" else distanceLabel(total),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when (points.size) {
                        0 -> "Tap to start"
                        1 -> "Tap another point"
                        100 -> "100 points · Limit reached"
                        else -> "${points.size} points · Direct lines"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(undo, enabled = points.isNotEmpty()) {
                Icon(Icons.Outlined.RemoveCircleOutline, "Undo last point")
            }
            IconButton(finish) { Icon(Icons.Outlined.Done, "Finish measuring") }
        }
    }
}
