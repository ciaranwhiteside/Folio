package folio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

// Use explicit source names. A title such as "United States" must not match TED.
private val sourceNames =
    Regex(
        """(?i)(?<![\p{L}\p{N}])(wikipedia|wikivoyage|wiktionary|gutenberg|ted)(?![\p{L}\p{N}])"""
    )

fun topicCover(title: String): String? = sourceNames.find(title)?.value?.lowercase()

private val datedArchive = Regex("""_(?:[0-9]{4}-[0-9]{2}[a-z]?)\.zim$""")

private fun Listing.collectionKey(): String {
    val file = url.substringAfterLast('/')
    if (!file.endsWith(".zim")) return title
    val stem = file.replace(datedArchive, "").removeSuffix(".zim")
    return if (flavour.isBlank()) stem else stem.removeSuffix("_$flavour")
}

private val tedPrefix = Regex("^TED ted ", RegexOption.IGNORE_CASE)

internal fun Listing.subject(): String {
    if (title.equals("Project Gutenberg Library", true) && description.isNotBlank())
        return description.removePrefix("Project Gutenberg books: ").trim().ifEmpty { title }
    return title.replace(tedPrefix, "TED ")
}

internal fun Listing.languageLine(): String {
    val codes = language.split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct()
    return if (codes.size > 1) "${codes.size} languages"
    else catalogLanguages[language]?.takeIf { language.isNotBlank() } ?: language
}

internal enum class CatalogOrder(val label: String) {
    Relevant("Relevance"),
    Size("Smallest"),
    Date("Newest"),
    Name("A–Z"),
}

internal fun List<List<Listing>>.ordered(order: CatalogOrder) =
    when (order) {
        CatalogOrder.Relevant -> this
        CatalogOrder.Size ->
            sortedBy { group -> group.minOf { if (it.bytes > 0) it.bytes else Long.MAX_VALUE } }
        CatalogOrder.Date -> sortedByDescending { it.first().date }
        CatalogOrder.Name -> map { it.first().subject().lowercase() to it }
            .sortedBy { it.first }.map { it.second }
    }

private data class Language(val code: String, val short: String, val native: String, val english: String)

