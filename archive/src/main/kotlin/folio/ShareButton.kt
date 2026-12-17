package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun ShareButton(
    book: Book,
    file: File,
    permission: ((Boolean) -> Unit) -> Unit = { it(true) },
    extra: @Composable () -> Unit = {},
) {
    var open by remember(book.id) { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(Icons.Outlined.Wifi, "Share collection") }
    if (!open) return
    var active by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var seconds by remember { mutableIntStateOf(900) }
    if (active)
        LaunchedEffect(file) {
            try {
                withContext(Dispatchers.IO) {
                    LocalShare(file, lanAddress()).use { server ->
                        withContext(Dispatchers.Main) {
                            url = server.url
                            val start = System.nanoTime()
                            while (seconds > 0) {
                                delay(1000)
                                seconds = 900 - ((System.nanoTime() - start) / 1000000000).toInt()
                            }
                            open = false
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Connect to a private Wi-Fi or hotspot and try again."
                active = false
            }
        }
    AlertDialog(
        { open = false },
        title = { Text("Share nearby") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(book.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Anyone on this network with the link can download this collection. The connection is unencrypted. Only use trusted networks."
                )
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                if (!active) extra()
                else if (url.isBlank()) LinearProgressIndicator()
                else {
                    Text("Scan with the other device’s camera or open the link in a browser.")
                    val qr =
                        remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
                    Canvas(
                        Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally)
                            .size(188.dp)
                            .background(Color.White)
                    ) {
                        val cell = kotlin.math.floor(size.minDimension / qr.width)
                        val pad = (size.minDimension - cell * qr.width) / 2
                        for (x in 0 until qr.width) for (y in 0 until qr.height) if (qr[x, y])
                            drawRect(
                                Color.Black,
                                Offset(pad + cell * x, pad + cell * y),
                                Size(cell, cell),
                            )
                    }
                    SelectionContainer { Text(url, color = MaterialTheme.colorScheme.primary) }
                    Text("Keep this open · ${seconds/60}m ${seconds%60}s left")
                }
            }
        },
        confirmButton = {
            if (!active)
                Button({
                    permission {
                        if (it) active = true
                        else error = "Allow local network access to start sharing."
                    }
                }) {
                    Text("Start sharing")
                }
        },
        dismissButton = {
            TextButton({ open = false }) { Text(if (active) "Stop sharing" else "Cancel") }
        },
    )
}
