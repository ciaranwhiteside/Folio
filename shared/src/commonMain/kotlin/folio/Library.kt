package folio

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.StateFlow

data class Page(
    val book: String,
    val path: String,
    val title: String,
    val body: String = "",
    val anchor: String? = null,
    val matchText: String = "",
    // Transient passage request, deliberately excluded from history and backup encoding.
    val findPassage: String = "",
)

data class Book(
    val id: String,
    val title: String,
    val info: String,
    val pages: List<Page> = emptyList(),
    val editionFile: String = "",
    val archiveId: String = "",
)

data class Listing(
    val title: String,
    val url: String,
    val bytes: Long,
    val description: String,
    val flavour: String = "",
    val language: String = "",
    val date: String = "",
    val count: Int = 0,
    val pictures: Boolean? = null,
    val indexed: Boolean? = null,
)

data class Transfer(
    val id: String,
    val label: String,
    val status: String,
    val progress: Float? = null,
    val paused: Boolean = false,
    val speed: Long = 0,
    val seconds: Long? = null,
    val unmetered: Boolean = false,
    val retained: Long = 0,
    val canChangeNetwork: Boolean = false,
    val networkSavePending: Boolean = false,
    val total: Long = 0,
    val catalogUrl: String? = null,
    val removing: Boolean = false,
    val restartStamp: String? = null,
) {
    val canRestart get() = restartStamp != null
}

interface Transfers {
    @Composable fun NotificationControl() {}
    val supportsMeteredControl: Boolean
        get() = true

    val tasks: StateFlow<List<Transfer>>

    fun pause(id: String)

    fun resume(id: String)

    fun restart(confirmed: Transfer) {}

    fun setUnmetered(id: String, required: Boolean) {}

    fun cancel(id: String)

    suspend fun enqueue(item: Listing, unmetered: Boolean)

    fun available(): Long
}

data class StorageSnapshot(
    val available: Long,
    val copies: Map<String, Long>,
    val pending: Long,
    val indexes: Long = 0,
    val indexSizes: Map<String, Long> = emptyMap(),
) {
    val used
        get() = copies.values.sum() + pending + indexes
}

data class UpdateReport(
    val items: List<Listing> = emptyList(),
    val checked: String = "",
    val matched: Int = 0,
    val total: Int = 0,
    val busy: Boolean = false,
    val progress: Float = 0f,
    val failed: Boolean = false,
)

interface UpdateChecks {
    val report: StateFlow<UpdateReport>
    val scheduleLabel: String
    val automatic: StateFlow<Boolean>

    fun schedule(enabled: Boolean)

    fun refresh()

    fun cancel()
}

enum class NotebookFormat(val label: String, val filename: String, val mime: String) {
    Markdown("Markdown", "Folio-notebook.md", "text/markdown"),
    Quotes("Quotes", "Folio-quotes.md", "text/markdown"),
    References("RIS", "Folio-references.ris", "application/x-research-info-systems"),
    Guide("Reading guide", "Folio-guide.html", "text/html"),
    Epub("EPUB", "Folio-guide.epub", "application/epub+zip"),
    BibTeX("BibTeX", "Folio-references.bib", "application/x-bibtex"),
    Csl("CSL JSON", "Folio-references.json", "application/vnd.citationstyles.csl+json"),
}

data class GuideChapter(val title: String, val source: String, val paragraphs: List<String>)
class GuideBook(val title: String, val chapters: () -> Sequence<GuideChapter>)

typealias NotebookWriter = (Appendable) -> Unit

interface OfflineCatalog {
    suspend fun readCatalog(): CatalogCopy?

    suspend fun refreshCatalog(progress: (Float) -> Unit): CatalogCopy

    suspend fun deleteCatalog()
}

data class CatalogCopy(val items: List<Listing>, val date: String)

typealias NotebookMerge = suspend (List<Page>, List<Page>, Map<String, String>) -> Unit

class NotebookSnapshot private constructor(val entries: Map<String, String>) {
    constructor(saved: List<Page>, notes: List<Page>, sources: Map<String, String>) : this(
        mapOf(
            "saved" to saved.encode(),
            "notes" to notes.encode(),
            "saved-sources" to sources.map { Page(it.key, "", it.value) }.encode(),
        )
    )

    companion object {
        fun notesOnly(notes: List<Page>) = NotebookSnapshot(mapOf("notes" to notes.encode()))
    }
}

interface Platform {
    // Called off the UI thread. Return only once the supplied keys are durable.
    fun commitNotebook(snapshot: NotebookSnapshot)

    val offlineCatalog: OfflineCatalog?
        get() = null

    @Composable fun rememberEpubSaver(): ((GuideBook) -> Unit)? = null
    @Composable fun rememberNotebookSaver(format: NotebookFormat): ((NotebookWriter) -> Unit)? = null

    val updates: UpdateChecks?
        get() = null

    @Composable fun LibraryRecovery(scope: kotlinx.coroutines.CoroutineScope) {}
    @Composable fun CollectionTools(book: Book) {}
    @Composable fun SearchCoverage(book: Book) {}
    fun searchUpdates(book: Book): kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()