private val languages = listOf(
    Language("eng", "en", "English", "English"),
    Language("ara", "ar", "العربية", "Arabic"),
    Language("ben", "bn", "বাংলা", "Bengali"),
    Language("zho", "zh", "中文", "Chinese"),
    Language("nld", "nl", "Nederlands", "Dutch"),
    Language("fra", "fr", "Français", "French"),
    Language("deu", "de", "Deutsch", "German"),
    Language("hin", "hi", "हिन्दी", "Hindi"),
    Language("ind", "id", "Bahasa Indonesia", "Indonesian"),
    Language("ita", "it", "Italiano", "Italian"),
    Language("jpn", "ja", "日本語", "Japanese"),
    Language("kor", "ko", "한국어", "Korean"),
    Language("pol", "pl", "Polski", "Polish"),
    Language("por", "pt", "Português", "Portuguese"),
    Language("rus", "ru", "Русский", "Russian"),
    Language("spa", "es", "Español", "Spanish"),
    Language("swa", "sw", "Kiswahili", "Swahili"),
    Language("tur", "tr", "Türkçe", "Turkish"),
    Language("ukr", "uk", "Українська", "Ukrainian"),
    Language("vie", "vi", "Tiếng Việt", "Vietnamese"),
    Language("ron", "ro", "Română", "Romanian"),
    Language("fas", "fa", "فارسی", "Persian"),
    Language("heb", "he", "עברית", "Hebrew"),
    Language("ell", "el", "Ελληνικά", "Greek"),
    Language("fin", "fi", "Suomi", "Finnish"),
    Language("ces", "cs", "Čeština", "Czech"),
    Language("swe", "sv", "Svenska", "Swedish"),
    Language("slv", "sl", "Slovenščina", "Slovenian"),
    Language("cat", "ca", "Català", "Catalan"),
    Language("dan", "da", "Dansk", "Danish"),
    Language("bel", "be", "Беларуская", "Belarusian"),
    Language("eus", "eu", "Euskara", "Basque"),
    Language("bul", "bg", "Български", "Bulgarian"),
    Language("tam", "ta", "தமிழ்", "Tamil"),
    Language("hun", "hu", "Magyar", "Hungarian"),
    Language("lat", "la", "Latina", "Latin"),
    Language("aze", "az", "Azərbaycanca", "Azerbaijani"),
    Language("est", "et", "Eesti", "Estonian"),
    Language("cym", "cy", "Cymraeg", "Welsh"),
    Language("glg", "gl", "Galego", "Galician"),
    Language("srp", "sr", "Српски", "Serbian"),
    Language("tha", "th", "ไทย", "Thai"),
    Language("hye", "hy", "Հայերեն", "Armenian"),
    Language("hrv", "hr", "Hrvatski", "Croatian"),
    Language("nob", "nb", "Norsk bokmål", "Norwegian Bokmål"),
    Language("slk", "sk", "Slovenčina", "Slovak"),
    Language("epo", "eo", "Esperanto", "Esperanto"),
    Language("mar", "mr", "मराठी", "Marathi"),
    Language("urd", "ur", "اردو", "Urdu"),
    Language("lit", "lt", "Lietuvių", "Lithuanian"),
    Language("tel", "te", "తెలుగు", "Telugu"),
    Language("mkd", "mk", "Македонски", "Macedonian"),
    Language("kat", "ka", "ქართული", "Georgian"),
    Language("mal", "ml", "മലയാളം", "Malayalam"),
    Language("uzb", "uz", "Oʻzbekcha", "Uzbek"),
    Language("isl", "is", "Íslenska", "Icelandic"),
    Language("gle", "ga", "Gaeilge", "Irish"),
    Language("gla", "gd", "Gàidhlig", "Scottish Gaelic"),
    Language("nor", "no", "Norsk", "Norwegian"),
    Language("nno", "nn", "Nynorsk", "Norwegian Nynorsk"),
    Language("lav", "lv", "Latviešu", "Latvian"),
    Language("afr", "af", "Afrikaans", "Afrikaans"),
    Language("nep", "ne", "नेपाली", "Nepali"),
    Language("pan", "pa", "ਪੰਜਾਬੀ", "Punjabi"),
    Language("guj", "gu", "ગુજરાતી", "Gujarati"),
    Language("kan", "kn", "ಕನ್ನಡ", "Kannada"),
    Language("msa", "ms", "Bahasa Melayu", "Malay"),
    Language("tgl", "tl", "Tagalog", "Tagalog"),
    Language("sqi", "sq", "Shqip", "Albanian"),
    Language("bos", "bs", "Bosanski", "Bosnian"),
    Language("kur", "ku", "Kurdî", "Kurdish"),
    Language("amh", "am", "አማርኛ", "Amharic"),
    Language("mya", "my", "မြန်မာ", "Burmese"),
    Language("khm", "km", "ខ្មែរ", "Khmer"),
    Language("sin", "si", "සිංහල", "Sinhala"),
    Language("mon", "mn", "Монгол", "Mongolian"),
    Language("kaz", "kk", "Қазақша", "Kazakh"),
    Language("yor", "yo", "Yorùbá", "Yoruba"),
    Language("zul", "zu", "isiZulu", "Zulu"),
)

internal val catalogLanguages = linkedMapOf("" to "All languages").apply {
    languages.forEach { put(it.code, it.native) }
}
internal val languageAliases = languages.filter { it.native != it.english }.associate { it.code to it.english }
private val shortCodes = languages.associate { it.short to it.code }

