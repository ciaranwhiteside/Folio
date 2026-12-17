package io.folio.reader

import android.Manifest.permission.*
import android.content.Intent
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.*
import folio.*
import kotlinx.coroutines.delay

// No last-known location, network provider, background service or saved track.
@Composable
internal fun rememberMapGps(): MapGps? {
    val context = LocalContext.current
    val owner = context as? LifecycleOwner ?: return null
    val manager =
        remember(context) { context.getSystemService(LocationManager::class.java) } ?: return null
    if (!remember(manager) { LocationManager.GPS_PROVIDER in manager.allProviders }) return null
    var active by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<String?>(null) }
    var fix by remember { mutableStateOf<MapFix?>(null) }
    var waiting by remember { mutableStateOf("Finding GPS…") }
    var received by remember { mutableLongStateOf(0L) }
    fun authorized() =
        context.checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun stop() {
        active = false
        fix = null
        received = 0L
        waiting = "Finding GPS…"
    }
    fun start() {
        when {
            !authorized() -> prompt = "permission"
            !manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> prompt = "disabled"
            else -> active = true
        }
    }
    val request =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            if (authorized()) start() else prompt = "denied"
        }
    prompt?.let { reason ->
        val disabled = reason == "disabled"
        val ask = reason == "permission"
        AlertDialog(
            onDismissRequest = { prompt = null },
            title = {
                Text(
                    when {
                        disabled -> "Turn on Location"
                        ask -> "Find yourself on the map"
                        else -> "Precise location is off"
                    }
                )
            },
            text = {
                Text(
                    when {
                        disabled ->
                            "Enable Location in Android settings, then tap the location button again."
                        ask ->
                            "Choose Precise and allow location while using Folio. GPS works offline. Folio shows your position only while this map is visible and does not save your route."
                        else ->
                            "Satellite positioning needs Precise location. You can change this in app permissions or keep exploring without GPS."
                    }
                )
            },
            confirmButton = {
                TextButton({
                    prompt = null
                    if (ask) request.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
                    else
                        runCatching {
                                context.startActivity(
                                    if (disabled) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                    else
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            ("package:" + context.packageName).toUri(),
                                        )
                                )
                            }
                            .getOrNull()
                }) {
                    Text(if (ask) "Continue" else "Settings")
                }
            },
            dismissButton = { TextButton({ prompt = null }) { Text("Cancel") } },
        )
    }
    if (active) {
        DisposableEffect(manager, owner) {
            var registered = false
            val listener =
                object : LocationListener {
                    override fun onLocationChanged(value: Location) {
                        if (
                            !registered ||
                                !active ||
                                !value.hasAccuracy() ||
                                value.accuracy !in 0f..100000f
                        )
                            return
                        val time = value.elapsedRealtimeNanos / 1000000L
                        if (SystemClock.elapsedRealtime() - time !in 0L..20000L || time <= received)
                            return
                        val point =
                            runCatching { MapPoint.at(value.longitude, value.latitude) }.getOrNull()
                                ?: return
                        received = time
                        fix =
                            MapFix(
                                point,
                                value.accuracy,
                                value.bearing.takeIf {
                                    it.isFinite() && value.hasBearing() && value.speed > 1f
                                },
                            )
                    }

                    override fun onProviderDisabled(provider: String) {
                        if (registered) {
                            stop()
                            prompt = "disabled"
                        }
                    }

                    override fun onProviderEnabled(provider: String) {}

                    @Deprecated("Legacy Android callback")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                }
            fun detach() {
                if (registered) {
                    registered = false
                    manager.removeUpdates(listener)
                }
                fix = null
                received = 0L
                waiting = "Finding GPS…"
            }
            fun attach() {
                if (!active || registered) return
                if (!authorized()) {
                    stop()
                    prompt = "denied"
                    return
                }
                if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    stop()
                    prompt = "disabled"
                    return
                }
                try {
                    manager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        1200L,
                        0f,
                        listener,
                        Looper.getMainLooper(),
                    )
                    registered = true
                } catch (_: SecurityException) {
                    stop()
                    prompt = "denied"
                } catch (_: IllegalArgumentException) {
                    stop()
                    prompt = "disabled"
                }
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> attach()
                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_DESTROY -> detach()
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                detach()
            }
        }
        LaunchedEffect(received) {
            if (received == 0L) {
                delay(15000)
                waiting = "Waiting for GPS · Try outdoors"
            } else {
                delay((received + 20000 - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                fix = null
                waiting = "GPS signal lost"
            }
        }
    }
    return MapGps(active, fix, waiting, { start() }, { stop() })
}
