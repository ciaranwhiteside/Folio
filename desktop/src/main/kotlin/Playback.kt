import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import folio.*
import java.io.File
import java.nio.ShortBuffer
import javax.sound.sampled.*
import kotlinx.coroutines.*
import org.bytedeco.javacv.*

internal fun decoder(file: File) =
    FFmpegFrameGrabber(file).apply {
        setOption("protocol_whitelist", "file")
        setOption("format_whitelist", "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,ogg,wav,mp3,flac")
        sampleFormat = 1
        sampleRate = 44100
        audioChannels = 2
    }

internal class Playback(start: Long = 0) {
    var running by mutableStateOf(false)
    var position by mutableLongStateOf(start)
    var duration by mutableLongStateOf(0L)
    var image by mutableStateOf<ImageBitmap?>(null)
    var silent by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var ended by mutableStateOf(false)
    private val requested = java.util.concurrent.atomic.AtomicLong(start)

    fun seek(ms: Long) {
        requested.set(ms.coerceIn(0, duration))
        ended = false
    }

    fun skip(delta: Long) {
        val origin = requested.get().takeIf { it >= 0 } ?: position
        if (duration > 0) seek(origin + delta)
    }

    fun resumeOffset(): Long? {
        if (duration <= 0) return null
        val pending = requested.get()
        if (pending >= 0) return pending.coerceAtMost(duration)
        return if (ended) 0 else position.coerceIn(0, duration)
    }

    fun takeSeek() = requested.getAndSet(-1)

    fun toggle() {
        if (ended) seek(0)
        running = !running
    }

    suspend fun play(file: File) {
        decoder(file).use { g ->
            g.start()
            duration = (g.lengthInTime / 1000).coerceAtLeast(0)
            require(g.hasAudio() || g.hasVideo())
            if (g.hasVideo()) {
                require(g.imageWidth.toLong() * g.imageHeight in 1..33000000)
                if (g.imageWidth > 1440) {
                    g.imageHeight =
                        (g.imageHeight.toDouble() * 1440 / g.imageWidth).toInt().coerceAtLeast(1)
                    g.imageWidth = 1440
                }
            }
            val audio =
                if (!g.hasAudio()) null
                else
                    runCatching {
                            val fmt = AudioFormat(44100f, 16, 2, true, false)
                            AudioSystem.getSourceDataLine(fmt).apply { open(fmt, 17640) }
                        }
                        .getOrNull()
            silent = g.hasAudio() && audio == null
            val convert = Java2DFrameConverter()
            try {
                var base = 0L
                var preview = true
                var wasPlaying = false
                var received = false
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val goal = takeSeek()
                    if (goal >= 0) {
                        audio?.flush()
                        val target = goal.coerceAtMost((duration - 100).coerceAtLeast(0))
                        if (target > 0 || received) g.timestamp = target * 1000
                        position = target
                        base = System.nanoTime() / 1000 - target * 1000
                        preview = true
                    }
                    if (!running && !preview) {
                        if (wasPlaying) audio?.stop()
                        wasPlaying = false
                        delay(32)
                        continue
                    }
                    if (running && !wasPlaying) {
                        base = System.nanoTime() / 1000 - position * 1000
                        audio?.start()
                        wasPlaying = true
                    }
                    val frame = g.grab()
                    if (frame == null) {
                        check(received)
                        if (running) audio?.drain()
                        if (requested.get() >= 0) continue
                        if (duration > 0) position = duration
                        running = false
                        ended = true
                        preview = false
                        continue
                    }
                    received = true
                    val stamp = frame.timestamp.coerceAtLeast(0)
                    if (!running) {
                        if (frame.image != null) {
                            image = convert.convert(frame).toComposeImageBitmap()
                            preview = false
                        } else if (!g.hasVideo()) preview = false

                        continue
                    }
                    preview = false
                    val delta = stamp + base - System.nanoTime() / 1000
                    if (delta > 2_000_000 || delta < -2_000_000)
                        base = System.nanoTime() / 1000 - stamp
                    else if (delta > 1000) {
                        while (
                            stamp + base - System.nanoTime() / 1000 > 1000 &&
                                running &&
                                requested.get() < 0
                        ) delay(
                            minOf(
                                12L,
                                ((stamp + base - System.nanoTime() / 1000) / 1000).coerceAtLeast(1),
                            )
                        )
                    }
                    if (!running || requested.get() >= 0) continue
                    if (frame.image != null && delta > -180000)
                        image = convert.convert(frame).toComposeImageBitmap()
                    val pcm = frame.samples?.firstOrNull() as? ShortBuffer
                    if (audio != null && pcm != null) {
                        val bytes = ByteArray(pcm.remaining() * 2)
                        if (!muted)
                            for (i in bytes.indices step 2) {
                                val x = pcm.get().toInt()
                                bytes[i] = x.toByte()
                                bytes[i + 1] = (x shr 8).toByte()
                            }
                        audio.write(bytes, 0, bytes.size)
                    }
                    position = stamp / 1000
                }
            } finally {
                audio?.stop()
                audio?.flush()
                audio?.close()
                convert.close()
            }
        }
    }
}

internal fun mediaClock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val minutes = seconds / 60
    fun two(value: Long) = value.toString().padStart(2, '0')
    val prefix = if (minutes < 60) "$minutes" else "${minutes / 60}:${two(minutes % 60)}"
    return "$prefix:${two(seconds % 60)}"
}

