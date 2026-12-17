package io.folio.reader

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal const val TRANSFER_CHANNEL = "collections"

@Composable
internal fun TransferAlerts(library: Library) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var refresh by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val enabled = remember(refresh) { manager.areNotificationsEnabled() }
    val muted = remember(refresh) {
        manager.getNotificationChannel(TRANSFER_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        library.write("asked", "1")
        refresh++
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh++
    }
    val offer = !enabled && Build.VERSION.SDK_INT >= 33 && library.read("asked") == null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text("Transfer notifications", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    failed -> "Open Android settings to manage notifications."
                    offer -> "Show collection names and progress outside Folio."
                    enabled && !muted -> "On · Collection names and progress"
                    else -> "Off · Follow progress here"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton({
            failed = false
            if (offer) {
                request.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                val intent = if (enabled && manager.getNotificationChannel(TRANSFER_CHANNEL) != null)
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, TRANSFER_CHANNEL)
                else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                try {
                    settings.launch(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                } catch (_: android.content.ActivityNotFoundException) {
                    failed = true
                }
            }
        }) { Text(if (offer) "Enable" else "Settings") }
    }
}
