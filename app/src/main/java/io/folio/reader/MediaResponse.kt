package io.folio.reader

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse

internal fun ArticleSource.mediaResponse(request: WebResourceRequest): WebResourceResponse? {
    val path = request.url.path.orEmpty().removePrefix("/")
    val range = request.requestHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
    if (
        range == null &&
            path.substringAfterLast('.').lowercase() !in
                setOf("webm", "mp4", "ogg", "oga", "ogv", "mp3", "m4a", "wav", "opus", "flac")
    )
        return null
    val zim = runCatching { openStreamSource() }.getOrNull() ?: return null
    var transferred = false
    try {
        val (type, length) = runCatching { zim.media(path) }.getOrNull() ?: return null
        val window =
            byteWindow(range, length)
                ?: return WebResourceResponse(
                    type,
                    null,
                    416,
                    "Range Not Satisfiable",
                    mapOf("Content-Range" to "bytes */$length"),
                    "".byteInputStream(),
                )
        val count = window.last - window.first + 1
        val headers = mutableMapOf("Accept-Ranges" to "bytes", "Content-Length" to count.toString())
        if (range != null) headers["Content-Range"] = "bytes ${window.first}-${window.last}/$length"
        return WebResourceResponse(
                type,
                null,
                if (range == null) 200 else 206,
                if (range == null) "OK" else "Partial Content",
                headers,
                zim.mediaStream(window.first, count),
            )
            .also { transferred = true }
    } finally {
        if (!transferred) zim.close()
    }
}
