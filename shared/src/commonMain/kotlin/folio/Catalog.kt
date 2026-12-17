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

internal val languageAliases =
    mapOf(
        "ara" to "Arabic",
        "ben" to "Bengali",
        "zho" to "Chinese",
        "nld" to "Dutch",
        "fra" to "French",
        "deu" to "German",
        "hin" to "Hindi",
        "ind" to "Indonesian",
        "ita" to "Italian",
        "jpn" to "Japanese",
        "kor" to "Korean",
        "pol" to "Polish",
        "por" to "Portuguese",
        "rus" to "Russian",
        "spa" to "Spanish",
        "swa" to "Swahili",
        "tur" to "Turkish",
        "ukr" to "Ukrainian",
        "vie" to "Vietnamese",
    )

internal fun matchingLanguages(query: String) =
    catalogLanguages.filter { (code, name) ->
        val term = query.trim()
        code.contains(term, true) ||
            name.contains(term, true) ||
            languageAliases[code]?.contains(term, true) == true
    }

internal val catalogLanguages =
    linkedMapOf(
        "" to "All languages",
        "eng" to "English",
        "ara" to "العربية",
        "ben" to "বাংলা",
        "zho" to "中文",
        "nld" to "Nederlands",
        "fra" to "Français",
        "deu" to "Deutsch",
        "hin" to "हिन्दी",
        "ind" to "Bahasa Indonesia",
        "ita" to "Italiano",
        "jpn" to "日本語",
        "kor" to "한국어",
        "pol" to "Polski",
        "por" to "Português",
        "rus" to "Русский",
        "spa" to "Español",
        "swa" to "Kiswahili",
        "tur" to "Türkçe",
        "ukr" to "Українська",
        "vie" to "Tiếng Việt",
    )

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
