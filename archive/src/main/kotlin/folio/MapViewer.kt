package folio

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.*

private val day =
    listOf(
            0xffc6ddbc,
            0xffe8e2d8,
            0xffafd3ac,
            0xff8dc6e2,
            0xffcbbeb0,
            0xff62aace,
            0xffae8194,
            0xffbeac95,
            0xffffffff,
            0xffffdca0,
            0xffed9968,
        )
        .map { Color(it) }
private val night =
    listOf(
            0xff23493d,
            0xff373d46,
            0xff205443,
            0xff1c4969,
            0xff555360,
            0xff498eb7,
            0xffb894bf,
            0xff73777b,
            0xff8b948f,
            0xffd9ae71,
            0xffee9164,
        )
        .map { Color(it) }

private fun DrawScope.paintTile(tile: VectorTile, origin: Offset, size: Float, dark: Boolean) {
    val palette = if (dark) night else day
    clipRect(origin.x, origin.y, origin.x + size + .5f, origin.y + size + .5f) {
        translate(origin.x, origin.y) {
            scale(size / 256f, Offset.Zero) {
                for ((ink, path) in tile.paths) {
                    val width =
                        when (ink) {
                            Ink.HIGHWAY -> 3.2f
                            Ink.ROAD -> 2.5f
                            Ink.STREET -> 1.6f
                            Ink.TRAIL -> .65f
                            Ink.BORDER,
                            Ink.RIVER -> 1.1f
                            else -> 0f
                        }
                    drawPath(
                        path,
                        palette[ink.ordinal],
                        style =
                            if (width == 0f) Fill
                            else
                                Stroke(
                                    width * density * 256f / size,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                    )
                }
            }
        }
    }
}

private data class Frame(
    val point: MapPoint,
    val zoom: Double,
    val bounds: IntSize,
    val dpi: Float,
    val region: MapRegion,
) {
    val world = 256 * dpi * 2.0.pow(zoom)
    val z = floor(zoom).toInt().coerceIn(0, region.max)
    val count = 1 shl z
    val edge = (world / count).toFloat()

    fun screen(x: Double, y: Double) =
        Offset(
            ((x - point.x) * world + bounds.width / 2).toFloat(),
            ((y - point.y) * world + bounds.height / 2).toFloat(),
        )

    fun origin(key: TileKey) = screen(key.x.toDouble() / count, key.y.toDouble() / count)

    fun keys(): List<TileKey> {
        fun cell(v: Double) = floor(v * count).toInt().coerceIn(0, count - 1)
        val dx = bounds.width / (2 * world)
        val dy = bounds.height / (2 * world)
        val x0 = cell(max(region.nw.x, point.x - dx))
        val y0 = cell(max(region.nw.y, point.y - dy))
        val x1 = cell(min(region.se.x, point.x + dx))
        val y1 = cell(min(region.se.y, point.y + dy))
        return buildList { for (x in x0..x1) for (y in y0..y1) add(TileKey(z, x, y)) }
            .sortedBy { abs(it.x + .5 - point.x * count) + abs(it.y + .5 - point.y * count) }
            .take(96)
    }
}

private data class Tag(val pos: Offset, val label: PlaceLabel)

@Composable
internal fun MapViewer(
    region: MapRegion,
    gps: MapGps? = null,
    platform: Platform? = null,
    open: () -> LocalZim,
) {
    val dpi = LocalDensity.current.density
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val fit = region.fit(viewport.width / dpi, viewport.height / dpi)
    var selected by remember { mutableStateOf(region.stop) }
    var point by remember { mutableStateOf(selected?.point?.let(region::center) ?: region.middle) }
    var custom by remember { mutableStateOf(selected?.zoom) }
    val zoom = (custom ?: fit).coerceIn(fit, region.max + 3.0)
    val frame = Frame(point, zoom, viewport, dpi, region)
    val keys = remember(frame) { frame.keys() }
    val currentFrame by rememberUpdatedState(frame)
    val scope = rememberCoroutineScope()
    var motion by remember { mutableStateOf<Job?>(null) }
    var following by remember { mutableStateOf(false) }
    var firstFix by remember { mutableStateOf(false) }
    val fix = gps?.fix
    val inside = fix != null && region.center(fix.point) == fix.point
    var measuring by remember { mutableStateOf(false) }
    var line by remember { mutableStateOf<List<MapPoint>>(emptyList()) }
    var search by remember { mutableStateOf(false) }
    var pins by remember { mutableStateOf<List<MapStop>>(emptyList()) }
    var editing by remember { mutableStateOf<MapStop?>(null) }
    var positionDialog by remember { mutableStateOf(false) }
    val targets = remember { mutableListOf<Pair<Rect, Tag>>() }
    LaunchedEffect(platform, search) {
        if (platform != null)
            pins =
                withContext(Dispatchers.IO) {
                    runCatching { SavedPins.read(platform) }.getOrDefault(emptyList())
                }
    }
    val details = measuring || selected != null
    fun follow() {
        motion?.cancel()
        following = true
        firstFix = true
        if (gps?.active != true) gps?.start?.invoke()
        else if (fix != null && inside) {
            point = fix.point
            custom = max(zoom, 15.0)
            firstFix = false
        }
    }
    LaunchedEffect(fix, following, gps?.active) {
        if (following && inside) {
            point = fix.point
            if (firstFix) {
                custom = max(zoom, if (fix.accuracy > 500) 11.0 else 15.0)
                firstFix = false
            }
        }
    }
    fun mark(at: Offset, name: String = "Dropped pin") {
        val f = currentFrame
        val p =
            MapPoint(
                f.point.x + (at.x - f.bounds.width / 2) / f.world,
                f.point.y + (at.y - f.bounds.height / 2) / f.world,
            )
        if (region.center(p) != p) return
        motion?.cancel()
        following = false
        if (measuring) {
            if (line.size < 100) line = line + p
        } else {
            selected = MapStop(p, f.zoom, name)
            point = p
        }
    }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    val tiles = remember { mutableStateMapOf<TileKey, VectorTile>() }
    val dark = MaterialTheme.colorScheme.background.luminance() < .45f
    val measurer = rememberTextMeasurer(cacheSize = 96)
    var credits by remember { mutableStateOf(false) }
    LaunchedEffect(keys, retry) {
        if (viewport == IntSize.Zero) return@LaunchedEffect
        loading = true
        tiles.keys.removeAll { it !in keys && it.z != frame.z - 1 }
        if (tiles.size > 110 || tiles.values.sumOf { it.points } > 1600000)
            tiles.keys.removeAll { it !in keys }
        val ui = currentCoroutineContext()
        delay(60)
        try {
            withContext(Dispatchers.IO) {
                open().use { zim ->
                    for (key in keys) {
                        ensureActive()
                        if (key in tiles) continue
                        val tile = runCatching { zim.tile(key) }.getOrNull() ?: continue
                        withContext(ui) {
                            if (tiles.values.sumOf { it.points } + tile.points <= 2500000)
                                tiles[key] = tile
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {} finally {
            loading = false
        }
    }
    fun change(pivot: Offset, pan: Offset, scale: Float) {
        if (!scale.isFinite() || scale <= 0) return
        if (pan != Offset.Zero || pivot != Offset(viewport.width / 2f, viewport.height / 2f))
            following = false
        val old = (custom ?: fit).coerceIn(fit, region.max + 3.0)
        val next = (old + log2(scale.toDouble())).coerceIn(fit, region.max + 3.0)
        val before = 256 * dpi * 2.0.pow(old)
        val after = 256 * dpi * 2.0.pow(next)
        fun adjust(c: Float, d: Float) = c / before - (c + d) / after
        point =
            region.center(
                MapPoint(
                    point.x + adjust(pivot.x - viewport.width / 2, pan.x),
                    point.y + adjust(pivot.y - viewport.height / 2, pan.y),
                )
            )
        custom = next
    }
    val center = Offset(viewport.width / 2f, viewport.height / 2f)
    fun smoothZoom(pivot: Offset, by: Float) {
        motion?.cancel()
        motion =
            scope.launch {
                var last = 0f
                animate(0f, by, animationSpec = tween(235)) { value, _ ->
                    change(pivot, Offset.Zero, 2f.pow(value - last))
                    last = value
                }
            }
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Canvas(
            Modifier.fillMaxSize()
                .onSizeChanged { viewport = it }
                .background(if (dark) Color(0xff243430) else Color(0xfff5f0e4))
                .semantics { contentDescription = "Offline map, zoom ${zoom.roundToInt()}" }
                .pointerInput(viewport) {
                    detectTransformGestures { c, p, z, _ ->
                        motion?.cancel()
                        change(c, p, z)
                    }
                }
                .pointerInput(viewport) {
                    detectTapGestures(
                        onDoubleTap = { smoothZoom(it, 1f) },
                        onLongPress = { mark(it) },
                        onTap = { tap ->
                            if (measuring) mark(tap)
                            else {
                                val f = currentFrame
                                val saved =
                                    pins.firstOrNull {
                                        (f.screen(it.point.x, it.point.y) - tap).getDistance() <
                                            18 * dpi
                                    }
                                if (saved != null && region.center(saved.point) == saved.point) {
                                    motion?.cancel()
                                    following = false
                                    selected = saved
                                    point = saved.point
                                } else
                                    targets
                                        .firstOrNull { it.first.contains(tap) }
                                        ?.second
                                        ?.let { mark(it.pos, it.label.name) }
                            }
                        },
                    )
                }
                .pointerInput(viewport) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.type == PointerEventType.Scroll) {
                                motion?.cancel()
                                val c = e.changes.first()
                                change(
                                    c.position,
                                    Offset.Zero,
                                    2f.pow(-c.scrollDelta.y.coerceIn(-3f, 3f) * .32f),
                                )
                                c.consume()
                            }
                        }
                    }
                }
        ) {
            val labels = mutableListOf<Tag>()
            for (key in keys) {
                val pos = frame.origin(key)
                val tile = tiles[key]
                if (tile == null) {
                    val parent = tiles[TileKey(key.z - 1, key.x / 2, key.y / 2)] ?: continue
                    clipRect(pos.x, pos.y, pos.x + frame.edge, pos.y + frame.edge) {
                        paintTile(
                            parent,
                            pos - Offset((key.x % 2) * frame.edge, (key.y % 2) * frame.edge),
                            frame.edge * 2,
                            dark,
                        )
                    }
                    continue
                }
                paintTile(tile, pos, frame.edge, dark)
                for (label in tile.labels) {
                    if (
                        label.x !in 0f..256f ||
                            label.y !in 0f..256f ||
                            (label.priority >= 4 && zoom < 13)
                    )
                        continue
                    val p = pos + Offset(label.x, label.y) * (frame.edge / 256f)
                    if (p.x in 0f..size.width && p.y in 0f..size.height) labels.add(Tag(p, label))
                }
            }
            val a = frame.screen(region.nw.x, region.nw.y)
            val b = frame.screen(region.se.x, region.se.y)
            val shade = if (dark) Color(0xff162723) else Color(0xfff6f2e9)
            clipRect(a.x, a.y, b.x, b.y, ClipOp.Difference) { drawRect(shade.copy(alpha = .53f)) }
            drawRect(
                if (dark) Color(0x9974d5bd) else Color(0x88347768),
                a,
                Size(b.x - a.x, b.y - a.y),
                style =
                    Stroke(
                        1.dp.toPx(),
                        pathEffect =
                            PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                    ),
            )
            val used =
                mutableListOf(
                    Rect(0f, size.height - 80.dp.toPx(), 116.dp.toPx(), size.height),
                    Rect(
                        size.width - 66.dp.toPx(),
                        size.height - 200.dp.toPx(),
                        size.width,
                        size.height,
                    ),
                )
            targets.clear()
            val names = mutableSetOf<String>()
            for ((pos, label) in labels.sortedBy { it.label.priority }.take(350)) {
                if (used.size >= 65) break
                val text =
                    measurer.measure(
                        label.name,
                        TextStyle(
                            fontSize = (15 - label.priority).sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                    )
                val top =
                    pos - Offset(text.size.width / 2f, text.size.height.toFloat() + 5.dp.toPx())
                val rect = Rect(top, text.size.toSize()).inflate(4.dp.toPx())
                if (
                    rect.top < 64.dp.toPx() ||
                        rect.bottom > size.height - 34.dp.toPx() ||
                        rect.left < 0 ||
                        rect.right > size.width ||
                        used.any { it.overlaps(rect) } ||
                        !names.add(label.name)
                )
                    continue
                used += rect
                targets += rect to Tag(pos, label)
                val color = if (dark) Color.White else Color(0xff203832)
                if (label.priority != 5) drawCircle(color, 2.dp.toPx(), pos)
                drawText(
                    text,
                    if (dark) Color(0xff192a25) else Color.White,
                    top,
                    drawStyle = Stroke(3.dp.toPx(), join = StrokeJoin.Round),
                )
                drawText(text, color, top, drawStyle = Fill)
            }
            val metresPerPixel = 40075016.686 / cosh(PI * (1 - 2 * point.y)) / frame.world
            val distance = metresPerPixel * 95.dp.toPx()
            val step = 10.0.pow(floor(log10(distance)))
            val metres =
                step *
                    when {
                        distance >= 5 * step -> 5
                        distance >= 2 * step -> 2
                        else -> 1
                    }
            val span = (metres / metresPerPixel).toFloat()
            val label =
                if (metres >= 1000) "${(metres/1000).roundToInt()} km"
                else "${metres.roundToInt()} m"
            val from = Offset(16.dp.toPx(), size.height - (if (details) 144.dp else 48.dp).toPx())
            val to = from + Offset(span, 0f)
            val tone = if (dark) Color.White else Color(0xff153d36)
            drawLine(shade, from, to, 5.dp.toPx())
            drawLine(tone, from, to, 2.dp.toPx())
            val scaleLabel =
                measurer.measure(label, TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold))
            val start = from - Offset(0f, scaleLabel.size.height + 4.dp.toPx())
            drawRect(shade.copy(alpha = .85f), start, scaleLabel.size.toSize())
            drawText(scaleLabel, tone, start, drawStyle = Fill)
            for (pin in pins) if (
                pin.point != selected?.point && region.center(pin.point) == pin.point
            ) {
                val p = frame.screen(pin.point.x, pin.point.y)
                if (p.x in 0f..size.width && p.y in 0f..size.height) {
                    drawCircle(Color.White, 7.dp.toPx(), p)
                    drawCircle(Color(0xff006553), 5.dp.toPx(), p)
                }
            }
            if (measuring) drawRuler(line.map { frame.screen(it.x, it.y) })
            if (!measuring)
                selected?.let {
                    val p = frame.screen(it.point.x, it.point.y)
                    drawCircle(Color.White, 10.dp.toPx(), p)
                    drawCircle(Color(0xffc44331), 7.dp.toPx(), p)
                }
            if (fix != null && inside)
                drawPosition(
                    fix,
                    frame.screen(fix.point.x, fix.point.y),
                    40075016.686 / cosh(PI * (1 - 2 * fix.point.y)) / frame.world,
                )
        }

        Surface(
            onClick = { search = true },
            modifier =
                Modifier.padding(start = 12.dp, end = 72.dp, top = 12.dp)
                    .widthIn(max = 344.dp)
                    .fillMaxWidth()
                    .align(Alignment.TopStart),
            shape = RoundedCornerShape(26.dp),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.height(50.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, null)
                Text(
                    selected?.title ?: "Find a place",
                    Modifier.padding(horizontal = 12.dp).weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Surface(
            Modifier.align(Alignment.TopEnd).padding(12.dp),
            shape = RoundedCornerShape(25.dp),
            shadowElevation = 4.dp,
            color =
                if (measuring) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surface,
        ) {
            IconButton({
                following = false
                line =
                    if (measuring) emptyList()
                    else selected?.let { listOf(it.point) } ?: emptyList()
                measuring = !measuring
            }) {
                Icon(
                    Icons.Outlined.Straighten,
                    if (measuring) "Close ruler" else "Measure distance",
                )
            }
        }
        if (gps?.active == true)
            Box(
                Modifier.align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 70.dp, end = 72.dp)
                    .widthIn(max = 315.dp)
            ) {
                GpsStatus(gps, inside, following) { positionDialog = true }
            }
        val card =
            Modifier.align(Alignment.BottomStart)
                .padding(start = 12.dp, end = 12.dp, bottom = 39.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
        if (measuring)
            MeasureDetails(
                card,
                line,
                { line = line.dropLast(1) },
                {
                    measuring = false
                    line = emptyList()
                },
            )
        else
            selected?.let { pin ->
                PointDetails(
                    card,
                    pin,
                    fix,
                    pins.any { it.point == pin.point },
                    if (platform == null) null
                    else ({ editing = pins.find { it.point == pin.point } ?: pin }),
                    {
                        motion?.cancel()
                        following = false
                        point = region.center(pin.point)
                    },
                    { selected = null },
                )
            }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (keys.none { it in tiles })
            Surface(Modifier.align(Alignment.Center), shape = RoundedCornerShape(18.dp)) {
                Column(
                    Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No tiles here at this zoom")
                    TextButton({ retry++ }) { Text("Try again") }
                }
            }
        Surface(
            Modifier.align(Alignment.BottomEnd)
                .padding(
                    end = 12.dp,
                    bottom = if (details && viewport.width / dpi < 465) 136.dp else 46.dp,
                    top = 70.dp,
                ),
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 4.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (gps != null)
                    IconButton(
                        ::follow,
                        colors =
                            IconButtonDefaults.iconButtonColors(
                                containerColor =
                                    if (following && gps.active) Color(0xff1266dc)
                                    else MaterialTheme.colorScheme.surface,
                                contentColor =
                                    if (following && gps.active) Color.White
                                    else MaterialTheme.colorScheme.onSurface,
                            ),
                    ) {
                        Icon(
                            Icons.Outlined.MyLocation,
                            if (!gps.active) "Use GPS location" else "Recenter on my location",
                        )
                    }
                IconButton({ smoothZoom(center, 1f) }, enabled = zoom < region.max + 3) {
                    Icon(Icons.Outlined.Add, "Zoom in on map")
                }
                IconButton({ smoothZoom(center, -1f) }, enabled = zoom > fit) {
                    Icon(Icons.Outlined.Remove, "Zoom out on map")
                }
                IconButton({
                    motion?.cancel()
                    following = false
                    custom = null
                    point = region.middle
                    selected = null
                }) {
                    Icon(Icons.Outlined.CenterFocusStrong, "Fit map to region")
                }
            }
        }
        Surface(
            onClick = { credits = true },
            modifier = Modifier.align(Alignment.BottomStart),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .93f),
        ) {
            Text(
                "© OpenStreetMap contributors · Map data",
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    if (positionDialog && gps?.active == true)
        AlertDialog(
            { positionDialog = false },
            title = { Text("Your GPS position") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (fix == null) Text(gps.waiting)
                    else {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                fix.point.coordinates(),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        Text("Estimated accuracy ±${fix.accuracy.roundToInt()} m")
                        fix.bearing?.let { Text("Course ${it.roundToInt()%360}° from north") }
                        if (!inside) Text("This position is outside the downloaded region.")
                        Text(
                            "Select the coordinates to copy them. GPS stops when you leave the map.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (inside)
                            TextButton({
                                positionDialog = false
                                follow()
                            }) {
                                Text("Follow my position")
                            }
                    }
                }
            },
            dismissButton = {
                TextButton({
                    positionDialog = false
                    gps.stop()
                }) {
                    Text("Stop GPS")
                }
            },
            confirmButton = { TextButton({ positionDialog = false }) { Text("Done") } },
        )
    if (platform != null)
        editing?.let { pin ->
            EditMapPin(platform, pin, pins.any { it.point == pin.point }, { editing = null }) {
                list,
                item ->
                pins = list
                if (selected?.point == pin.point) selected = item
                editing = null
            }
        }
    if (credits)
        AlertDialog(
            { credits = false },
            title = { Text("Map data") },
            text = {
                Text(
                    "© OpenStreetMap contributors · ODbL\nopenstreetmap.org/copyright\n\nOpenFreeMap · © OpenMapTiles\nPlace search by GeoNames · CC BY 4.0\nRegion boundaries by Geofabrik\n\nFolio draws this map from your download. Coverage and place names reflect the archive date."
                )
            },
            confirmButton = { TextButton({ credits = false }) { Text("Done") } },
        )
    if (search)
        MapLookup(region, open, pins, { editing = it }, { search = false }) {
            motion?.cancel()
            following = false
            if (measuring && line.size < 100) line = line + it.point else selected = it
            point = region.center(it.point)
            custom = it.zoom
            search = false
        }
}

@Composable
private fun MapLookup(
    region: MapRegion,
    open: () -> LocalZim,
    pins: List<MapStop>,
    edit: (MapStop) -> Unit,
    close: () -> Unit,
    select: (MapStop) -> Unit,
) {
    var savedOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var results by remember(query, savedOnly, retry) { mutableStateOf<List<String>?>(null) }
    var failed by remember(query, savedOnly, retry) { mutableStateOf(false) }
    var opening by remember(query, savedOnly, retry) { mutableStateOf<String?>(null) }
    val scope = key(query, savedOnly, retry) { rememberCoroutineScope() }
    LaunchedEffect(query, savedOnly, retry) {
        if (savedOnly || ',' in query) return@LaunchedEffect
        delay(140)
        results =
            withContext(Dispatchers.IO) {
                runCatching { open().use { it.mapPlaces(query) } }.getOrNull()
            }
        failed = results == null
    }
    AlertDialog(
        close,
        title = { Text("Find a place") },
        text = {
            Column {
                if (pins.isNotEmpty() || savedOnly)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!savedOnly, { savedOnly = false }, { Text("Places") })
                        FilterChip(
                            savedOnly,
                            { savedOnly = true },
                            { Text("Saved (${pins.size})") },
                        )
                    }
                OutlinedTextField(
                    query,
                    { query = it.take(100) },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton({ query = "" }) { Icon(Icons.Outlined.Clear, "Clear place search") } }
                    },
                    label = {
                        Text(if (savedOnly) "Saved place" else "Place or latitude, longitude")
                    },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                when {
                    savedOnly -> {
                        val matches =
                            pins
                                .filter { it.title.contains(query.trim(), true) }
                                .sortedByDescending { region.center(it.point) == it.point }
                        if (matches.isEmpty()) Text("No matching saved places.")
                        androidx.compose.foundation.lazy.LazyColumn(
                            Modifier.heightIn(max = 280.dp)
                        ) {
                            items(matches.size) { i ->
                                val p = matches[i]
                                val local = region.center(p.point) == p.point
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(
                                        Modifier.weight(1f)
                                            .clickable(enabled = local) { select(p) }
                                            .padding(vertical = 10.dp)
                                    ) {
                                        Text(
                                            p.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (local) p.point.coordinates()
                                            else "Outside this map",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    IconButton({ edit(p) }) {
                                        Icon(Icons.Outlined.Edit, "Edit " + p.title)
                                    }
                                }
                            }
                        }
                    }
                    ',' in query -> {
                        val coord =
                            runCatching {
                                    MapPoint.at(
                                        query.substringAfter(',').trim().toDouble(),
                                        query.substringBefore(',').trim().toDouble(),
                                    )
                                }
                                .getOrNull()
                        if (coord == null) Text("Use decimal degrees, latitude first.")
                        else if (region.center(coord) != coord)
                            Text("Outside the downloaded region.")
                        else
                            TextButton({ select(MapStop(coord, 15.0, query.trim())) }) {
                                Text("Show coordinates")
                            }
                    }
                    failed -> Column {
                        Text("Couldn’t read places from this map.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        TextButton({ retry++ }) { Text("Retry") }
                    }
                    results == null || opening != null -> LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                        contentDescription = opening?.let { "Opening $it" } ?: "Finding places"
                    })
                    results!!.isEmpty() -> Text("No place starts with that name in this download.")
                    else ->
                        Column(
                            Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())
                        ) {
                            for (name in results.orEmpty()) Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        if (opening != null) return@clickable
                                        opening = name
                                        scope.launch {
                                            val stop =
                                                withContext(Dispatchers.IO) {
                                                    runCatching { open().use { it.mapStop(name) } }
                                                        .getOrNull()
                                                }
                                            if (stop == null) failed = true else select(stop)
                                        }
                                    }
                                    .padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Place, null)
                                Text(name, Modifier.padding(start = 12.dp))
                            }
                        }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Cancel") } },
    )
}