    @Composable fun VoiceSearch(result: (String) -> Unit) {}

    @Composable fun ReaderBar(page: Page, documentText: DocumentText?) {}
    @Composable fun ReaderActions(page: Page, documentText: DocumentText?) {}

    @Composable fun ShareCollection(book: Book) {}

    @Composable
    fun NotebookTools(
        saved: List<Page>,
        notes: List<Page>,
        sources: Map<String, String>,
        merge: NotebookMerge,
    ) {}

    suspend fun storage(): StorageSnapshot? = null
    suspend fun removeSearchIndex(book: Book): Boolean = false

    val openFileLabel: String get() = "Open ZIM, PDF or EPUB"
    val supportsPdfSearch: Boolean get() = true
    val supportsDownloads: Boolean
        get() = false

    fun read(key: String): String?

    fun write(key: String, value: String)

    suspend fun savePreference(key: String, value: String) = write(key, value)

    suspend fun cover(page: Page): androidx.compose.ui.graphics.ImageBitmap? = null

    fun positionSaver(key: String): ((String) -> Unit)? {
        if (read("track") == "false") return null
        return { value -> if (read("track") != "false") write(key, value) }
    }

    fun clearReadingPositions()

    val archives: StateFlow<List<Book>>
    val transfers: Transfers?
        get() = null

    val notice: StateFlow<String?>

    fun dismiss()

    fun removalDescription(book: Book) =
        "Remove this collection from Folio. The file stays on disk."

    suspend fun remove(book: Book): Boolean

    suspend fun random(book: Book): Page? = null

    suspend fun browseSnapshot(topic: String, language: String): List<Listing> = emptyList()

    suspend fun storeSnapshot(topic: String, language: String, items: List<Listing>) {}

    suspend fun catalog(query: String, language: String, start: Int): List<Listing>

    suspend fun excerpt(page: Page): String = page.body.substringBefore("\n\n")

    suspend fun nearbyTitles(book: Book, query: String): List<Page> = emptyList()

    suspend fun search(book: Book, query: String): List<Page>

    // A title batch may arrive before indexed text. Later batches may enrich an earlier path with an excerpt.
    suspend fun searchInStages(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ): List<Page> = search(book, query)

    suspend fun fullTextPage(book: Book, query: String, offset: Int): List<Page> = emptyList()

    suspend fun searchArchive(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ): List<Page> = searchInStages(book, query, early)

    suspend fun searchSingleDocument(
        book: Book,
        query: String,
        early: suspend (List<Page>) -> Unit,
    ): List<Page> = searchInStages(book, query, early)

    @Composable fun Article(page: Page, zoom: Int, dark: Boolean, navigate: (Page) -> Unit)
}

fun Long.sizeLabel(): String =
    when {
        this >= 1_000_000_000 -> "${this / 100_000_000 / 10.0} GB"
        this >= 1_000_000 -> "${this / 100_000 / 10.0} MB"
        this >= 1000 -> "${this / 1000} KB"
        else -> "$this B"
    }

fun List<Page>.updated(page: Page, toggle: Boolean = false): List<Page> {
    val rest = filterNot { it.book == page.book && it.path == page.path }
    return if (toggle && rest.size < size) rest else listOf(page) + rest
}

fun List<Page>.encode() =
    joinToString("") { page ->
        listOf(page.book, page.path, page.title).joinToString("") { "${it.length}:$it" }
    }

fun String.decode(books: List<Book>): List<Page> =
    runCatching {
            var cursor = 0
            fun next(): String {
                val end = indexOf(':', cursor)
                val length = substring(cursor, end).toInt()
                cursor = end + 1
                return substring(cursor, cursor + length).also { cursor += length }
            }
            buildList {
                while (cursor < length) {
                    val page = Page(next(), next(), next())
                    val book = books.find { it.id == page.book }
                    add(book?.pages?.find { it.path == page.path } ?: page)
                }
            }
        }
        .getOrDefault(emptyList())

private fun guide(id: String, title: String, vararg texts: Pair<String, String>) =
    Book(
        id,
        title,
        "${texts.size} articles",
        texts.mapIndexed { i, (name, body) -> Page(id, "$i", name, body) },
    )

