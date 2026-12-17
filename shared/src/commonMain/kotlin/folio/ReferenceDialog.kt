package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

@Composable
fun ReferenceDialog(text: String, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Reference", fontFamily = LocalDisplay.current) },
        text = {
            SelectionContainer {
                Text(text, Modifier.verticalScroll(rememberScrollState()),
                    fontFamily = if (LocalUseSerif.current) FontFamily.Serif else LocalInterface.current,
                    fontSize = 17.sp, lineHeight = (17 * LocalReadingDesign.current.leading).sp)
            }
        },
        confirmButton = { TextButton(close) { Text("Back to reading") } },
    )
}
