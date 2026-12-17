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

internal fun Listing.subject(): String {
    if (title.equals("Project Gutenberg Library", true) && description.isNotBlank())
        return description.removePrefix("Project Gutenberg books: ").trim().ifEmpty { title }
    return title.replace(Regex("^TED ted ", RegexOption.IGNORE_CASE), "TED ")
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
        CatalogOrder.Name -> sortedBy { it.first().subject().lowercase() }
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
) {
    val active get() = small || images || indexed || available != null

    fun matches(item: Listing) =
        (!images || item.pictures == true) &&
            (!small || item.bytes in 1..999_999_999) &&
            (!indexed || item.indexed == true && !item.isMapDownload) &&
            (available == null || item.fits(available, extraByUrl[item.url] ?: item.bytes))
}

internal fun editions(items: List<Listing>, small: Boolean, images: Boolean = false) =
    editions(items, EditionFilters(small, images))

internal fun editions(items: List<Listing>, filters: EditionFilters) =
    items
        .distinctBy { it.url }
        .filter(filters::matches)
        .groupBy { Triple(it.collectionKey(), it.language, it.date) }
        .values
        .map { variants -> variants.sortedBy { if (it.bytes > 0) it.bytes else Long.MAX_VALUE } }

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