private fun String.languageKey() = lowercase().map { c ->
    when (c) {
        in "áàâäăãå" -> 'a'
        in "čç" -> 'c'
        in "éèêëếệ" -> 'e'
        in "íìîï" -> 'i'
        'ñ' -> 'n'
        in "óòôöõ" -> 'o'
        in "šș" -> 's'
        'ț' -> 't'
        in "úùûü" -> 'u'
        'ž' -> 'z'
        else -> c
    }
}.joinToString("")

internal fun matchingLanguages(query: String, extra: Set<String> = emptySet(), ui: Navigation = Navigation.English): Map<String, String> {
    val term = query.trim().languageKey()
    val choices = catalogLanguages + (extra - catalogLanguages.keys).sorted().associateWith { it.uppercase() }
    if (term.isEmpty()) return choices
    val exact = shortCodes[term] ?: term
    choices[exact]?.let { return mapOf(exact to it) }
    return choices.filter { (code, name) ->
        code.contains(term) || ui.catalog(name).languageKey().contains(term) ||
            languageAliases[code]?.languageKey()?.contains(term) == true
    }
}

internal fun List<Listing>.languageCounts(
    source: String = "", criteria: SourceCriteria = SourceCriteria(), check: () -> Unit = {},
): Map<String, Int> {
    val counts = mutableMapOf("" to 0)
    val seen = hashSetOf<String>()
    val candidates = localCatalogSearch(criteria.term, "", source, check)
    candidates.forEachIndexed { i, item ->
        if (i % 128 == 0) check()
        if (!seen.add(item.url) || !criteria.matches(item)) return@forEachIndexed
        counts[""] = counts.getValue("") + 1
        item.language.split(',').map { it.trim().lowercase() }.distinct().forEach { code ->
            if (code.length == 3 && code.all { it in 'a'..'z' }) counts[code] = (counts[code] ?: 0) + 1
        }
    }
    return counts
}

fun Listing.transferTitle() =
    listOf(subject(), languageLine(), editionName(), date)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

internal fun Listing.editionName() =
    when (flavour) {
        "maxi" -> "Full"
        "mini" -> "Mini"
        "nopic" -> "Text only"
        "" -> "Download"
        else -> flavour.replaceFirstChar { it.uppercase() }
    }

internal data class EditionFilters(
    val small: Boolean = false,
    val images: Boolean = false,
    val indexed: Boolean = false,
    val available: Long? = null,
    val extraByUrl: Map<String, Long> = emptyMap(),
    val previewSpace: Long? = null,
) {
    val active get() = small || images || indexed || available != null

    fun matches(item: Listing) = blockers(item) == 0

    fun blockers(item: Listing): Int {
        var mask = 0
        if (small && item.bytes !in 1..999_999_999) mask = mask or CatalogConstraint.Size.bit
        if (images && item.pictures != true) mask = mask or CatalogConstraint.Images.bit
        if (indexed && (item.indexed != true || item.isMapDownload)) mask = mask or CatalogConstraint.Index.bit
        if (available != null && !item.fits(available, extraByUrl[item.url] ?: item.bytes))
            mask = mask or CatalogConstraint.Space.bit
        return mask
    }
}

internal enum class CatalogConstraint(val label: String) {
    Size("Any size"), Images("Images optional"), Index("Index optional"),
    Space("Ignore storage limit"), Updates("Include other editions");

    val bit get() = 1 shl ordinal
}

internal data class CatalogAlternative(val changes: List<CatalogConstraint>, val count: Int)

// Each minimal mask has no smaller successful subset, so its own count is exact.
private fun alternatives(counts: IntArray): List<CatalogAlternative> =
    counts.indices.filter { mask ->
        mask != 0 && counts[mask] > 0 && (1 until mask).none { it and mask == it && counts[it] > 0 }
    }.map { mask ->
        CatalogAlternative(CatalogConstraint.entries.filter { it.bit and mask != 0 }, counts[mask])
    }.sortedWith(compareBy<CatalogAlternative> { CatalogConstraint.Space in it.changes }
        .thenBy { it.changes.size }.thenByDescending { it.count }).take(5)

