package io.folio.reader

import folio.PdfSection
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.*

// Optional navigation metadata only. Never interpret scripts, launch actions or file URLs.
// A malformed or unsupported index leaves the platform renderer in charge of the PDF.
internal suspend fun pdfBookmarks(file: File, count: Int): List<PdfSection> = withContext(Dispatchers.IO) {
    try {
        file.inputStream().use { input -> pdfBookmarks(input.channel, count) }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { emptyList() }
}

// Android unlinks staged content immediately after opening the renderer.
internal suspend fun pdfBookmarks(input: FileChannel, count: Int): List<PdfSection> = withContext(Dispatchers.IO) {
    try {
        synchronized(input) { BookmarkIndex(input) { ensureActive() }.read(count) }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { emptyList() }
}

private data class PdfRef(val id: Int, val generation: Int)
private data class PdfName(val value: String)
private typealias Dictionary = Map<*, *>

private class Tokens(val data: ByteArray, var pos: Int = 0) {
    private var budget = 60000
    private fun peek() = data.getOrNull(pos)?.toInt()?.and(255) ?: -1
    private fun take(): Int = peek().also { require(it >= 0); pos++ }
    private fun space(c: Int) = c in 0..32
    private fun skip() {
        while (true) {
            while (space(peek())) pos++
            if (peek() != 37) return
            while (peek() >= 0 && peek() != 10 && peek() != 13) pos++
        }
    }
    fun word(): String {
        skip()
        val start = pos
        while (peek() > 32 && peek().toChar() !in "()<>[]{}/%") pos++
        require(pos > start && pos - start <= 128)
        return String(data, start, pos - start, Charsets.ISO_8859_1)
    }
    fun number() = word().toInt()
    private fun literal(): String {
        var nesting = 1
        val out = StringBuilder()
        while (nesting != 0) {
            require(out.length < 16384)
            when (val c = take()) {
                40 -> { nesting++; out.append('(') }
                41 -> { nesting--; if (nesting > 0) out.append(')') }
                92 -> when (val escaped = take()) {
                    10 -> Unit
                    13 -> if (peek() == 10) pos++
                    110, 114, 116, 98, 102 -> out.append(' ')
                    in 48..55 -> {
                        var n = escaped - 48
                        repeat(2) { if (peek() in 48..55) n = n * 8 + take() - 48 }
                        out.append((n and 255).toChar())
                    }
                    else -> out.append(escaped.toChar())
                }
                else -> out.append(c.toChar())
            }
        }
        return out.toString()
    }
    fun value(depth: Int = 0): Any {
        require(depth < 32 && --budget >= 0)
        skip()
        when (peek()) {
            47 -> {
                pos++
                val name = buildString {
                    while (peek() > 32 && peek().toChar() !in "()<>[]{}/%") {
                        require(length < 1024)
                        val c = take()
                        append(if (c == 35) (take().toChar().digitToInt(16) * 16 +
                            take().toChar().digitToInt(16)).toChar() else c.toChar())
                    }
                }
                return PdfName(name)
            }
            40 -> { pos++; return literal() }
            91 -> {
                pos++
                val list = mutableListOf<Any>()
                skip()
                while (peek() != 93) { list.add(value(depth + 1)); skip() }
                pos++
                return list
            }
            60 -> {
                pos++
                if (peek() == 60) {
                    pos++
                    val map = mutableMapOf<String, Any>()
                    skip()
                    while (peek() != 62) {
                        val key = value(depth + 1) as PdfName
                        map[key.value] = value(depth + 1)
                        skip()
                    }
                    pos++
                    require(take() == 62)
                    return map
                }
                return buildString {
                    skip()
                    while (peek() != 62) {
                        require(length < 16384)
                        val a = take().toChar().digitToInt(16)
                        skip()
                        val b = if (peek() == 62) 0 else take().toChar().digitToInt(16)
                        append((a * 16 + b).toChar())
                        skip()
                    }
                    pos++
                }
            }
        }
        val token = word()
        val n = token.toIntOrNull() ?: return Unit
        val saved = pos
        skip()
        if (peek() in 48..57) {
            val generation = word().toIntOrNull()
            skip()
            if (generation != null && peek() == 82) { pos++; return PdfRef(n, generation) }
        }
        pos = saved
        return n
    }

    fun stream(dict: Dictionary): ByteArray {
        require(word() == "stream")
        if (peek() == 13) pos++
        if (peek() == 10) pos++
        val length = dict["Length"] as Int
        require(length in 1..(data.size - pos))
        val bytes = data.copyOfRange(pos, pos + length)
        fun single(key: String): Any? = when (val v = dict[key]) {
            is List<*> -> v.single()
            else -> v
        }
        if (dict["Filter"] == null) return bytes
        require(single("Filter") == PdfName("FlateDecode"))
        val raw = InflaterInputStream(bytes.inputStream()).use { it.limitedBytes(4_000_000) }
        val params = single("DecodeParms") ?: return raw
        require(params is Dictionary)
        val predictor = params["Predictor"] ?: 1
        if (predictor == 1) return raw
        require(predictor is Int && predictor in 10..15)
        require((params["BitsPerComponent"] ?: 8) == 8)
        val colors = (params["Colors"] ?: 1) as Int
        val columns = (params["Columns"] ?: 1) as Int
        require(colors in 1..32 && columns in 1..(raw.size / colors))
        val stride = columns * colors
        require(raw.size % (stride + 1) == 0)
        val decoded = ByteArray(raw.size - raw.size / (stride + 1))
        var src = 0
        var dst = 0
        while (src < raw.size) {
            val filter = raw[src++].toInt()
            repeat(stride) { x ->
                val left = if (x < colors) 0 else decoded[dst - colors].toInt() and 255
                val up = if (dst < stride) 0 else decoded[dst - stride].toInt() and 255
                val prediction = when (filter) {
                    0 -> 0
                    1 -> left
                    2 -> up
                    3 -> (left + up) / 2
                    4 -> {
                        val corner = if (x < colors || dst < stride) 0 else decoded[dst - stride - colors].toInt() and 255
                        val p = left + up - corner
                        val a = kotlin.math.abs(p - left)
                        val b = kotlin.math.abs(p - up)
                        val c = kotlin.math.abs(p - corner)
                        if (a <= b && a <= c) left else if (b <= c) up else corner
                    }
                    else -> error("Unknown PNG filter")
                }
                decoded[dst++] = (raw[src++].toInt() + prediction).toByte()
            }
        }
        return decoded
    }
}

private class BookmarkIndex(val input: FileChannel, val check: () -> Unit) {
    private data class Location(val offset: Int, val generation: Int, val packed: Boolean = false)
    private val locations = hashMapOf<Int, Location>()
    private var remaining = 32_000_000
    private var diskBudget = 128_000_000
    private var parseBudget = 48_000_000
    private var xrefBudget = 250000
    private fun parse(t: Tokens): Any {
        val start = t.pos
        val value = t.value()
        parseBudget -= t.pos - start
        require(parseBudget >= 0)
        return value
    }
    private var reads = 0
    private var buffer = ByteArray(0)
    private var base = -1
    private fun load(offset: Int, size: Int): Tokens {
        check()
        require(offset >= 0 && offset < input.size() && ++reads <= 100000)
        val length = minOf(input.size() - offset, size.toLong()).toInt()
        if (base < 0 || offset < base || offset - base + length > buffer.size) {
            base = offset
            buffer = ByteArray(minOf(input.size() - offset, maxOf(65536, length).toLong()).toInt())
            diskBudget -= buffer.size
            require(diskBudget >= 0)
            // Positional reads leave the renderer's shared file offset untouched.
            val target = ByteBuffer.wrap(buffer)
            while (target.hasRemaining()) {
                check()
                require(input.read(target, offset.toLong() + target.position()) > 0)
            }
        }
        return Tokens(buffer, offset - base)
    }
    private fun stream(tokens: Tokens, dict: Dictionary): ByteArray {
        require(remaining > 0)
        return tokens.stream(dict).also { remaining -= it.size }
    }
    private fun xref(offset: Int): Dictionary {
        val t = load(offset, 4_000_000)
        val first = t.word()
        if (first == "xref") {
            while (true) {
                val next = t.word()
                if (next == "trailer") return t.value() as Dictionary
                val start = next.toInt()
                val size = t.number()
                require(size in 0..200000 && (xrefBudget - size) >= 0)
                xrefBudget -= size
                repeat(size) { i ->
                    if (i % 1024 == 0) check()
                    val address = t.number()
                    val gen = t.number()
                    val used = t.word() == "n"
                    locations.putIfAbsent(start + i, Location(if (used) address else -1, gen))
                }
            }
        }
        require(first.toInt() > 0 && t.number() == 0 && t.word() == "obj")
        val dict = t.value() as Dictionary
        require(dict["Type"] == PdfName("XRef"))
        val data = stream(t, dict)
        val widths = (dict["W"] as List<*>).map { it as Int }
        require(widths.size == 3 && widths.all { it in 0..4 })
        var at = 0
        fun read(width: Int): Int {
            var n = 0
            repeat(width) { n = n * 256 + (data[at++].toInt() and 255) }
            return n
        }
        val ranges = dict["Index"] as? List<*> ?: listOf(0, dict["Size"])
        for (i in ranges.indices step 2) {
            val start = ranges[i] as Int
            val size = ranges[i+1] as Int
            require(size in 0..200000 && (xrefBudget - size) >= 0)
            xrefBudget -= size
            repeat(size) { j ->
                if (j % 1024 == 0) check()
                val kind = if (widths[0] == 0) 1 else read(widths[0])
                val address = read(widths[1])
                val gen = read(widths[2])
                locations.putIfAbsent(start + j, Location(if (kind in 1..2) address else -1, gen, kind == 2))
            }
        }
        return dict
    }
    private var lastStream = -1
    private var packedData = ByteArray(0)
    private var positions = emptyMap<Int, Int>()
    private fun tokens(ref: PdfRef, size: Int): Tokens {
        val loc = locations.getValue(ref.id)
        require(!loc.packed && ref.generation == loc.generation)
        val t = load(loc.offset, size)
        require(t.number() == ref.id && t.number() == ref.generation && t.word() == "obj")
        return t
    }
    private fun resolve(value: Any?): Any? {
        if (value !is PdfRef) return value
        check()
        val loc = locations.getValue(value.id)
        if (!loc.packed) return parse(tokens(value, 16384))
        require(value.generation == 0)
        if (loc.offset != lastStream) {
            val t = tokens(PdfRef(loc.offset, 0), 4_000_000)
            val dict = t.value() as Dictionary
            require(dict["Type"] == PdfName("ObjStm"))
            packedData = stream(t, dict)
            val table = Tokens(packedData)
            val first = dict["First"] as Int
            val n = dict["N"] as Int
            require(n in 1..10000)
            positions = buildMap { repeat(n) { put(table.number(), first + table.number()) } }
            lastStream = loc.offset
        }
        return parse(Tokens(packedData, positions.getValue(value.id)))
    }

    fun read(count: Int): List<PdfSection> {
        val tail = load((input.size() - 4096).coerceAtLeast(0).toInt(), 4096)
        val trailer = String(tail.data, Charsets.ISO_8859_1)
        var offset = trailer.substringAfterLast("startxref").trimStart().takeWhile { it.isDigit() }.toInt()
        var root: PdfRef? = null
        val visited = hashSetOf<Int>()
        while (visited.add(offset)) {
            require(visited.size <= 12)
            val index = xref(offset)
            require(index["Encrypt"] == null)
            if (root == null) root = index["Root"] as? PdfRef
            offset = index["Prev"] as? Int ?: break
        }
        val catalog = resolve(root) as Dictionary
        val outline = resolve(catalog["Outlines"]) as? Dictionary ?: return emptyList()
        val pages = hashMapOf<PdfRef, Int>()
        val nodes = hashSetOf<PdfRef>()
        fun visit(ref: PdfRef, depth: Int) {
            require(depth < 40 && nodes.add(ref) && nodes.size <= 50000)
            val node = resolve(ref) as Dictionary
            if (node["Type"] == PdfName("Page")) pages[ref] = pages.size
            else for (kid in resolve(node["Kids"]) as List<*>) visit(kid as PdfRef, depth + 1)
        }
        visit(catalog["Pages"] as PdfRef, 0)
        require(pages.size == count)
        // A named destination can live in the old Dests dictionary or a name tree.
        // Retain only page numbers, never arbitrary nested PDF values.
        fun direct(raw: Any?): Int? {
            val resolved = resolve(raw)
            val dest = if (resolved is Dictionary) resolve(resolved["D"]) else resolved
            val page = (dest as? List<*>)?.firstOrNull() as? PdfRef
            return pages[page]
        }
        val named by lazy {
            val mapped = hashMapOf<String, Int>()
            val old = resolve(catalog["Dests"]) as? Dictionary
            old?.forEach { (key, destination) ->
                if (key is String) direct(destination)?.let { mapped[key] = it }
            }
            val branches = hashSetOf<PdfRef>()
            fun branch(raw: Any?, depth: Int) {
                if (depth >= 24 || (raw is PdfRef && !branches.add(raw))) return
                val node = resolve(raw) as? Dictionary ?: return
                val pairs = resolve(node["Names"]) as? List<*>
                if (pairs != null) for (i in 0 until pairs.lastIndex step 2) {
                    val name = pairs[i] as? String ?: continue
                    require(mapped.size < 20000)
                    direct(pairs[i + 1])?.let { mapped[name] = it }
                }
                val kids = resolve(node["Kids"]) as? List<*>
                kids?.forEach { branch(it, depth + 1) }
            }
            branch((resolve(catalog["Names"]) as? Dictionary)?.get("Dests"), 0)
            mapped
        }
        val results = mutableListOf<PdfSection>()
        val seen = hashSetOf<PdfRef>()
        fun walk(first: Any?, depth: Int) {
            var ref = first as? PdfRef
            while (ref != null && seen.size < 10000 && seen.add(ref)) {
                val item = resolve(ref) as Dictionary
                val action = if (item["Dest"] == null) resolve(item["A"]) as? Dictionary else null
                val dest = item["Dest"] ?: action?.takeIf { it["S"] == PdfName("GoTo") }?.get("D")
                val number = when (val target = resolve(dest)) {
                    is PdfName -> named[target.value]
                    is String -> named[target]
                    else -> direct(target)
                }
                val title = (resolve(item["Title"]) as? String)?.let { raw ->
                    val bytes = raw.toByteArray(Charsets.ISO_8859_1)
                    when {
                        raw.startsWith("\u00fe\u00ff") -> String(bytes, Charsets.UTF_16)
                        raw.startsWith("\u00ef\u00bb\u00bf") -> bytes.decodeToString(3)
                        else -> raw
                    }.trim().take(300)
                }
                if (number != null && !title.isNullOrBlank()) results.add(PdfSection(title, number, depth))
                if (depth < 32) walk(item["First"], depth + 1)
                ref = item["Next"] as? PdfRef
            }
        }
        walk(outline["First"], 0)
        return results
    }
}
