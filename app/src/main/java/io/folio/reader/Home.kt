package io.folio.reader

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.*
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.PathParser
import androidx.core.graphics.toColorInt
import androidx.core.view.*
import folio.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*

/** Recycle rows and defer the Compose reader, catalog and native engine until requested. */
class MainActivity : ComponentActivity() {
    private val library by lazy { (application as FolioApp).store }
    private val scope = MainScope()

    private fun night() =
        library.read("dark")?.toBoolean()
            ?: ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES)

    private val nav by lazy { Navigation.read(library) }
    private val dark by lazy { night() }

    private fun tone(day: String, night: String) = (if (dark) night else day).toColorInt()

    private val ink by lazy { tone("#102E29", "#FBF8EF") }
    private val dim by lazy { tone("#50665E", "#B6CBC1") }
    private val sheet by lazy { tone("#FBF8EF", "#0D201E") }
    private val soft by lazy { tone("#E9EFE5", "#203A34") }
    private val accent by lazy { tone("#075A48", "#8EE2BD") }
    private val tint by lazy { tone("#D4EBDC", "#235447") }
    private val adapter = Shelf()
    private lateinit var list: ListView
    private lateinit var title: TextView
    private lateinit var feature: Spotlight

    // Take over only horizontal drags. Taps and vertical scrolling remain native.
    private inner class Spotlight : FrameLayout(this@MainActivity) {
        private var x0 = 0f
        private var y0 = 0f
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        var turn: (Int) -> Unit = {}

        // Artwork must fill the text panel without imposing its native pixel height.
        // This also prevents a late article photograph from moving the whole shelf.
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (childCount != 2) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                return
            }
            val panel = getChildAt(1)
            measureChild(panel, widthMeasureSpec, heightMeasureSpec)
            setMeasuredDimension(panel.measuredWidthAndState, panel.measuredHeightAndState)
            getChildAt(0).measure(
                MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY),
            )
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = event.x
                    y0 = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = kotlin.math.abs(event.x - x0)
                    if (dx > slop && dx > 1.5f * kotlin.math.abs(event.y - y0)) {
                        parent.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (
                event.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(event.x - x0) > 36.dp
            ) {
                turn(if (event.x < x0) 1 else -1)
            }
            return true
        }
    }

    private lateinit var transfers: TextView
    private var pinned = setOf<String>()
    private var alphabetical = false
    private var dense = false
    private var gallery = false
    private val columns
        get() =
            when {
                !gallery ||
                    resources.configuration.screenWidthDp < 350 ||
                    resources.configuration.fontScale > 1.35f -> 1
                resources.configuration.screenWidthDp >= 640 -> 3
                else -> 2
            }

    private var shelfKind = ShelfKind.All
    private lateinit var shelfBar: HorizontalScrollView
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("shelf", shelfKind.name)
        super.onSaveInstanceState(outState)
    }
    private lateinit var filter: LinearLayout
    private var featured = 0
    private var job: Job? = null
    private var coverJob: Job? = null
    private val picker =
        registerForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.size > 1) {
                dialog()
                    .setTitle("Add ${uris.size} files?")
                    .setMessage(
                        "Open the selected ZIMs, PDFs and EPUBs in place. Keep the files where they are so Folio can find them."
                    )
                    .setPositiveButton("Add to library") { _, _ -> library.linkBatch(uris) }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            val uri = uris.singleOrNull()
            if (uri != null)
                scope.launch {
                    val (name, format) =
                        withContext(Dispatchers.IO) {
                            val name =
                                runCatching {
                                        contentResolver
                                            .query(
                                                uri,
                                                arrayOf(
                                                    android.provider.OpenableColumns.DISPLAY_NAME
                                                ),
                                                null,
                                                null,
                                                null,
                                            )
                                            ?.use {
                                                if (it.moveToFirst()) it.getString(0) else null
                                            }
                                    }
                                    .getOrNull() ?: uri.lastPathSegment.orEmpty()
                            val ext =
                                when (runCatching { contentResolver.getType(uri) }.getOrNull()) {
                                    "application/pdf" -> "pdf"
                                    "application/epub+zip" -> "epub"
                                    else -> name.substringAfterLast('.', "").lowercase()
                                }
                            name to ext
                        }
                    if (format == "pdf" || format == "epub") {
                        library.link(uri, name, format)
                        return@launch
                    }
                    dialog()
                        .setTitle(localImportLabel(name))
                        .setMessage(
                            "Open a trusted local file in place to save space. Copy it into Folio for a verified copy that stays available if the original moves."
                        )
                        .setPositiveButton("Open in place") { _, _ -> library.link(uri) }
                        .setNeutralButton("Copy into Folio") { _, _ ->
                            library.transfers.importFile(uri, name)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
        }

    private fun dialog() =
        AlertDialog.Builder(
            this,
            if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert,
        )

    private fun open(
        tab: Int = 0,
        book: Book? = null,
        page: Page? = null,
        search: Boolean = false,
        preferences: Boolean = false,
        tabs: Boolean = false,
    ) {
        startActivity(
            Intent(this, WorkspaceActivity::class.java).apply {
                putExtra("tabs", tabs)
                putExtra("tab", tab)
                putExtra("search", search)
                putExtra("preferences", preferences)
                if (book != null && book.id.startsWith("link-doc-") && page == null) {
                    putExtra("page", listOf(Page(book.id, "", book.title)).encode())
                } else
                    book?.let {
                        putExtra("book", it.id)
                        putExtra("title", it.title)
                        putExtra("info", it.info)
                    }
                page?.let { putExtra("page", listOf(it).encode()) }
            }
        )
    }

    private val Int.dp
        get() = if (this <= 0) this else (this * resources.displayMetrics.density).roundToInt()

    private fun row(column: Boolean = false) =
        LinearLayout(this).apply {
            orientation = if (column) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun LinearLayout.add(
        child: View,
        w: Int = -1,
        h: Int = -2,
        weight: Float = 0f,
        gap: Int = 0,
    ) {
        addView(child, LinearLayout.LayoutParams(w.dp, h.dp, weight).apply { marginStart = gap.dp })
    }

    private fun label(value: String, size: Int, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            typeface = resources.getFont(if (bold) R.font.dm_bold else R.font.dm_regular)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun shape(color: Int, r: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = r.dp.toFloat()
        }

    private fun View.action(color: Int, r: Int, click: () -> Unit) {
        background =
            RippleDrawable(
                ColorStateList.valueOf(0x24277661),
                shape(color, r),
                shape(Color.WHITE, r),
            )
        setOnClickListener { click() }
        isFocusable = true
    }

    private fun icon(path: String, color: Int = ink) =
        object : View(this) {
            val line =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    strokeWidth = 1.85f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    style = Paint.Style.STROKE
                }
            val drawing = PathParser.createPathFromPathData(path)

            override fun onDraw(canvas: Canvas) {
                val unit = resources.displayMetrics.density
                canvas.translate(width / 2f - unit * 12, height / 2f - unit * 12)
                canvas.scale(unit, unit)
                canvas.drawPath(drawing, line)
            }
        }

    private fun button(
        name: String,
        path: String,
        bg: Int = 0,
        color: Int = ink,
        click: () -> Unit,
    ) =
        icon(path, color).apply {
            contentDescription = name
            action(bg, 26, click)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shelfKind = ShelfKind.entries.find { it.name == savedInstanceState?.getString("shelf") } ?: ShelfKind.All
        enableEdgeToEdge()
        pinned = library.read("pins").orEmpty().split('\n').filter(String::isNotEmpty).toSet()
        dense = library.read("dense") == "true"
        gallery = library.read("gallery") != "false" && !dense
        alphabetical = library.read("alpha") == "true"
        val root = row(true)
        root.setBackgroundColor(sheet)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            val margin = ((v.width - i.left - i.right - 720.dp) / 2).coerceAtLeast(0)
            v.setPadding(i.left + margin, i.top, i.right + margin, i.bottom)
            insets
        }
        val chrome = WindowCompat.getInsetsController(window, root)
        chrome.isAppearanceLightStatusBars = !dark
        chrome.isAppearanceLightNavigationBars = !dark
        root.add(
            row().apply {
                setPadding(20.dp, 0, 16.dp, 0)
                add(
                    ImageView(context).apply {
                        setImageResource(R.drawable.folio)
                        background = shape(0xff103c33.toInt(), 12)
                    },
                    38,
                    38,
                )
                add(
                    label("Folio", 34, ink, true).apply {
                        typeface = resources.getFont(R.font.display)
                        letterSpacing = -0.025f
                    },
                    0,
                    -2,
                    1f,
                    10,
                )
                add(
                    button(nav("Reading tabs"), "M5 4H19V20H5Z M9 8H15 M9 12H15") {
                        open(tabs = true)
                    },
                    48,
                    48,
                )
                add(
                    button(
                        nav("Preferences"),
                        "M3 7H7 M11 7H21 M3 17H13 M17 17H21 M7 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0 M13 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
                    ) {
                        open(preferences = true)
                    },
                    48,
                    48,
                )
                add(
                    button("Add ZIM, PDF or EPUB", "M5 12H19 M12 5V19", accent, sheet) {
                        picker.launch(arrayOf("*/*"))
                    },
                    48,
                    48,
                    gap = 6,
                )
            },
            h = 76,
        )
        root.add(
            row().apply {
                setPadding(20.dp, 0, 20.dp, 8.dp)
                add(
                    row().apply {
                        action(soft, 28) { open(search = true) }
                        add(
                            icon(
                                "M17 17L21 21 M18 10.5a7.5 7.5 0 1 1 -15 0a7.5 7.5 0 1 1 15 0",
                                dim,
                            ),
                            52,
                            52,
                        )
                        add(label(nav("Search your library"), 16, dim))
                    }
                )
            }
        )
        transfers =
            label("", 14, accent, true).apply {
                setPadding(20.dp, 0, 20.dp, 0)
                action(tint, 0) { open(folio.DOWNLOADS_TAB) }
                isVisible = false
            }
        root.add(transfers, h = 48)
        list =
            object : ListView(this@MainActivity) {
                override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
                    // ListView treats Tab like a vertical arrow, skipping adjacent buttons and cards.
                    if (keyCode == KeyEvent.KEYCODE_TAB &&
                        (event.hasNoModifiers() || event.hasModifiers(KeyEvent.META_SHIFT_ON))) {
                        val direction = if (event.isShiftPressed) View.FOCUS_BACKWARD else View.FOCUS_FORWARD
                        val current = findFocus()
                        // Delegate relative Tab order to the parent. View.focusSearch only accepts arrows.
                        val next = current?.let { it.parent?.focusSearch(it, direction) }
                        // Let ListView attach another row before moving beyond the visible children.
                        val moreRows = if (event.isShiftPressed) firstVisiblePosition > 0
                            else lastVisiblePosition < count - 1
                        if (moreRows && next != null && getPositionForView(next) == INVALID_POSITION) {
                            return super.onKeyDown(keyCode, event)
                        }
                        if (next != null && next !== current && next.requestFocus(direction)) {
                            next.requestRectangleOnScreen(Rect(0, 0, next.width, next.height), true)
                            return true
                        }
                    }
                    return super.onKeyDown(keyCode, event)
                }
            }.apply {
                divider = null
                itemsCanFocus = true
                val header =
                    row(true).apply {
                        setPadding(20.dp, 10.dp, 20.dp, 0)
                        feature =
                            Spotlight().apply {
                                background = shape(Color.BLACK, 24)
                                clipToOutline = true
                            }
                        add(feature)
                        filter = row()
                        shelfBar = HorizontalScrollView(this@MainActivity).apply {
                            isHorizontalScrollBarEnabled = false
                            setPadding(0, 12.dp, 0, 0)
                            addView(filter)
                        }
                        add(shelfBar)
                        add(
                            row().apply {
                                title =
                                    label("", 23, ink, true).apply {
                                        typeface = resources.getFont(R.font.display)
                                        isSingleLine = false
                                        maxLines = 2
                                    }
                                add(title, 0, -2, 1f)
                                add(
                                    button(
                                        "Storage",
                                        "M3 13L6 5H18L21 13V19H3Z M3 13H21 M16 16H17",
                                        0,
                                        dim,
                                    ) {
                                        open(tab = STORAGE_TAB)
                                    },
                                    48,
                                    48,
                                )
                                add(
                                    button(
                                        "Library layout and order",
                                        "M3 6H21 M3 12H16 M3 18H10",
                                        0,
                                        dim,
                                    ) {
                                        options()
                                    },
                                    48,
                                    48,
                                )
                            },
                            h = 64,
                        )
                    }
                // ListView skips disabled rows during keyboard traversal, including their buttons.
                addHeaderView(header, null, true)
                adapter = this@MainActivity.adapter
            }
        root.add(list, -1, 0, 1f)
        root.add(View(this).apply { setBackgroundColor(soft) }, h = 1)
        root.add(
            row().apply {
                val symbols =
                    listOf(
                        "M3 4V20 M8 4V20 M13 5L16 4L21 19L18 20Z",
                        "M21 12a9 9 0 1 1 -18 0a9 9 0 1 1 18 0 M16 8L10 10L8 16L14 14Z",
                        "M5 21V5Q5 3 7 3H17Q19 3 19 5V21L12 16Z",
                        "M3 4V10H9 M3 10A9 9 0 1 1 5 18 M12 7V12L16 14",
                    )
                listOf(nav("Library"), nav("Explore"), nav("Saved"), nav("History"))
                    .forEachIndexed { i, name ->
                        val fg = if (i == 0) accent else dim
                        add(
                            row(true).apply {
                                gravity = Gravity.CENTER
                                isSelected = i == 0
                                action(0, 18) { if (i == 0) list.setSelection(0) else open(i) }
                                add(
                                    icon(symbols[i], fg).apply {
                                        if (i == 0) background = shape(tint, 20)
                                    },
                                    62,
                                    34,
                                )
                                add(
                                    label(name, 12, fg, true).apply {
                                        gravity = Gravity.CENTER
                                        setAutoSizeTextTypeUniformWithConfiguration(
                                            11,
                                            (13 * resources.configuration.fontScale)
                                                .roundToInt()
                                                .coerceIn(12, 18),
                                            1,
                                            android.util.TypedValue.COMPLEX_UNIT_DIP,
                                        )
                                    },
                                    h = 24,
                                )
                            },
                            0,
                            -1,
                            1f,
                        )
                    }
            },
            h = 76,
        )
        setContentView(root)
        if (savedInstanceState == null)
            when (intent.action) {
                "io.folio.reader.search" -> open(search = true)
                "io.folio.reader.tabs" -> open(tabs = true)
                "io.folio.reader.saved" -> open(tab = 2)
            }
    }

    override fun onStart() {
        super.onStart()
        pinned = library.read("pins").orEmpty().lineSequence().filter { it.isNotBlank() }.toSet()
        if (night() != dark || nav != Navigation.read(library)) {
            recreate()
            return
        }
        featured = 0
        job =
            scope.launch(Dispatchers.Main.immediate) {
                launch(Dispatchers.Main.immediate) { library.archives.collect { refresh() } }
                launch {
                    library.notice.collect { msg ->
                        if (msg != null) {
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            library.dismiss()
                        }
                    }
                }
                launch {
                    library.transfers.tasks.collect { tasks ->
                        transfers.isVisible = tasks.isNotEmpty()
                        if (tasks.isNotEmpty()) {
                            transfers.text =
                                getString(
                                    R.string.transfer_summary,
                                    (tasks.firstOrNull { !it.paused } ?: tasks.first()).status,
                                )
                        }
                    }
                }
            }
    }

    override fun onStop() {
        projection?.cancel()
        coverJob?.cancel()
        job?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun options() {
        dialog()
            .setTitle("Your library")
            .setItems(
                arrayOf(
                    if (alphabetical) "Sort by newest" else "Sort A–Z",
                    "Cover gallery" + if (gallery) "  ✓" else "",
                    "List" + if (!dense && !gallery) "  ✓" else "",
                    "Compact list" + if (dense) "  ✓" else "",
                )
            ) { _, which ->
                if (which == 0) {
                    alphabetical = !alphabetical
                    library.write("alpha", alphabetical.toString())
                } else {
                    gallery = which == 1
                    dense = which == 3
                    library.write("gallery", gallery.toString())
                    library.write("dense", dense.toString())
                }
                refresh(animateChange = true)
                list.setSelection(0)
            }
            .show()
    }

    private var projection: Job? = null

    private fun refresh(animateChange: Boolean = false) {
        projection?.cancel()
        val source = library.archives.value
        val pins = pinned
        val alpha = alphabetical
        val requested = shelfKind
        fun compute(): LibraryShelf {
            val all = source + guides
            val sorted =
                if (alpha) all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
                else all
            return libraryShelf(sorted, pins, requested)
        }
        fun present(result: LibraryShelf) {
            displayLibrary(result)
            if (animateChange && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                list.animate().cancel()
                list.translationY = 10.dp.toFloat()
                list.alpha = .72f
                list
                    .animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .setDuration(180)
                    .start()
            }
        }
        if (source.size < 500) present(compute())
        else projection = scope.launch { present(withContext(Dispatchers.Default) { compute() }) }
    }

    private fun displayLibrary(result: LibraryShelf) {
        val books = result.books
        val ids = result.ids
        shelfKind = result.selected
        adapter.items = books
        adapter.notifyDataSetChanged()
        list.isFastScrollEnabled = books.size > 40
        title.text = getString(R.string.library_count, books.size)
        if (library.ready.isCompleted && !ids.containsAll(pinned)) {
            pinned = pinned.intersect(ids)
            library.write("pins", pinned.joinToString("\n"))
        }
        filter.removeAllViews()
        shelfBar.isVisible = result.counts.size > 1
        if (shelfBar.isVisible) {
            result.counts.entries.forEachIndexed { index, (kind, count) ->
                val chosen = shelfKind == kind
                val chip = label("${kind.label}  $count", 14, if (chosen) sheet else accent, true).apply {
                    gravity = Gravity.CENTER
                    isSelected = chosen
                    setPadding(16.dp, 0, 16.dp, 0)
                    action(if (chosen) accent else soft, 24) {
                        if (shelfKind != kind) {
                            shelfKind = kind
                            refresh(animateChange = true)
                        }
                    }
                }
                filter.add(chip, -2, 48, gap = if (index == 0) 0 else 8)
                if (chosen) chip.post {
                    if (chip.parent === filter) {
                        val x = shelfBar.scrollX
                        if (chip.left < x) shelfBar.scrollTo(chip.left, 0)
                        else if (chip.right > x + shelfBar.width) shelfBar.scrollTo(chip.right - shelfBar.width, 0)
                    }
                }
            }
        }
        val recent =
            if (library.read("track") == "false") emptyList()
            else library.read("history").orEmpty().decode(guides).filter { it.book in ids }.take(4)
        val pages =
            (recent + guides.sortedByDescending { it.id == "earth" }.map { it.pages.first() })
                .distinctBy { it.book to it.path }
        fun show() {
            feature.removeAllViews()
            val current = pages[featured % pages.size]
            val resume = current in recent
            val theme =
                if (guides.any { it.id == current.book }) current.book
                else
                    topicCover(library.archives.value.firstOrNull { it.id == current.book }?.title.orEmpty())
                        ?: "library"
            val art =
                when (theme) {
                    "earth" -> R.drawable.atlas
                    "wikipedia" -> R.drawable.topic_wikipedia_wide
                    "gutenberg" -> R.drawable.topic_gutenberg_wide
                    "ted" -> R.drawable.topic_ted_wide
                    "wiktionary" -> R.drawable.topic_wiktionary_wide
                    "wikivoyage" -> R.drawable.topic_wikivoyage_wide
                    "library" -> R.drawable.topic_library_wide
                    "sea" -> R.drawable.cover_sea_wide
                    "past" -> R.drawable.cover_past_wide
                    else -> R.drawable.cover_sky_wide
                }
            coverJob?.cancel()
            val image =
                ImageView(this).apply {
                    setImageResource(art)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            feature.addView(image, -1, -1)
            if (resume && current.body.isEmpty() && !current.book.startsWith("link-doc-")) {
                coverJob =
                    scope.launch {
                        delay(160)
                        val bitmap = library.cover(current) ?: return@launch
                        ensureActive()
                        if (library.read("track") != "false" && image.parent === feature)
                            image.setImageBitmap(bitmap.asAndroidBitmap())
                    }
            }
            feature.addView(
                row(true).apply {
                    setPadding(22.dp, 22.dp, 20.dp, 20.dp)
                    minimumHeight = 198.dp
                    background =
                        GradientDrawable(
                            GradientDrawable.Orientation.LEFT_RIGHT,
                            if (resume && current.body.isEmpty())
                                intArrayOf(0xF308221F.toInt(), 0xAD082822.toInt(), 0x5508221F)
                            else intArrayOf(0xEB082822.toInt(), 0x770e2b26, 0),
                        )
                    isFocusable = true
                    setOnClickListener { open(page = current) }
                    add(
                        label(
                                if (resume) {
                                    val percent = if (current.book.startsWith("link-doc-")) {
                                        library.archives.value.firstOrNull { it.id == current.book }
                                            ?.let(::documentProgress) ?: 0
                                    } else positions.getInt("progress:${current.book}:${current.path}", 0)
                                    if (percent in 1..99) "CONTINUE  ·  $percent%"
                                    else "CONTINUE READING"
                                } else "FEATURED READ",
                                11,
                                0xffFFE4AC.toInt(),
                                true,
                            )
                            .apply { letterSpacing = 0.13f }
                    )
                    add(
                        label(current.title, 30, Color.WHITE).apply {
                            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                            typeface = resources.getFont(R.font.display)
                            maxLines = 2
                            setPadding(0, 5.dp, 62.dp, 14.dp)
                        },
                        -1,
                        -2,
                        1f,
                    )
                    add(
                        row().apply {
                            add(
                                label(
                                        if (resume) "Resume   →" else "Read now   →",
                                        14,
                                        0xff103C33.toInt(),
                                        true,
                                    )
                                    .apply {
                                        gravity = Gravity.CENTER
                                        background = shape(0xffffd28a.toInt(), 24)
                                        setPadding(18.dp, 0, 18.dp, 0)
                                    },
                                -2,
                                42,
                            )
                            add(View(context), 0, 1, 1f)
                            if (
                                resources.configuration.screenWidthDp >= 350 &&
                                    resources.configuration.fontScale <= 1.2f
                            )
                                for (i in pages.indices) {
                                    val selected = i == featured % pages.size
                                    add(
                                        View(context).apply {
                                            background =
                                                shape(
                                                    if (selected) 0xffffd28a.toInt()
                                                    else 0x7dffffff,
                                                    4,
                                                )
                                        },
                                        if (selected) 14 else 5,
                                        5,
                                        gap = 4,
                                    )
                                }
                            add(
                                button(
                                    "Next read",
                                    "M9 6L15 12L9 18",
                                    0xAC092B26.toInt(),
                                    Color.WHITE,
                                ) {
                                    feature.turn(1)
                                },
                                48,
                                48,
                                gap = 10,
                            )
                        }
                    )
                },
                -1,
                -2,
            )
        }
        feature.turn = { step ->
            featured = (featured + step + pages.size) % pages.size
            show()
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                feature.getChildAt(1).apply {
                    alpha = .45f
                    translationX = step * 14.dp.toFloat()
                    animate().alpha(1f).translationX(0f).setDuration(160).start()
                }
            }
        }
        show()
    }

    private val positions by lazy { getSharedPreferences("positions", 0) }

    private fun documentProgress(book: Book): Int {
        if (!book.id.startsWith("link-doc-") || library.read("track") == "false") return 0
        val format = when (book.shelfKind()) {
            ShelfKind.Pdf -> "pdf"
            ShelfKind.Epub -> "epub"
            else -> return 0
        }
        return positions.getInt("progress:${book.id}:document.$format:document", 0).coerceIn(0, 100)
    }

    private fun details(book: Book, progress: Int): String =
        if (progress > 0) "${book.info} · $progress%" else book.info

    private inner class Shelf : BaseAdapter() {
        var items = listOf<Book>()

        override fun getCount() = (items.size + columns - 1) / columns

        override fun getViewTypeCount() = 3

        override fun getItemViewType(position: Int) = columns - 1

        override fun getItem(position: Int) = items[position * columns]

        override fun getItemId(position: Int) = position.toLong()

        private fun tile() =
            row(true).apply {
                val cover =
                    FrameLayout(context).apply {
                        clipToOutline = true
                        background = shape(soft, 16)
                        addView(
                            ImageView(context).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                            },
                            -1,
                            -1,
                        )
                        addView(
                            icon("M8 3H16L15 10L19 14H5L9 10Z M12 14V21", Color.WHITE),
                            FrameLayout.LayoutParams(48.dp, 48.dp, Gravity.START or Gravity.TOP),
                        )
                    }
                add(cover, h = 106)
                add(
                    label("", 17, ink, true).apply {
                        maxLines = 2
                        setPadding(1.dp, 8.dp, 1.dp, 0)
                    }
                )
                add(label("", 13, dim).apply { setPadding(1.dp, 2.dp, 1.dp, 0) })
            }

        private fun galleryRow(position: Int, recycled: View?): View {
            val line =
                recycled as? LinearLayout
                    ?: row().apply {
                        gravity = Gravity.TOP
                        setPadding(20.dp, 0, 20.dp, 18.dp)
                        repeat(columns) { add(tile(), 0, -2, 1f, if (it == 0) 0 else 14) }
                    }
            repeat(columns) { slot ->
                val tile = line.getChildAt(slot) as LinearLayout
                val book = items.getOrNull(position * columns + slot)
                tile.visibility = if (book == null) View.INVISIBLE else View.VISIBLE
                if (book != null) {
                    val cover = tile.getChildAt(0) as FrameLayout
                    val art = cover.getChildAt(0) as ImageView
                    val progress = documentProgress(book)
                    if (book.pages.isEmpty()) bindArchive(art, book, progress, true)
                    else
                        art.setImageResource(
                            when (book.id) {
                                "earth" -> R.drawable.cover_earth
                                "sea" -> R.drawable.cover_sea
                                "past" -> R.drawable.cover_past
                                else -> R.drawable.cover_sky
                            }
                        )
                    (tile.getChildAt(1) as TextView).text = book.title
                    (tile.getChildAt(2) as TextView).text = details(book, progress)
                    tile.action(0, 16) { open(book = book) }
                    bindPin(cover.getChildAt(1), book, true)
                }
            }
            return line
        }

        private fun bindArchive(art: ImageView, book: Book, progress: Int, tile: Boolean = false) {
            val kind = book.shelfKind()
            val cover =
                when (if (kind == ShelfKind.Archive) topicCover(book.title) else null) {
                    "wikipedia" ->
                        if (tile) R.drawable.topic_wikipedia_card else R.drawable.topic_wikipedia
                    "gutenberg" ->
                        if (tile) R.drawable.topic_gutenberg_card else R.drawable.topic_gutenberg
                    "ted" -> if (tile) R.drawable.topic_ted_card else R.drawable.topic_ted
                    "wiktionary" ->
                        if (tile) R.drawable.topic_wiktionary_card else R.drawable.topic_wiktionary
                    "wikivoyage" ->
                        if (tile) R.drawable.topic_wikivoyage_card else R.drawable.topic_wikivoyage
                    else -> null
                }
            if (cover != null) art.setImageResource(cover)
            else art.setImageDrawable(VolumeCover(kind, book.title.hashCode(), progress))
        }

        private fun bindPin(pin: View, book: Book, overlay: Boolean) {
            val selected = book.id in pinned
            pin.contentDescription = (if (selected) "Unpin " else "Pin ") + book.title
            pin.isSelected = selected
            val bg =
                if (overlay) {
                    if (selected) 0xff075a48.toInt() else 0x9908201d.toInt()
                } else if (selected) tint else 0
            pin.action(bg, 24) {
                pinned = if (selected) pinned - book.id else pinned + book.id
                library.write("pins", pinned.joinToString("\n"))
                refresh()
                if (!selected && shelfKind != ShelfKind.Pinned) list.setSelection(0)
            }
            if (overlay) pin.background = InsetDrawable(pin.background, 7.dp)
        }

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            if (columns > 1) return galleryRow(position, recycled)
            val book = items[position]
            val view =
                recycled as? LinearLayout
                    ?: row().apply {
                        setPadding(20.dp, 5.dp, 12.dp, 5.dp)
                        add(
                            ImageView(context).apply {
                                background = shape(tint, 13)
                                clipToOutline = true
                            },
                            56,
                            56,
                        )
                        add(
                            row(true).apply {
                                add(label("", 17, ink, true))
                                add(label("", 13, dim))
                            },
                            0,
                            -2,
                            1f,
                            14,
                        )
                        add(icon("M8 3H16L15 10L19 14H5L9 10Z M12 14V21", dim), 48, 48)
                    }
            val art = view.getChildAt(0) as ImageView
            art.isVisible = !dense
            view.minimumHeight = if (dense) 60.dp else 76.dp
            val progress = documentProgress(book)
            if (dense) art.setImageDrawable(null)
            else if (book.pages.isEmpty()) bindArchive(art, book, progress)
            else
                art.setImageResource(
                    when (book.id) {
                        "sky" -> R.drawable.cover_sky
                        "earth" -> R.drawable.cover_earth
                        "sea" -> R.drawable.cover_sea
                        "past" -> R.drawable.cover_past
                        else -> R.drawable.folio
                    }
                )
            val lines = view.getChildAt(1) as LinearLayout
            lines.updateLayoutParams<LinearLayout.LayoutParams> {
                marginStart = if (dense) 0 else 14.dp
            }
            (lines.getChildAt(0) as TextView).text = book.title
            (lines.getChildAt(1) as TextView).text =
                when {
                    book.id.startsWith("link-") -> details(book, progress)
                    book.pages.isNotEmpty() -> getString(R.string.guide_info, book.info)
                    else -> book.info
                }
            bindPin(view.getChildAt(2), book, false)
            view.isFocusable = true
            view.action(0, 16) { open(book = book) }
            return view
        }
    }
}
