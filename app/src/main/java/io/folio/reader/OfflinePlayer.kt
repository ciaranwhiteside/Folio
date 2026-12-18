package io.folio.reader

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.*
import androidx.lifecycle.*
import kotlinx.coroutines.*

internal fun ArticleSource.playable(path: String): Boolean =
    runCatching {
            val type = mime(path)?.substringBefore(';').orEmpty()
            type.startsWith("audio/") ||
                type.startsWith("video/") ||
                (type == "application/octet-stream" &&
                    path.substringAfterLast('.').lowercase() in
                        setOf("mp4", "webm", "m4a", "mp3", "wav", "ogg", "opus", "flac"))
        }
        .getOrDefault(false)

private fun clockText(ms: Int): String {
    val s = ms.coerceAtLeast(0) / 1000
    val hours = if (s >= 3600) "${s / 3600}:" else ""
    val minutes = (s / 60 % 60).toString().padStart(if (hours.isEmpty()) 1 else 2, '0')
    return "$hours$minutes:${(s % 60).toString().padStart(2, '0')}"
}

@Composable
internal fun OfflinePlayer(
    archive: ArticleSource,
    path: String,
    title: String,
    positions: ReadingPositions,
    positionKey: String,
    close: () -> Unit,
) {
    val context = LocalContext.current
    var speed by remember { mutableFloatStateOf(1f) }
    var audio by remember { mutableStateOf(false) }
    var issue by remember {
        mutableStateOf("This device couldn’t play this file. You can still read the article.")
    }
    val player = remember(path) { MediaPlayer() }
    var appliedSpeed by remember(player) { mutableFloatStateOf(1f) }
    var speedError by remember(player) { mutableStateOf(false) }
    fun applySpeed() {
        runCatching { player.playbackParams = player.playbackParams.setSpeed(speed) }
            .onSuccess { appliedSpeed = speed }
            .onFailure {
                speed = appliedSpeed
                speedError = true
            }
    }
    val owner = LocalContext.current as? LifecycleOwner
    var ready by remember { mutableStateOf(false) }
    var stopped by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var ratio by remember { mutableFloatStateOf(16f / 9) }
    var time by remember { mutableIntStateOf(0) }
    var length by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var disposed by remember { mutableStateOf(false) }
    fun checkpoint() {
        if (ready && !failed && !dragging)
            positions.save(positionKey, if (time >= length - 5000) 0 else time)
    }
    DisposableEffect(player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                if (ready && !failed) player.pause()
                checkpoint()
                stopped = true
            }
        }
        owner?.lifecycle?.addObserver(observer)
        player.setOnErrorListener { _, _, _ ->
            failed = true
            true
        }
        player.setOnCompletionListener {
            stopped = true
            if (length > 0) time = length
            checkpoint()
        }
        player.setOnVideoSizeChangedListener { _, w, h ->
            if (w > 0 && h > 0) ratio = w.toFloat() / h
        }
        player.setOnPreparedListener {
            if (!disposed) {
                length = it.duration.coerceAtLeast(0)
                ready = true
                val last = positions.restore(positionKey)
                if (last in 20000 until length - 5000) {
                    time = last
                    it.seekTo(last.toLong(), MediaPlayer.SEEK_CLOSEST)
                }
                if (!stopped) it.start()
            }
        }
        onDispose {
            checkpoint()
            disposed = true
            owner?.lifecycle?.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(player) {
        try {
            withContext(Dispatchers.IO) {
                audio = archive.mime(path)?.startsWith("audio/") == true
                val direct =
                    runCatching { archive.openStreamSource() }
                        .getOrNull()
                        ?.use { zim ->
                            if (zim.media(path) == null) false
                            else {
                                zim.withMedia(path) { fd, offset, size ->
                                    withContext(Dispatchers.Main.immediate) {
                                        player.setDataSource(fd, offset, size)
                                    }
                                }
                                true
                            }
                        } == true
                if (!direct) {
                    val f = readerCache.create(context.cacheDir, StagedContent.MEDIA)
                    try {
                        archive.stageDocument(path, f)
                        f.inputStream().use { stream ->
                            withContext(Dispatchers.Main.immediate) {
                                player.setDataSource(stream.fd)
                            }
                        }
                    } finally {
                        f.delete()
                    }
                }
            }
            player.prepareAsync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is java.io.EOFException && e.message == "limit")
                issue = "Insufficient temporary space or media over the 512 MB extraction limit."
            failed = true
        }
    }
    LaunchedEffect(ready, stopped, failed) {
        if (stopped) checkpoint()
        while (ready && !stopped && !failed) {
            delay(15000)
            checkpoint()
        }
    }
    LaunchedEffect(player, ready, stopped, failed) {
        while (ready && !stopped && !failed) {
            if (!dragging) time = player.currentPosition.coerceIn(0, if (length > 0) length else Int.MAX_VALUE)
            delay(250)
        }
    }
    fun seek(value: Int) {
        time = value.coerceIn(0, length)
        player.seekTo(time.toLong(), MediaPlayer.SEEK_CLOSEST)
    }
    Dialog(
        close,
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier.fillMaxSize()
                .background(Color(0xff081a18))
                .safeDrawingPadding()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                )
                if (ready && !failed) Box {
                    var expanded by remember { mutableStateOf(false) }
                    fun label(rate: Float) = rate.toString().removeSuffix(".0") + "×"
                    TextButton(
                        { expanded = true },
                        Modifier.semantics {
                            contentDescription = "Playback speed"
                            stateDescription = label(speed)
                        },
                    ) { Text(label(speed), color = Color(0xffffd28a)) }
                    DropdownMenu(expanded, { expanded = false }) {
                        for (rate in listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
                            DropdownMenuItem(
                                text = { Text(label(rate)) },
                                trailingIcon = {
                                    if (rate == speed) Icon(Icons.Outlined.Check, null)
                                },
                                modifier = Modifier.semantics { selected = rate == speed },
                                onClick = {
                                    expanded = false
                                    speedError = false
                                    speed = rate
                                    // Changing PlaybackParams can restart a paused MediaPlayer.
                                    if (!stopped && speed != appliedSpeed) applySpeed()
                                },
                            )
                        }
                    }
                }
                IconButton(close) { Icon(Icons.Outlined.Close, "Close player", tint = Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (failed) Text(issue, color = Color.White)
                else {
                    if (audio)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth(.63f).aspectRatio(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawCircle(Color(0xff133d35))
                                    for (i in 1..12) drawCircle(
                                        Color(0xff245249),
                                        radius = size.minDimension * (.5f - i * .028f),
                                        style =
                                            androidx.compose.ui.graphics.drawscope.Stroke(
                                                1.dp.toPx()
                                            ),
                                    )
                                    if (length > 0) drawArc(
                                        Color(0xffffd28a),
                                        -90f,
                                        360f * time / length,
                                        false,
                                        style =
                                            androidx.compose.ui.graphics.drawscope.Stroke(
                                                4.dp.toPx(),
                                                cap = StrokeCap.Round,
                                            ),
                                    )
                                    drawCircle(Color(0xff0d2c27), size.minDimension * .23f)
                                }
                                Icon(
                                    Icons.Outlined.GraphicEq,
                                    "Audio",
                                    Modifier.size(48.dp),
                                    tint = Color(0xffffd28a),
                                )
                            }
                            Text(
                                path
                                    .substringAfterLast('/')
                                    .substringBeforeLast('.')
                                    .replace('_', ' '),
                                Modifier.padding(top = 20.dp),
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                maxLines = 2,
                            )
                            Text(
                                if (stopped) "Paused" else "Offline audio",
                                color = Color(0xffb0cfbf),
                            )
                        }
                    else
                        AndroidView(
                            modifier = Modifier.aspectRatio(ratio),
                            factory = { ctx ->
                                SurfaceView(ctx).apply {
                                    holder.addCallback(
                                        object : SurfaceHolder.Callback {
                                            override fun surfaceCreated(holder: SurfaceHolder) {
                                                if (!disposed) player.setDisplay(holder)
                                            }

                                            override fun surfaceChanged(
                                                holder: SurfaceHolder,
                                                format: Int,
                                                width: Int,
                                                height: Int,
                                            ) {}

                                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                                if (!disposed) player.setDisplay(null)
                                            }
                                        }
                                    )
                                }
                            },
                            update = { it.keepScreenOn = ready && !stopped },
                        )
                    if (!ready) CircularProgressIndicator(color = Color.White)
                }
            }
            if (ready && !failed) {
                if (speedError) Text("Speed unavailable on this device", color = Color.White)
                Text(if (length > 0) clockText(time) + " / " + clockText(length)
                    else clockText(time) + " · Seeking unavailable", color = Color.White)
                if (length > 0) Slider(
                    time.toFloat(),
                    {
                        dragging = true
                        time = it.toInt()
                    },
                    modifier = Modifier.semantics {
                        contentDescription = "Playback position"
                        stateDescription = "${clockText(time)} of ${clockText(length)}"
                    },
                    valueRange = 0f..length.toFloat(),
                    onValueChangeFinished = {
                        seek(time)
                        dragging = false
                    },
                    colors =
                        SliderDefaults.colors(
                            thumbColor = Color(0xffffd28a),
                            activeTrackColor = Color(0xffffd28a),
                        ),
                )
                Row(
                    Modifier.padding(bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (length > 0) IconButton({ seek(time - 10000) }) {
                        Icon(Icons.Outlined.Replay10, "Back 10 seconds", tint = Color.White)
                    }
                    FilledIconButton(
                        {
                            if (stopped) {
                                if (length > 0 && time >= length) seek(0)
                                player.start()
                                if (speed != appliedSpeed) applySpeed()
                            } else player.pause()
                            stopped = !stopped
                        },
                        modifier = Modifier.size(60.dp),
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color(0xffffd28a),
                                contentColor = Color(0xff103c33),
                            ),
                    ) {
                        Icon(
                            when {
                                !stopped -> Icons.Outlined.Pause
                                length > 0 && time >= length -> Icons.Outlined.Replay
                                else -> Icons.Outlined.PlayArrow
                            },
                            when {
                                !stopped -> "Pause"
                                length > 0 && time >= length -> "Replay"
                                else -> "Play"
                            },
                        )
                    }
                    if (length > 0) IconButton({ seek(time + 10000) }) {
                        Icon(Icons.Outlined.Forward10, "Forward 10 seconds", tint = Color.White)
                    }
                }
            }
        }
    }
}
