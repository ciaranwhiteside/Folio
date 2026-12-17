@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow

class WorkspaceRenderTest {
    @Test
    fun wideAndCompact() {
        val fake =
            object : Platform by Desktop {
                override fun read(key: String): String? = null

                override fun write(key: String, value: String) {}

                override val archives = MutableStateFlow(emptyList<Book>())
            }
        for (width in listOf(1180, 660)) {
            val scene =
                ImageComposeScene(width = width, height = 820, density = Density(1f)) {
                    Folio(fake, commands = emptyFlow(), pick = {})
                }
            try {
                scene.render().use { im ->
                    val bytes = requireNotNull(im.encodeToData()).bytes
                    assertTrue(bytes.size > 15000)
                    File("build/workspace-$width.png").writeBytes(bytes)
                }
            } finally {
                scene.close()
            }
        }
    }
}
