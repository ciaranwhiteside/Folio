package folio

// Only generated numeric fragments enter attributes. Archive and notebook values are text.
private fun Appendable.htmlText(value: String) {
    for (c in value) when (c) {
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '&' -> append("&amp;")
        else -> append(if (c.isISOControl() && c !in "\n\r\t") ' ' else c)
    }
}

internal fun List<Clip>.writeGuide(out: Appendable, title: String, includeNotes: Boolean) {
    val heading = title.trim().ifBlank { "Reading guide" }
    with(out) {
        append("""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
<title>""")
        htmlText(heading)
        append("""</title>
<style>
:root{color-scheme:light dark;--paper:#fbf8ef;--ink:#142e29;--leaf:#00634e;--line:#c3d1c7}
@media(prefers-color-scheme:dark){:root{--paper:#102521;--ink:#faf6e9;--leaf:#97dec2;--line:#45655b}}
body{background:var(--paper);color:var(--ink);font:1.12rem/1.65 Georgia,serif;margin:auto;max-width:44rem;padding:clamp(1rem,5vw,4rem);overflow-wrap:anywhere}
h1,h2{line-height:1.12;text-wrap:balance;letter-spacing:-.025em}
h1{font-size:clamp(2.3rem,7vw,4rem);margin:.4em 0}
h2{font-size:1.65rem;margin:.5em 0}
header,article,nav{padding-block:1.6rem;border-bottom:1px solid var(--line)}
small,a,summary{color:var(--leaf);font:600 .95rem/1.5 system-ui,sans-serif}
summary{cursor:pointer}a{display:inline-block;padding:.55rem 0;text-underline-offset:.2em}
a:focus-visible,summary:focus-visible{outline:3px solid currentColor;outline-offset:4px}
blockquote{border-inline-start:.2rem solid var(--leaf);padding-inline-start:1.2rem;margin:1.4rem 0}
p{white-space:pre-wrap}article:target{border-top:3px solid var(--leaf)}
@media print{:root{--paper:white;--ink:black;--leaf:black;--line:#aaa}body{padding:0;font-size:11pt}nav,a{display:none}article{break-inside:avoid}}
</style></head><body>
<header id="top"><small>FOLIO &nbsp; / &nbsp; """)
        append(clipCount(this@writeGuide.size)).append("</small><h1 dir=\"auto\">")
        htmlText(heading)
        append("</h1></header>\n")
        if (this@writeGuide.size > 1) {
            append("<nav><details open><summary>Contents</summary><ol>")
            this@writeGuide.forEachIndexed { i, clip ->
                append("<li><a dir=\"auto\" href=\"#p$i\">")
                htmlText(clip.displayTitle.ifBlank { "Untitled" })
                append("</a></li>\n")
            }
            append("</ol></details></nav>")
        }
        append("<main>")
        this@writeGuide.forEachIndexed { i, clip ->
            append("<article id=\"p$i\"><small dir=\"auto\">${i + 1} &nbsp; · &nbsp; ")
            htmlText(clip.source.ifBlank { "Saved page" })
            append("</small><h2 dir=\"auto\">")
            htmlText(clip.displayTitle.ifBlank { "Untitled" })
            append("</h2>")
            if (includeNotes && clip.note.isNotBlank()) {
                append("<p dir=\"auto\">")
                htmlText(clip.note)
                append("</p>")
            } else for (quote in clip.exportQuotes()) {
                append("<blockquote dir=\"auto\">")
                htmlText(quote)
                append("</blockquote>")
            }
            if (this@writeGuide.size > 1) append("<a href=\"#top\">Back to contents ↑</a>")
            append("</article>\n")
        }
        append("</main></body></html>\n")
    }
}
