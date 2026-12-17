package io.folio.reader

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.UUID

// Separate, ephemeral origin for each session. No native bridge, shared storage or outgoing links.
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun InteractiveReader(archive: ArticleSource, path: String, close: () -> Unit) {
    var allowed by remember { mutableStateOf(false) }
    if (!allowed) {
        AlertDialog(
            close,
            title = { Text("Open interactive view?") },
            text = {
                Text(
                    "This runs JavaScript from this archive until you close this view. Use it only with files you trust. External pages and device file access are blocked."
                )
            },
            confirmButton = { TextButton({ allowed = true }) { Text("Open once") } },
            dismissButton = { TextButton(close) { Text("Cancel") } },
        )
        return
    }
    val host = remember { "session-" + UUID.randomUUID() + ".invalid" }
    var view by remember { mutableStateOf<WebView?>(null) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    fun allowedUrl(uri: Uri) = uri.scheme == "https" && uri.authority == host
    BackHandler {
        val w = view
        if (!failed && w?.canGoBack() == true) w.goBack() else close()
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Code, null)
            Text(
                "Interactive view",
                Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            if (!failed) IconButton({ view?.reload() }) { Icon(Icons.Outlined.Refresh, "Reload") }
            TextButton(close) { Text("Close") }
        }
        if (failed) {
            Text(
                "The archive couldn’t display this page. Close interactive view to return to the reader.",
                Modifier.padding(20.dp),
            )
            return@Column
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    view = this
                    settings.apply {
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = true
                        javaScriptCanOpenWindowsAutomatically = false
                        domStorageEnabled = false
                        setGeolocationEnabled(false)
                        mediaPlaybackRequiresUserGesture = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        builtInZoomControls = true
                        displayZoomControls = false
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        javaScriptEnabled = true
                    }
                    setDownloadListener { _, _, _, _, _ -> failed = true }
                    webViewClient =
                        object : WebViewClient() {
                            override fun onRenderProcessGone(
                                v: WebView,
                                d: RenderProcessGoneDetail,
                            ): Boolean {
                                failed = true
                                return true
                            }

                            override fun onPageFinished(v: WebView, url: String) {
                                loading = false
                            }

                            override fun shouldOverrideUrlLoading(
                                v: WebView,
                                r: WebResourceRequest,
                            ) = !allowedUrl(r.url)

                            override fun shouldInterceptRequest(
                                v: WebView,
                                r: WebResourceRequest,
                            ): WebResourceResponse {
                                return try {
                                    require(allowedUrl(r.url) && r.method == "GET")
                                    if (!r.isForMainFrame)
                                        archive.mediaResponse(r)?.let {
                                            return it
                                        }
                                    val local = archive.resolveLocal(r.url.entryPath())
                                    val (mime, bytes) = archive.resource(local)
                                    WebResourceResponse(
                                        interactiveMime(mime, local),
                                        "UTF-8",
                                        200,
                                        "OK",
                                        mapOf(
                                            "Content-Security-Policy" to INTERACTIVE_POLICY,
                                            "Cache-Control" to "no-store",
                                            "Referrer-Policy" to "no-referrer",
                                            "Permissions-Policy" to
                                                "camera=(),microphone=(),geolocation=()",
                                        ),
                                        bytes.inputStream(),
                                    )
                                } catch (_: Exception) {
                                    if (r.isForMainFrame) v.post { failed = true }
                                    WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        404,
                                        "Unavailable",
                                        emptyMap(),
                                        "Unavailable offline".byteInputStream(),
                                    )
                                }
                            }
                        }
                    loadUrl("https://$host/" + Uri.encode(path, "/"))
                }
            },
            onRelease = {
                view = null
                it.stopLoading()
                it.destroy()
            },
        )
    }
}
