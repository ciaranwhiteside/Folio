@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.input.key.*
import folio.WorkspaceCommand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyboardShortcutsTest {
    @Test fun desktopBindings() {
        fun press(key: Key, ctrl: Boolean = false, shift: Boolean = false) =
            workspaceCommand(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift))
        assertEquals(WorkspaceCommand.Shortcuts, press(Key.F1))
        assertEquals(WorkspaceCommand.Focus, press(Key.F11))
        assertEquals(WorkspaceCommand.Search, press(Key.K, ctrl = true))
        assertEquals(WorkspaceCommand.NewTab, press(Key.T, ctrl = true))
        assertEquals(WorkspaceCommand.Reopen, press(Key.T, ctrl = true, shift = true))
        assertEquals(WorkspaceCommand.Tabs, press(Key.Tab, ctrl = true))
        assertNull(press(Key.T, shift = true))
        assertNull(workspaceCommand(KeyEvent(Key.F1, KeyEventType.KeyUp)))
    }
}
