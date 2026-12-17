package folio

import java.io.File

internal typealias SharedTextSearch = (String, Int) -> List<Page>?

internal class SharedArchive(
    val file: File,
    val title: String,
    val search: SharedTextSearch? = null,
) {
    val size = file.length()
    private val modified = file.lastModified()
    val disposition = shareDisposition(title)

    init { require(file.isFile) }

    fun unchanged() = file.isFile && file.length() == size && file.lastModified() == modified
}

// Only display titles and sizes leave the device. Paths stay in the sender's session.
internal fun nearbyCatalog(items: List<SharedArchive>, reading: Boolean = false): ByteArray = buildString {
    append("""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Shared collections · Folio</title>
<style>
:root{color-scheme:light dark;--paper:#f8f6ec;--ink:#103c33;--line:#c6d5c9;--accent:#185d50}
@media(prefers-color-scheme:dark){:root{--paper:#0b1f1d;--ink:#fbf7e8;--line:#36524b;--accent:#ffcf83}}
body{margin:auto;max-width:42rem;background:var(--paper);color:var(--ink);padding:clamp(1rem,5vw,3rem);font:1rem/1.5 system-ui,sans-serif}
header{font:bold 1.5rem Georgia,serif;color:var(--accent)}h1{font:clamp(2rem,6vw,3rem)/1.1 Georgia,serif;margin:2rem 0 1rem}
p{max-width:55ch}ul{padding:0;list-style:none;border-top:1px solid var(--line);margin-top:2rem}
li{border-bottom:1px solid var(--line);display:flex;align-items:center;gap:1rem;flex-wrap:wrap;padding:.75rem 0}a{display:flex;align-items:center;justify-content:space-between;gap:1rem;flex-wrap:wrap;padding:.65rem .25rem;text-decoration:none;color:inherit}
strong{overflow-wrap:anywhere;flex:1 1 13rem}small{display:block;font-weight:400;margin-top:.25rem}
span{font-weight:600;color:var(--accent);text-decoration:underline;text-underline-offset:.25rem}
a:focus-visible{outline:3px solid var(--accent)}a:hover span{text-decoration-thickness:3px}
</style><header>Folio</header><main><h1>Shared collections</h1>
<p>Stay on this network and ask the sender to keep sharing while you ${if (reading) "read or download" else "download"}.</p><ul>""")
    items.forEachIndexed { i, item ->
        val title = item.title.take(512).trim().ifBlank { "Collection ${i + 1}" }
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        append("""<li><strong><bdi>$title</bdi><small>ZIM · ${item.size.sizeLabel()}</small></strong>""")
        if (reading) append("""<a href="read/$i"><span>Read →</span></a>""")
        append("""<a href="$i.zim" download><span>Download ↓</span></a></li>""")
    }
    append("</ul></main></html>")
}.encodeToByteArray()