val guides =
    listOf(
        guide(
            "sky",
            "The Night Sky",
            "The Milky Way" to
                """On a clear, moonless night far from town, look for a pale seam across the sky. It can look like a long cloud that refuses to drift. You’re seeing your own galaxy from the inside.

A view from the edge of a seat

Imagine sitting halfway out from the centre of a vast, flat stadium. Look up and there’s a scattering of lights. Look along the rows and thousands of lights overlap. Our solar system sits in a thin disc of stars. When we look along that disc, distant suns crowd into a band too dense for our eyes to separate.

The dark river

Run binoculars slowly along the band and its glow breaks into points. In places the stars seem to stop altogether. These dark patches are often much closer than the light behind them. Cold grains of dust absorb and scatter visible light, drawing a silhouette across the galaxy.

A second kind of map

Radio waves can pass through much of that dust. Hydrogen gas emits a faint signal at a wavelength of about 21 centimetres. As the gas moves relative to us, the wavelength shifts slightly. Astronomers use those shifts to trace spiral structure that no one has ever seen from above.

Look again after twenty minutes outside. As your eyes adjust, the band grows wider. Try sketching the gaps first. The shape of what you can’t see makes a surprisingly good map of where you are.""",
            "Moonlight" to
                """The Moon has a day side and a night side. Over a month we see the sunlit half from a changing angle. The curved line where day meets night is called the terminator.

Look along that line with binoculars. A mountain peak may catch the first rays of sunrise while its valley is still black. At full Moon the same landscape looks flat because most shadows point away from us.

A thin crescent sometimes cradles a faint grey disc. Sunlight has bounced off Earth, lit the lunar night, and travelled back to your eyes. From the Moon, our nearly full Earth would shine brightly.""",
            "Meteor showers" to
                """A comet sheds dust each time it passes close to the Sun. The grains spread along its orbit. When Earth crosses the trail, tiny particles strike the atmosphere at high speed and leave glowing streaks.

Trace several streaks backwards and they seem to meet. This point, the radiant, is a trick of perspective, like parallel railway tracks converging in the distance.

A wide view beats magnification. Find a dark patch of sky away from the radiant, where the streaks appear longer. The same stream returns around the same date each year.""",
        ),
        guide(
            "earth",
            "Wild Earth",
            "Forests in the clouds" to
                """A cloud forest can collect rain on a day without a shower. Wind carries fog between branches. Droplets strike leaves and moss, merge and fall. This is horizontal precipitation.

The wet canopy creates another forest in miniature. Ferns and orchids anchor themselves to bark. Fallen leaves gather in forks and slowly turn to soil high above the ground.

As the day warms, the cloud base can lift. A small change in height changes how many hours a ridge spends inside the cloud and how much water reaches the stream below.""",
            "Why mountains fold" to
                """Look at a striped cliff and follow one layer with your finger. A bed of rock that began as mud on a level seabed may now curve up and back like a folded blanket.

Under pressure deep in the crust, warm rock can change shape slowly without breaking. Layers of different strengths buckle together as a region shortens.

Erosion later cuts through the folds. A road cutting can reveal a cross section of a mountain range’s history in the space of a short walk.""",
            "The travelling seed" to
                """A maple seed falls like a tiny helicopter. Its heavy end drops first and the broad wing catches air. As it spins, a small vortex forms along the leading edge and helps keep the seed aloft.

Slowing the fall gives a breeze time to carry the seed away from the parent tree. The payoff is light. A seedling that lands beyond the canopy has a better chance of finding an opening.""",
        ),
        guide(
            "sea",
            "Ocean Life",
            "The midnight migration" to
                """At sunset an immense crowd rises through the ocean. Tiny crustaceans, fish and squid leave the darker water for the surface. By dawn many have sunk back hundreds of metres.

Near the surface, microscopic algae turn sunlight into food. Feeding here during the day makes small animals easy targets for hunters with keen eyes. Darkness changes that calculation.

The journey moves carbon too. Animals eat near the surface and release some of that carbon at depth. A daily escape from predators helps connect the atmosphere with the deep sea.""",
            "A reef after dark" to
                """A coral colony is a city of small animals called polyps. Many reef builders share their tissues with algae that make sugars in sunlight.

After dark, tentacles reach out to catch passing plankton. Beneath the living surface, each generation adds limestone to the skeleton left by earlier generations. The result can shelter fish, sponges and countless other neighbours.""",
            "Whale song" to
                """Sound travels through seawater more than four times as fast as it does through air. In deep water, changes in temperature and pressure can bend sound back towards a layer where it travels more slowly.

Low notes can carry over enormous distances. Humpback whales repeat phrases in long sequences that change over time. Neighbouring singers may pick up the same changes, giving researchers a way to watch a song travel between populations.""",
        ),
        guide(
            "past",
            "Ancient Worlds",
            "Writing in clay" to
                """Some early tablets from Mesopotamia record counts of grain and livestock. A reed pressed into soft clay made a quick and durable mark. Over time, scribes arranged wedge-shaped impressions into signs we call cuneiform.

A tablet could fit in one hand. A student might copy a sign again and again, smooth the surface and start over. Surviving exercises sometimes preserve the teacher’s careful example alongside a learner’s uneven attempts.""",
            "The colour of marble" to
                """Many ancient Greek sculptures once wore bright paint. Weather, burial and cleaning have removed much of it. A fold of cloth or a sheltered curl of hair can still hold a few grains of pigment.

Researchers shine different kinds of light on the surface to map faint traces. Egyptian blue, for example, can emit infrared light when illuminated. A camera sensitive to that glow can recover a pattern invisible to the eye.""",
            "Roads of the Andes" to
                """The Inca road network crossed deserts, high passes and deep valleys. A single solution could never suit the entire route. Builders cut steps into slopes, paved wet ground and suspended bridges made from bundled plant fibres across gorges.

Relay runners carried messages between stations. Storehouses along the road supplied travellers. The network depended as much on people maintaining those links as on the stone underfoot.""",
        ),
    )