internal class PlaybackCheckpoint(
    private val enabled: () -> Boolean,
    private val persist: (Long) -> Unit,
) {
    private var last: Long? = null
    private var closed = false

    @Synchronized
    fun save(player: Playback, closing: Boolean = false) {
        if (closed) return
        closed = closing
        val offset = player.resumeOffset() ?: return
        if (offset == last) return
        try {
            if (enabled()) {
                persist(offset)
                last = offset
            }
        } catch (_: java.io.IOException) {
            // A full disk must not interrupt playback. Retry on the next checkpoint.
        }
    }
}

@Composable
internal fun IntegratedMedia(file: File, page: Page, mime: String) {
    val ref =
        remember(page) {
            "offset-av-" +
                java.util.UUID.nameUUIDFromBytes((page.book + "\n" + page.path).encodeToByteArray())
        }
    val tracking = LocalDesktopTracking.current != false
    val session = remember(ref) { if (tracking) Desktop.positions.open(page.book) else null }
    val player = remember(ref) { Playback(session?.restore(ref)?.toLongOrNull() ?: 0) }
    val allowed = rememberUpdatedState(tracking)
    val checkpoint = remember(player) {
        PlaybackCheckpoint({ allowed.value && session != null }) {
            session?.save(ref, it.toString())
        }
    }
    var failed by remember(player) { mutableStateOf(false) }
    var ready by remember(player) { mutableStateOf(false) }
    LaunchedEffect(player) {
        withContext(Dispatchers.IO) {
            var temp: File? = null
            try {
                temp = extractDocument(file, page.path, mediaExtensions.getValue(mime))
                ready = true
                player.play(temp)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } catch (_: LinkageError) {
                failed = true
            } finally {
                temp?.delete()
            }
        }
    }
    LaunchedEffect(player, tracking, failed) {
        if (session != null && tracking && !failed) withContext(Dispatchers.IO) {
            while (isActive) {
                delay(15000)
                checkpoint.save(player)
            }
        }
    }
    DisposableEffect(player) {
        onDispose { if (!failed) checkpoint.save(player, closing = true) }
    }
    if (failed || player.silent && mime.startsWith("audio")) {
        MediaHandoff(file, page, mime)
        return
    }
    MediaControls(player, page.title, ready)
}

@Composable
internal fun MediaControls(player: Playback, title: String, ready: Boolean) {
    val c = MaterialTheme.colorScheme
    var scrub by remember(player) { mutableStateOf<Float?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(player) { focus.requestFocus() }
    val action = when {
        player.ended -> "Replay"
        player.running -> "Pause"
        else -> "Play"
    }
    Column(
        Modifier.fillMaxSize().onKeyEvent { event ->
            if (!ready || event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed ||
                event.isAltPressed || event.isShiftPressed) return@onKeyEvent false
            when (event.key) {
                Key.Spacebar, Key.K -> player.toggle()
                Key.J, Key.DirectionLeft -> player.skip(-10000)
                Key.L, Key.DirectionRight -> player.skip(10000)
                Key.M -> player.muted = !player.muted
                Key.MoveHome -> player.seek(0)
                else -> return@onKeyEvent false
            }
            true
        }.focusRequester(focus).focusable().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier.fillMaxWidth()
                .weight(1f)
                .background(Color(0xff071c1a), MaterialTheme.shapes.extraLarge)
                .semantics { contentDescription = "Playback surface" }
                .clickable(enabled = ready, role = Role.Button, onClickLabel = action) {
                    focus.requestFocus()
                    player.toggle()
                },
            contentAlignment = Alignment.Center,
        ) {
            val img = player.image
            if (img != null) {
                Image(img, title, Modifier.fillMaxSize().padding(4.dp))
                androidx.compose.animation.AnimatedVisibility(visible = ready && !player.running) {
                    Icon(
                        if (player.ended) Icons.Outlined.Replay else Icons.Outlined.PlayArrow,
                        null,
                        Modifier.size(64.dp).background(Color(0xcc071c1a), androidx.compose.foundation.shape.CircleShape)
                            .padding(12.dp),
                        tint = Color.White,
                    )
                }
            } else if (!ready) LinearProgressIndicator()
            else
                Icon(Icons.Outlined.GraphicEq, null, Modifier.size(96.dp), tint = Color(0xff88deb8))
        }
        if (player.silent) Text("No audio output available", color = c.error)
        Column {
            val fraction =
                scrub
                    ?: if (player.duration == 0L) 0f
                    else (player.position.toFloat() / player.duration).coerceIn(0f, 1f)
            Slider(
                fraction,
                { scrub = it },
                modifier = Modifier.semantics {
                    contentDescription = "Playback position"
                    stateDescription = "${mediaClock((fraction * player.duration).toLong())} of ${mediaClock(player.duration)}"
                },
                onValueChangeFinished = {
                    player.seek(((scrub ?: fraction) * player.duration).toLong())
                    scrub = null
                },
                enabled = player.duration > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(mediaClock((fraction * player.duration).toLong()))
                Text(mediaClock(player.duration))
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ player.skip(-10000) }, enabled = player.duration > 0) {
                Icon(Icons.Outlined.Replay10, "Back ten seconds")
            }
            FilledIconButton({ player.toggle() }, Modifier.size(58.dp), enabled = ready) {
                Icon(
                    if (player.ended) Icons.Outlined.Replay else if (player.running) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    action,
                )
            }
            IconButton({ player.skip(10000) }, enabled = player.duration > 0) {
                Icon(Icons.Outlined.Forward10, "Forward ten seconds")
            }
            IconButton({ player.muted = !player.muted }) {
                Icon(
                    if (player.muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                    if (player.muted) "Unmute" else "Mute",
                )
            }
        }
    }
}
