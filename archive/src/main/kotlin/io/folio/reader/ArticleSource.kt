package io.folio.reader

import folio.LocalZim
import java.net.URI

interface ArticleSource {
    fun titles(start: Int): Pair<Int, List<Pair<String, String>>> = error("No index")

    fun openStreamSource(): LocalZim? = null

    fun mime(path: String): String? = null

    fun documentStream(path: String): java.io.InputStream = resource(path).second.inputStream()

    fun canonical(path: String): String

    fun resource(path: String): Pair<String, ByteArray>
}

internal fun readerMime(mime: String) =
    when (val type = mime.substringBefore(';').trim().lowercase()) {
        "application/xhtml+xml",
        "application/html" -> "text/html"
        else -> type
    }

internal fun assetPath(path: String, raw: String): String? {
    if (raw.isBlank() || raw.length > 2048 || raw.contains('\\')) return null
    return runCatching {
            val uri =
                URI("https", "folio.invalid", "/" + path, null)
                    .resolve(raw.replace(" ", "%20"))
                    .normalize()
            require(uri.scheme == "https" && uri.authority == "folio.invalid")
            uri.path.removePrefix("/").takeIf {
                ".." !in it.split('/') && '\\' !in it && '\u0000' !in it
            }
        }
        .getOrNull()
}
