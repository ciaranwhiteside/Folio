@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.awt.ComposeWindow
import folio.*
import java.awt.Window
import java.awt.event.KeyEvent
import javax.accessibility.AccessibleContext
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test

class LiveRecoveryTest {
    @Test fun restoreFromWindow() {
        check(System.getenv("FOLIO_LIVE_REVIEW") == "1")
        val keys = MutableSharedFlow<WorkspaceCommand>(extraBufferCapacity = 8)
        val sample = guides.first().pages.take(2)
        val platform = object : Platform by Desktop {
            override val archives = MutableStateFlow(emptyList<Book>())
            override val updates: UpdateChecks? = null
            override fun read(key: String) = if (key == "reading-tabs") sample.joinToString("") {
                val text = listOf(it).encode()
                "${text.length}:$text"
            } else null
            override fun write(key: String, value: String) {}
        }
        lateinit var frame: ComposeWindow
        SwingUtilities.invokeAndWait {
            frame = ComposeWindow()
            frame.title = "Folio recovery test"
            frame.setSize(900, 720)
            frame.setContent(onPreviewKeyEvent = { workspaceCommand(it)?.let(keys::tryEmit) ?: false }) {
                WithDesktopCovers { Folio(platform, commands = keys, initial = Destination(showTabs = true)) }
            }
            frame.isVisible = true
        }
        fun awaitNode(label: String, click: Boolean = false) {
            val names = mutableSetOf<String>()
            fun visit(node: AccessibleContext): Boolean {
                val name = node.accessibleName.orEmpty()
                if (name.isNotEmpty()) names.add(name)
                if (name == label && (!click || node.accessibleAction?.doAccessibleAction(0) == true)) return true
                for (i in 0 until node.accessibleChildrenCount) {
                    val child = node.getAccessibleChild(i)?.accessibleContext ?: continue
                    if (visit(child)) return true
                }
                return false
            }
            repeat(100) {
                var found = false
                SwingUtilities.invokeAndWait {
                    found = Window.getWindows().any { it.isShowing && visit(it.accessibleContext) }
                }
                if (found) return
                Thread.sleep(100)
            }
            error("Missing $label in $names")
        }
        try {
            awaitNode("Close " + sample.first().title, true)
            awaitNode("Undo close")
            awaitNode("Done", true)
            awaitNode("Reading tabs")
            SwingUtilities.invokeAndWait {
                val target = checkNotNull(frame.focusOwner)
                target.dispatchEvent(KeyEvent(target, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                    KeyEvent.CTRL_DOWN_MASK or KeyEvent.SHIFT_DOWN_MASK, KeyEvent.VK_T, 'T'))
            }
            awaitNode("Reading preferences")
            awaitNode(sample.first().title)
        } finally {
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }
}
