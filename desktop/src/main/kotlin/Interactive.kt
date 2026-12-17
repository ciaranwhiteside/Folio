import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.microsoft.playwright.*
import com.microsoft.playwright.options.ServiceWorkerPolicy
import folio.Page
import io.folio.reader.*
import java.io.File
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.*

internal fun interactiveResponse(
    archive: ArticleSource,
    host: String,
    url: String,
    method: String,
): Pair<String, ByteArray> {
    val uri = URI(url)
    require(uri.scheme == "https" && uri.authority == host && method == "GET")
    val path = uri.path.removePrefix("/")
    require(!path.startsWith("/") && '\\' !in path && '\u0000' !in path && ".." !in path.split('/'))
    val local = archive.resolveLocal(path + (uri.rawQuery?.let { "?$it" } ?: ""))
    val (mime, bytes) = archive.resource(local)
    return interactiveMime(mime, local) to bytes
}

internal fun runInteractive(
    file: File,
    path: String,
    headless: Boolean,
    active: () -> Boolean,
    loaded: (com.microsoft.playwright.Page) -> Unit,
) {
    val host = "folio-" + UUID.randomUUID() + ".invalid"
    val channel = if (System.getProperty("os.name").startsWith("Windows")) "msedge" else "chrome"
    val opts = Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
    Playwright.create(opts).use { engine ->
        val options =
            BrowserType.LaunchOptions()
                .setChannel(channel)
                .setHeadless(headless)
                .setChromiumSandbox(true)
                .setArgs(
                    listOf(
                        "--disable-background-networking",
                        "--disable-sync",
                        "--no-first-run",
                        "--force-webrtc-ip-handling-policy=disable_non_proxied_udp",
                    )
                )
        engine.chromium().launch(options).use { browser ->
            browser
                .newContext(
                    Browser.NewContextOptions()
                        .setAcceptDownloads(false)
                        .setOffline(true)
                        .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                        .setViewportSize(1080, 760)
                )
                .use { context ->
                    val tab = context.newPage()
                    context.onPage { other -> if (other != tab) other.close() }
                    tab.onDialog { it.dismiss() }
                    val headers =
                        mapOf(
                            "Content-Security-Policy" to INTERACTIVE_POLICY,
                            "Cache-Control" to "no-store",
                            "Referrer-Policy" to "no-referrer",
                            "Permissions-Policy" to
                                "camera=(), microphone=(), geolocation=(), usb=()",
                            "X-Content-Type-Options" to "nosniff",
                        )
                    val key = file.source { it.canonical(path) }
                    context.route("**/*") { route ->
                        val request = route.request()
                        val response =
                            runCatching {
                                    require(active())
                                    file.source {
                                        interactiveResponse(
                                            it,
                                            host,
                                            request.url(),
                                            request.method(),
                                        )
                                    }
                                }
                                .getOrNull()
                        if (response == null) route.abort()
                        else {
                            val (mime, data) = response
                            route.fulfill(
                                Route.FulfillOptions()
                                    .setStatus(200)
                                    .setHeaders(headers)
                                    .setContentType(mime)
                                    .setBodyBytes(data)
                            )
                        }
                    }
                    tab.navigate(
                        URI("https", host, "/" + key, null).toASCIIString(),
                        com.microsoft.playwright.Page.NavigateOptions().setTimeout(20000.0),
                    )
                    loaded(tab)
                    while (active() && !tab.isClosed) tab.waitForTimeout(120.0)
                }
        }
    }
}

@Composable
internal fun InteractiveButton(file: File, page: Page) {
    var prompt by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    IconButton({ if (running) running = false else prompt = true }) {
        Icon(
            if (running) Icons.Outlined.StopCircle else Icons.Outlined.Code,
            if (running) "Close interactive view" else "Open interactive view",
        )
    }
    if (prompt)
        AlertDialog(
            { prompt = false },
            title = { Text("Open interactive view?") },
            text = {
                Text(
                    "Run this archive’s scripts in a separate temporary browser window. Use only trusted archives. Requires Edge on Windows or Chrome on macOS and Linux. Downloads, remote resources and service workers are restricted."
                )
            },
            confirmButton = {
                TextButton({
                    prompt = false
                    running = true
                }) {
                    Text("Open once")
                }
            },
            dismissButton = { TextButton({ prompt = false }) { Text("Cancel") } },
        )
    if (failure)
        AlertDialog(
            { failure = false },
            title = { Text("Interactive view unavailable") },
            text = {
                Text(
                    "Check your installed browser and the selected entry. Some web apps need online services or unsupported browser features."
                )
            },
            confirmButton = { TextButton({ failure = false }) { Text("Close") } },
        )
    if (running)
        LaunchedEffect(file, page) {
            try {
                withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext().job
                    runInteractive(file, page.path, false, { job.isActive }) {}
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure = true
            } finally {
                running = false
            }
        }
}
