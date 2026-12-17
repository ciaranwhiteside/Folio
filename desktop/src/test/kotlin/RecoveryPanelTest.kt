@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import java.io.File
import kotlin.test.*

class RecoveryPanelTest {
    @Test fun partialRecoveryReturnsToFirstPageAtLargeText() {
        var files by mutableStateOf(List(6) { "Field guide ${it+1}.zim" })
        var dark by mutableStateOf(false)
        var busy by mutableStateOf(false)
        val dispatcher = FrameDispatcher()
        val scene = ImageComposeScene(width = 370, height = 860, density = Density(1f, 1.6f),
            coroutineContext = dispatcher) {
            MaterialTheme(colorScheme = if (dark) darkColorScheme(
                primary = Color(0xff8ee2bd), secondaryContainer = Color(0xff235447),
                onPrimary = Color(0xff103c33), surface = Color(0xff0d201e),
                onSurface = Color(0xfffbf8ef), onSecondaryContainer = Color(0xfffbf8ef)) else lightColorScheme(
                primary = Color(0xff075a48), secondaryContainer = Color(0xffd4ebdc),
                onSecondaryContainer = Color(0xff103c33), surface = Color(0xfffbf8ef),
                onSurface = Color(0xff102e29))) {
                androidx.compose.foundation.layout.Column {
                    RecoveryPanel(files, busy) { busy = true }
                    if (files.isEmpty()) Text("All available")
                }
            }
        }
        try {
            with(ReaderControls(scene, dispatcher::drain)) {
                click("Show files")
                await("1–4 of 6")
                val next = await("Next").boundsInRoot.center
                repeat(3) {
                    scene.sendPointerEvent(PointerEventType.Press, next)
                    scene.sendPointerEvent(PointerEventType.Release, next)
                }
                await("Field guide 6.zim")
                click("Previous")
                await("Field guide 1.zim")
                var frame = 0L
                fun capture(name: String) {
                    repeat(35) {
                        dispatcher.drain()
                        scene.render(++frame * 20_000_000L).use {
                            if (frame % 35 == 0L) File("build/$name.png").writeBytes(it.encodeToData()!!.bytes)
                        }
                    }
                }
                capture("recovery")
                dark = true
                capture("recovery-dark")
                click("Next")
                click("Check again")
                await("Checking files…")
                files = files.take(1)
                busy = false
                await("1 collection unavailable")
                await("Field guide 1.zim")
                click("Hide files")
                click("Check again")
                assertTrue(busy)
                files = emptyList()
                await("All available")
            }
        } finally { scene.close() }
    }
}