internal fun editions(items: List<Listing>, small: Boolean, images: Boolean = false) =
    editions(items, EditionFilters(small, images))

internal fun editions(items: List<Listing>, filters: EditionFilters) =
    CatalogEntries(items, EditionIndex(emptyList())).select(filters, CatalogOrder.Relevant, false).groups

internal class CatalogSelection(
    val groups: List<List<Listing>>, val count: Int,
    val alternatives: List<CatalogAlternative>,
    val afterToggle: Map<CatalogConstraint, Int>,
)

// Cache edition identity and installed-version checks independently of filter changes.
internal class CatalogEntries(items: List<Listing>, installed: EditionIndex, check: () -> Unit = {}) {
    private class Entry(val item: Listing, val key: Triple<String, String, String>, val update: Boolean)
    private val rows = ArrayList<Entry>(items.size)
    val updates: Int

    init {
        val seen = hashSetOf<String>()
        var count = 0
        items.forEachIndexed { i, item ->
            if (i % 256 == 0) check()
            if (seen.add(item.url)) {
                val update = installed.seriesCount > 0 && installed.update(item)
                if (update) count++
                rows.add(Entry(item, Triple(item.collectionKey(), item.language, item.date), update))
            }
        }
        updates = count
    }

    fun select(filters: EditionFilters, order: CatalogOrder, updatesOnly: Boolean,
        check: () -> Unit = {}): CatalogSelection {
        val groups = linkedMapOf<Triple<String, String, String>, MutableList<Listing>>()
        val counts = IntArray(1 shl CatalogConstraint.entries.size)
        var small = 0
        var images = 0
        var indexed = 0
        var fits = 0
        var updates = 0
        rows.forEachIndexed { i, row ->
            if (i % 256 == 0) check()
            var mask = filters.blockers(row.item)
            if (updatesOnly && !row.update) mask = mask or CatalogConstraint.Updates.bit
            counts[mask]++
            if (mask == 0) {
                val item = row.item
                groups.getOrPut(row.key) { mutableListOf() }.add(item)
                if (item.bytes in 1..999_999_999) small++
                if (item.pictures == true) images++
                if (item.indexed == true && !item.isMapDownload) indexed++
                if (filters.previewSpace != null &&
                    item.fits(filters.previewSpace, filters.extraByUrl[item.url] ?: item.bytes)) fits++
                if (row.update) updates++
            }
        }
        val sorted = groups.values.mapIndexed { i, variants ->
            if (i % 256 == 0) check()
            if (variants.size > 1) variants.sortBy { if (it.bytes > 0) it.bytes else Long.MAX_VALUE }
            variants
        }.ordered(order)
        check()
        // Removing a filter recovers only editions blocked by that filter alone.
        val toggles = buildMap {
            fun option(key: CatalogConstraint, active: Boolean, matches: Int) {
                put(key, if (active) counts[0] + counts[key.bit] else matches)
            }
            option(CatalogConstraint.Size, filters.small, small)
            option(CatalogConstraint.Images, filters.images, images)
            option(CatalogConstraint.Index, filters.indexed, indexed)
            option(CatalogConstraint.Updates, updatesOnly, updates)
            if (filters.available != null || filters.previewSpace != null)
                option(CatalogConstraint.Space, filters.available != null, fits)
        }
        return CatalogSelection(sorted, counts[0], if (counts[0] == 0) alternatives(counts) else emptyList(), toggles)
    }
}

@Composable
internal fun ArchiveMark(title: String, size: Int) {
    val colors = listOf(0xff103c33, 0xff145d63, 0xff954553, 0xff234a91, 0xff895029)
    val base = Color(colors[title.hashCode().mod(colors.size)])
    Box(
        Modifier.size(size.dp)
            .background(
                Brush.linearGradient(listOf(base.copy(alpha = .78f), base)),
                RoundedCornerShape((size / 4).dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title.take(1).uppercase(),
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (size * .53).sp,
            color = Color.White,
        )
    }
}
