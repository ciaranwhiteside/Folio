package io.folio.reader

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
internal fun VoiceButton(result: (String) -> Unit) {
    val launcher =
        rememberLauncherForActivityResult(StartActivityForResult()) {
            it.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.let(result)
        }
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    IconButton({ confirm = true }) { Icon(Icons.Outlined.Mic, "Search by voice") }
    if (confirm)
        AlertDialog(
            { confirm = false },
            title = { Text("Voice search") },
            text = {
                Text(
                    if (failed) "No speech recognition app is available."
                    else
                        "Folio asks Android to recognise speech offline. Your speech provider may still use the network."
                )
            },
            confirmButton = {
                if (!failed)
                    TextButton({
                        try {
                            launcher.launch(
                                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(
                                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                                    )
                                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                            )
                            confirm = false
                        } catch (_: android.content.ActivityNotFoundException) {
                            failed = true
                        }
                    }) {
                        Text("Continue")
                    }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
        )
}
