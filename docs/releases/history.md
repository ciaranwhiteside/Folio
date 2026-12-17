# Development history

These notes predate the first GitHub preview. Paths under `Previews/` refer to local test artifacts.

**[Android and Windows 0.36 preview](archive/0.36.md)** Reconnect moved files, review incomplete searches and find passages across long PDFs and EPUBs.

**Android 0.35 preview** adds nearby browser reading and search, playback speed controls and deeper search results. See [Android checks](../android/release.md) for packaging and upgrade tests.

**[0.34 preview](archive/0.34.md)** Jump between PDF passages, recover hidden Explore results and review citations before exporting.

**[0.33 preview](archive/0.33.md)** Search saved quotations, follow citations and browse image galleries offline.

**[0.32 preview](archive/0.32.md)** Jump to PDF chapters, build a research brief from offline passages and export a reading guide as an EPUB.

**[0.31 preview](archive/0.31.md)** Compare offline passages, save quotations with their sources and keep the download queue moving while a server is busy.

**[0.30 preview](archive/0.30.md)** Open older ZIM collections, find nearby words in a passage and create a portable reading guide from Saved.

**[0.29 preview](archive/0.29.md)** Find saved quotes in their original pages, export excerpts and manage downloads directly from Explore.

**[0.28 preview](archive/0.28.md)** Choose a ZIM under Sources, then select Search deeper in this archive to expand the quick results. Folio can display up to 960 matches from titles and available full-text indexes. A plus sign means more results were found. Short previews bring matching words into view and reduce leading context at larger text sizes. Separate terms can be highlighted independently. When an indexed ZIM excerpt contains your exact search phrase, opening the result starts Find in the reader. Use Next and Previous to move between matches. The first occurrence can differ from the indexed excerpt. Title-only results open normally. Narrow the query to see more specific results. On Android, collections with an embedded full-text index use it automatically. For a ZIM marked Titles only, choose Build index in the collection or its search results. This stores extracted article text on the device. The index can take more space than the compressed archive. Pause and resume as needed. If Android stops Folio, reopen the collection and resume from the last committed batch. The index panel shows free space and index size, including temporary SQLite files. Folio checks for more than 256 MB free before building and between batches. A low-space pause keeps completed batches. The amount shown is the minimum to continue, and finishing may need more space. In Storage, choose Indexed to see collections with local indexes, largest index first. The trash button asks for confirmation and stops any indexing for that collection. Removing the index leaves the original archive, notes and bookmarks in place. Built-in ZIM indexes remain part of their archive.

On desktop, select one ZIM to see its search coverage. Choose Build index to include article bodies. You can pause and resume indexing from the results. The query runs again when indexing pauses or finishes. The panel shows how many articles are indexed and reports skipped entries when complete.

Edit notes directly from library search. Export filtered references in CSL JSON, BibTeX or RIS.

To make a reading guide, filter Saved, choose **Export → Reading guide (HTML)** and optionally enter a title. Choose **Review guide** to check the excerpts and deselect individual pages before saving. Your selections affect only this guide. Open the file in a browser to navigate or print it offline. The guide contains titles, collections and standalone quoted lines, including those typed by hand. Enable **Include private notes and tags** only if everyone receiving the file should see them. Full articles and archive files are excluded.

In Saved, filter your pages and choose **Export → Quotes only (Markdown)**. This option appears when at least one line is enclosed in a single pair of curly double quotes. Review the count before saving. Manually quoted lines are included. Nested quotes, inline quotations and other notes are omitted. Exact repeats appear once per page. Each page keeps its title and collection name.

Desktop Read aloud also supports the built-in macOS voice and Linux systems with eSpeak NG installed at `/usr/bin/espeak-ng`. The voice runs locally. Select Read aloud in Reading preferences. Use Previous, Next or the passage slider to move around the current text. Paused narration stays paused after a jump. Choose Replay after the final passage to start over.

**[0.27 preview](archive/0.27.md)** On Windows, choose Read aloud in Reading preferences to hear the current article, EPUB chapter or PDF page with the default installed desktop voice. Pause, resume or stop from the reader. Changing the document source stops playback. This requires Windows PowerShell and System.Speech.

On desktop, open Reading preferences and choose Copy or save text to preview the active article, PDF page or EPUB chapter. Copy all puts the text on the system clipboard. Save TXT writes a new UTF-8 file without replacing an existing file. Both use the full extracted text, excluding private notes. PDF extraction restrictions apply.

Android Read aloud and Share text follow the current EPUB chapter or PDF page, including documents inside ZIM files. PDF extraction requires Android 15 or later and readable text. Review the outgoing text before choosing an app. The preview marks excerpts when content exceeds 50,000 characters.

In Android Reading preferences, Read aloud follows the current passage. Drag the slider to jump, or use Previous and Next. With a voice that reports word timing, pausing or changing speed or voice resumes from the last reported word. Other voices replay the current short passage. Closing Reading preferences ends playback.

Find a section in Contents using words from the heading and its parents in any order. Include a word from the heading itself. Android lists up to 10,000 headings in supported articles. For headings without a unique link, Find heading text opens in-page search and may also match earlier mentions.

Explore marks collections with queued editions as In downloads. Select the exact edition to see progress, pause, resume or retry it. Use Downloads to cancel. On desktop, if cleanup is interrupted after cancellation has been recorded, close any app using the partial file and choose Retry removal. This clears temporary download files without starting another transfer. Fits storage counts active transfers once and checks only the remaining bytes for a paused edition.

In Explore, select an edition to compare download sizes with the other options. When space is tight, Folio suggests a fitting alternative that keeps the most confirmed features from your selection (images and full-text search), breaking ties by smaller size. It never switches editions automatically.

Fits storage checks known edition sizes against remaining space after active downloads and a 16 MB reserve. Paused transfers are excluded. Full-text index requires a built-in index reported by the catalog. These filters combine with Under 1 GB and With images.

Explore suggests single filter changes when no editions match. Counts use loaded results. Any size keeps the image requirement, and Images optional keeps the size limit. Language, query and source stay selected.

Choose Back up in notebook settings for an unencrypted Folio ZIP. It includes bookmarks, notes and collection names. Keep the ZIP private and import it directly without extracting it. The limit is 100,000 bookmarks, 100,000 notes and 32 MB of uncompressed record data. Export JSON remains available for older readers, up to 20,000 bookmarks and 4 MB. Neither format includes archive files.

Review a Folio ZIP, Folio JSON or Kiwix XML import before saving. Review additions lists new bookmarks and notes. If a page has different notes, compare both versions and select Append to my note to keep both within the 4,000-character limit. Unselected conflicts keep the local version. Cancel leaves the notebook unchanged. If saving fails, retry from the review. Android commits all three notebook fields together. Desktop finishes publishing an interrupted import on restart.

**[0.26 preview](archive/0.26.md)** In Downloads, use Needs attention to find interrupted transfers and pending actions. Search by title, language or edition, such as “English text only”. Counts follow the search. Filters leave the queue order and network preferences unchanged.

Large downloads and Android imports check the archive size against available storage before replacing partial data. If space runs low, the transfer shows how much to free, including a 16 MB reserve. Retry resumes compatible downloads and seekable local copies. Other document providers may restart from the beginning.

If library search reports incomplete collections, Retry searches just those collections. Successful results stay available while Folio replaces partial matches and updates the ranking. Changing the query or scope starts a fresh search.

In Saved, choose Find quote under a note to locate its words in the original page or chapter. If you have several quotes, choose one from the list. Folio recognises standalone lines in curly double quotes, including excerpts saved in older versions. Edited wording and extraction differences can prevent a match. For long unsuccessful article searches, try Find beginning or Find ending to search a shorter fragment without editing the note. The ordinary page title still opens the page without searching.

In PDF text view, tap the match count when a page has multiple hits. Browse the highlighted excerpts and select one to jump to it. Search recognizes common ligatures and soft hyphens.

In a PDF with searchable text, select a match in text view and choose Quote this match. Review the excerpt, turn off Include surrounding text for just the matched words, then choose Add to note. Save the draft to keep it with the current page. PDF line breaks are collapsed into spaces.

Open Contents → Key passages in an article or EPUB chapter. Folio samples up to 1,500 paragraphs and block quotes across the text and selects up to five excerpts, favoring different sections. Each excerpt links to the source. Choose Find passages to search for a phrase of up to 100 characters. Turn on Nearby words to find words in any order within a 100-character span. Separate search terms with spaces. Chinese and Japanese terms can match inside unspaced sentences. Folio highlights the words and opens the closest group in each matching paragraph. Exact phrase mode shows the first match in each matching paragraph or block quote, up to 50 paragraphs or 600,000 source characters. Tap an excerpt to return to the paragraph on desktop or locate the passage on Android. Android includes nearby words to distinguish repeated phrases and retries with the original phrase if the longer text is absent. Identical passages can still have multiple matches. Choose Key passages to return to the automatic selection. Folio selects up to five excerpts locally using repeated vocabulary and section diversity. Desktop jumps to the source paragraph. Android searches the rendered page for the opening phrase, which can repeat or differ from the extracted text. The selection can omit important context. Choose Add to note to review the quoted passage alongside any existing note. Save note commits the draft. Repeated excerpts open the existing note. If a quote would exceed 4,000 characters, shorten the note first. Analysis stops after 1,500 candidate paragraphs or roughly 600,000 sampled characters.

Save and Article note follow the current PDF page or EPUB chapter, including documents inside ZIM archives. Embedded bookmarks include the outer archive entry so different books in one collection can each have their own chapter notes. Each location has its own bookmark and note. Saved, search and exports show the embedded filename without its extension or directories. Library search combines words from collection names, bookmark titles and notes with exact tags. Reopening a saved PDF page starts in original view without retaining the search query.

[Windows library restore benchmark](../desktop/restore.md) covers first results and the cost of document verification.

On desktop, open a moved PDF or EPUB again to reconnect it. Folio checks the file contents using SHA-256 when adding or restoring a document. A changed file gets a separate identity. Older libraries need one successful restore with the original documents in place before moving them. If multiple older copies have distinct notebooks, Folio keeps those IDs separate and avoids choosing one for an unfamiliar path.

On desktop, double-click a PDF detail to zoom to 200%. Double-click again or select the percentage to fit the page width. Use the scrollbars to explore an enlarged page. The zoom buttons keep the center in view within the page bounds.

On Android, double-tap an original PDF page or archive photo to zoom toward the tapped detail. Double-tap again to fit. Pinch and pan follow the gesture within the fitted image bounds.

In an EPUB, select the current chapter to open Chapters. Type words from its title in any order or enter a chapter number. The numbered chapter appears first, followed by title matches. Clear the filter to return to the current chapter.

Run `./gradlew :desktop:liveResume` to check live download recovery against two public Kiwix archive editions. The task interrupts each transfer twice, reports HTTP ranges, checks ZIM trailers and pinned SHA-256 hashes, and removes its temporary files. A second Gutenberg run omits range headers to exercise full responses. The regular test suite stays offline.

The desktop test counts response body bytes read by the shared transfer code. Its restart baseline sums the file lengths reached at each interruption and completion. It excludes protocol overhead and network buffering. In the 17 December 2026 run, both range resumes for each archive validated a 65,536-byte overlap.

| Archive | Body bytes read | Restart baseline | Bytes saved |
| --- | ---: | ---: | ---: |
| Estonian Gutenberg | 2,368,174 | 3,661,310 | 1,293,136 |
| Estonian Gutenberg with full responses | 3,661,734 | 3,661,734 | 0 |
| Wikipedia climate change | 12,274,850 | 19,741,968 | 7,467,118 |

Interruption offsets vary with stream reads. The full-response control verified the saved prefix before appending, but saved no response bytes.

**[0.25 preview](archive/0.25.md)** Explore estimates remaining storage after active downloads and checks again before queuing an edition. When space is tight, the edition picker offers a smaller available edition if one fits. Downloads shows pending bytes and warns when space is low. Paused transfers and unknown sizes are listed separately and excluded from projections. Estimates do not reserve disk space.

Resumed ZIM downloads reject inconsistent range lengths. If a mirror sends excess data, Folio rolls back that response and retries from the previous partial file on Android and desktop.

In library search, tap a notebook result’s title to open its page or tap the note excerpt to edit the full note without losing your query. The pencil beside a bookmark lets you add a note.

PDF references include the viewer page number when available. Check it against the printed pagination before citing.

In Saved, filter the pages you want and choose Export. Notebook (Markdown) includes private notes. Choose Review references to deselect individual pages before saving. Switching citation formats keeps the selection until you close the export dialog. References exports one record per selected page in CSL JSON (chapter), RIS (section) or BibTeX (`@misc`) format with its title and collection name. Notes, tags, archive paths and search terms are omitted. Review and supply missing details such as author and publication date before citing.

Android and desktop read UTF-16 EPUB package files, tables of contents and chapters, including searchable text. Original files stay unchanged. When library search reaches 30 matches in a document, choose that source to see up to 960 matching pages or chapters. On Android, enable Search linked documents again after choosing the source. Library search shows EPUB matches as they arrive. If a chapter exceeds the reader limit or fails to open, search continues and marks the book Incomplete in the source picker.

Android checks its private cache for abandoned reader, search and media copies after a process restart. Only files matching Folio’s temporary naming patterns are eligible. Downloads, linked originals and other cache entries stay in place. Desktop keeps extracted documents and media in per-process folders under ~/.folio/reader-cache. Startup skips locked sessions and removes abandoned copies. Older copies in the system temporary directory are left alone.

**[0.24 preview](archive/0.24.md)** In Android library search, enter your query and select Search linked documents to include linked EPUBs and, on Android 15 or newer, PDFs with selectable text. Folio opens one document at a time and shows up to 30 matching pages or chapters per file. Tap a result to open the passage. Changing the query or source resets the option. Android opens whole, seekable linked PDFs directly for reading and search. Streamed files, provider slices and embedded documents still use temporary copies limited to 512 MiB. A cloud file provider may use data.

On desktop, library search opens matching PDF pages and EPUB chapters in text view. Choose Find in book to search up to 30 matching chapters in a standalone EPUB or an EPUB inside a ZIM. Choose a chapter to highlight matching passages. Use F3 or Shift+F3 to move between them. The selected query is excluded from the encoded page record.

In Android EPUBs, use Search document to search across chapters. Select a result to open Find in page with the term filled in. The arrows step through matches in the rendered chapter. Search document retains the last selected query while the book stays open. Chapter titles can match even when the words do not occur in the chapter body.

On desktop and Android 15 and newer, open a PDF and choose Text view to read selectable text at your preferred size and theme. Page controls and document search stay available. Choose Original page for illustrations, tables, scans or complex layouts. Extraction depends on the PDF text layer and may change the reading order. This feature does not perform OCR. Search opens a highlighted passage in text view. Use the arrows beside the match count to move between occurrences on the page. Phrases can span line breaks. On desktop, Ctrl+F or Command+F opens PDF search. Enter opens the first match. F3 and Shift+F3 move between matches on the page. Desktop Find shows matches as they arrive, up to 960 pages or EPUB chapters. Android Find lists up to 960 matching PDF pages or EPUB chapters. With more than three results, First and Last jump to the ends of the current list. Desktop library search flags PDFs that restrict text extraction as incomplete.

**[0.23 preview](archive/0.23.md)** In Saved and History, combine words across the page title, collection name and note. For example, `meteor "before dawn" #summer #sky` requires both tags and keeps the quoted words together. Tap a matching note excerpt to edit the full text. Export Markdown includes the complete notes for the filtered pages. Library search also checks saved titles and notes using these rules, within the selected collection when one is chosen.

**[0.22 preview](archive/0.22.md)** In the desktop text reader for ZIM and EPUB, use Contents to filter section headings or select the percentage to jump through the article. Progress is estimated from the article’s text and media blocks. Ctrl+F or Command+F searches the current article or chapter. Select a passage, then use F3 or Shift+F3 to move between matching passages. Reading positions now include the scroll offset within the block while tracking is enabled.

Android schedules unmetered downloads, unrestricted downloads and local imports separately, so waiting for Wi-Fi does not block a download allowed to use mobile data. In Downloads, pause a transfer to change Unmetered only, then resume it. Switching the preference preserves the partial file.

Choose the cloud icon in Explore and Save catalog to download public listings in all languages. Folio switches to local search until you choose Switch to online search. Use the same menu to refresh or remove the copy. Offline searches match words in titles, descriptions, filenames, edition labels and source names. Combine these with a language code or name, such as “French astronomy” or “Stack Exchange eng”. Choose All sources beside the offline catalog date to browse by publisher or collection type. Source counts reflect the selected language. Search terms, size, image and sort controls apply within that source. Changing languages resets the source selection. Downloading an archive requires a connection.

**[0.21 preview](archive/0.21.md)** Removing an archive keeps its bookmarks and notes by default. Choose Also delete bookmarks and notes in the removal dialog to erase them. Saved lists unavailable pages so you can still edit notes and export them. Reopen the same archive with the same library ID to reconnect pages. Folio JSON backups now include collection names. Valid Kiwix XML bookmarks can be imported before their archives. Portable ZIM bookmarks reconnect when one matching archive UUID is available and the destination page has no existing bookmark. Different editions, ambiguous copies and older Android copies without a recorded UUID may stay unavailable. Importing an older backup with the archive already open can help.

In Saved, filter by tag or search, then choose Export Markdown. Confirm the page and note counts before choosing a destination. This creates a readable copy of matching titles, collection names and notes. Use the JSON backup in settings for reimport.

**[0.20 preview](archive/0.20.md)** Explore recognizes catalog editions downloaded with this version. Under Explore, choose Check library for updates to compare all recorded editions against the public catalog. Weekly checks are optional. Android uses unmetered networks with sufficient battery. Desktop checks when Folio opens. A failed check preserves the previous results. The updates filter compares filenames in loaded results with installed editions of the same language and variant. Updates are separate downloads. Previously imported files and downloads without origin records remain unclassified.

When a library search finishes, open Sources to narrow the list to collections with matches or incomplete searches. Counts describe the results returned by each collection's search provider, which can cap results. The combined view shows up to 960 articles. Equally ranked results rotate through collections in library order. Selecting a source runs a focused search, including for collections outside the combined view.

Library search on Android and desktop now includes saved page titles and note text. Results from the notebook respect the selected source. If search finds nothing, Folio suggests up to six similar titles using local collection names, guide pages, bookmarks and a small directory window from up to twelve archives. Select a source to target a particular archive. This is a spelling aid and can miss titles with unrelated internal paths. Failed collection searches can be retried. Search inside an open EPUB on Android, or inside selectable PDF text on Android 15 and later. Choose a result to go to its chapter or page. The document dialog shows up to 100 matching sections. Desktop library search includes PDF and EPUB excerpts.

**0.19 preview** adds GPS on Android and saved pins, map label selection, straight-line measurements and animated zoom on both Android and desktop.

- On Android, tap the location target and allow precise location. Folio uses the GPS provider only while this map is active. Drag to pause following and tap the target to recenter. The status chip opens coordinates and estimated accuracy. Use its × to stop. The movement arrow shows course when the fix includes bearing and speed exceeds 1 m/s. Positions expire after 20 seconds without a fresh fix. GPS may take longer outdoors after a cold start. A position outside the archive bounds does not move the map.
- Tap a label, hold a point or search by place name or decimal coordinates. Use the bookmark icon to name and save a pin, then look under Saved in map search. The edit button lets you rename or remove saved pins. Up to 500 places are kept locally, independently of reading history and downloads.
- Choose the ruler to start measuring from a selected pin or tap points on the map. Add up to 100 points, undo or finish. Distance is an estimate along direct segments. It excludes roads, obstacles and elevation.

**0.18 preview** adds a native offline map viewer to Android and desktop. Choose Explore → Maps, download a region, then open it in Library. Existing compatible downloads work without downloading again. Drag to pan, pinch or scroll to zoom, double-tap to zoom in, and use the frame button to fit the region. Find a place accepts a name prefix or decimal latitude, longitude. Tap the map credit for attribution.

The viewer targets Maps2ZIM packages with content/config.json, planet TileJSON, and uncompressed OpenMapTiles vector data at tiles/{z}/{x}/{y}.pbf inside the ZIM. It uses Folio’s own renderer and never executes publisher scripts. A dashed rectangle marks the region bounds. Detailed coverage can be irregular and downloaded maps can be outdated. Place search uses the archive’s search/ entries, which may omit streets and points of interest. This is a viewer without turn-by-turn navigation or route calculation. Standalone MBTiles, PMTiles, raster-only maps and antimeridian-crossing bounds are outside this version’s coverage.

The optional MapTest desktop fixture is maps_en_bhutan_2026-06.zim. Use tools/test-archives.ps1 -Fetch to reproduce the full archive suite. Android DocumentReaderTest#offlineMap expects the same fixture under files/archives/map18.zim in a disposable test install and the instrumentation argument maps=yes.

**0.17 preview** brings integrated desktop audio and video, optional full-text indexes for desktop ZIMs, body matches in Android linked archives with compatible indexes, and an interactive desktop session for trusted local scripts. See [the 0.17 verification report](archive/0.17.md) for limits and test coverage.

**0.16 preview** brings a desktop workspace with a collapsible-by-width navigation sidebar, illustrated gallery, list view, multi-file selection, PDF and EPUB support, title browsing and offline catalog snapshots. Android adds multi-file linking. Both apps support QR sharing and Kiwix bookmark XML import. See [the 0.16 release report](archive/0.16.md) for shortcuts, coverage and remaining blockers.

**0.15 preview** adds reading tabs on Android and desktop. Use the tab counter to switch pages, start a new search, or compare two tabs at widths of 840 dp and above. Open a collection and select the Wi-Fi icon to share a single local ZIM. In Preferences, Navigation switches key labels between English, French and Spanish. The rest of the interface is still largely English.

On Android, use Reading preferences on an article for read-aloud or Share text. Library preferences can import and export a Folio notebook. Search by voice hands off to your chosen Android speech provider. Long-press the launcher icon for Search, Saved and Tabs. The home screen widget opens search.

See [the previous capability and verification report](archive/0.15.md) for platform differences, test limits and release blockers.

**Android 0.14** opens standalone PDFs and EPUBs from the Library + button and can read them inside ZIMs. Tap the page number in a PDF for previews and direct navigation. Use the chapter selector in EPUBs. The reader remembers document position when history is enabled. The media player supports playback rates, position restoration and temporary decoding of compressed entries. Android decoder support varies.

For script-driven archives you trust, use **Browse collection → Open interactive view → Open once**. The choice expires on leaving the interactive view. Scripts run in a separate WebView with a new origin, no native interface and network loads disabled. Forms, frames, external navigation, web workers and persistent DOM storage are restricted. Some web apps still require unavailable features.

**Android 0.13** adds a collection browser inside the ZIM reader. Use the books icon to open the title index and search larger collections. Folio can replace empty script-driven TED and Project Gutenberg lists with native shelves. Seekable uncompressed audio and video entries can play from the archive on supported Android decoders. Where a local WebVTT caption track is available, look for Transcript in Contents. Archive scripts and network loads are disabled by default. Interactive web applications, external embeds and unsupported codecs may still be unavailable.

**Android 0.12** adds directional navigation, feedback for filter and bookmark changes, and smoother library and download updates. Motion follows the Android animator duration scale.

Explore keeps both filters visible together. Select **Under 1 GB** and **With images** independently or combine them. The count covers loaded editions. **Clear filters** keeps your language and sort order. Search for a language by its local name, English name or three-letter code. On compact screens and at larger text sizes, use the topic menu to switch categories.

Each Explore topic has a dedicated illustration. The artwork identifies the category. **With images** relies on the archive publisher’s metadata. Use the sort menu to order loaded collections by relevance, smallest edition, newest date or name. **Show more** extends that set. Gutenberg subjects appear as individual collections. Open a collection to compare its editions, see estimated remaining storage and choose a network preference.

**Android 0.9** puts a live typography preview in the reader. Open **Reading preferences** in an article. Choose Auto, Day, Sepia or Night, then adjust typeface, size, spacing and margins. Done applies the changes to guides and Android ZIM articles. Cancel leaves the previous design intact. Auto follows the app’s dark mode. Android article text also follows the device font scale.

For illustrated archives, the first search result and the home resume card can show a photograph from the article. The home card uses your local reading history and can show a percentage for an article you left partway through. Turn off **Remember history** to stop recording positions and hide the resume card.

**Android 0.8** adds an offline image viewer. In Wikipedia 100, search for London and tap the photograph or the gallery icon. Swipe, use the arrows, pinch or double-tap. Close the viewer to resume reading. The gallery indexes up to 96 distinct local raster images in HTML up to 1.5 MB, skips small icons and preserves existing page links. It shows the resolution stored in the archive. Some editions only contain thumbnails. Unsupported images can be skipped.

Open **Downloads** from Explore, a running transfer or Storage. Live speed and approximate remaining time refer to the current phase, including verification. On Android, Downloads distinguishes an offline device, a connection waiting for internet access and a download waiting for an unmetered network. A paused download keeps its partial file. When a mirror ignores a resume request, **Matching saved bytes** shows how much of the existing file Folio has compared with the incoming data. This can use additional bandwidth. Download progress resumes from the saved offset once every byte matches. Cancelling a transfer asks for confirmation before discarding staged data.

Open **Storage** beside Collections to filter by title and details, distinguish linked files from private copies, sort or pin every matching result. Linked files stay in their original locations and are excluded from the private copy total. More than 40 results reveals a position slider and shortcuts to the filters and last collection.

**Android 0.7** adds a topic browser in Explore. Pick Wikipedia, Travel, Books, Talks or Dictionaries, or type a Kiwix catalog search. Set language, size and image filters. Tap a collection to compare editions, image availability, full-text indexing and estimated free space before downloading. Capabilities reflect the catalog metadata when supplied. Explore keeps the first page of each browsed topic and language for later offline viewing. Downloads and new searches still need a connection.

In library search, **Source** limits an existing query to a collection. The arrow beside a result expands a preview, and the bookmark saves it directly. Matching text is highlighted. Full-text matches may occur deeper in an article than its introductory preview.

In an Android ZIM article, long-press a local text link for a preview. For small HTML redirects like Wikipedia’s “Glacier flow”, Folio follows a relative link to the destination section in the same archive. A single hop keeps Back pointed at the search results. **Contents** filters long section lists, **Find** searches the page, and the percentage opens a position slider. Folio collapses recognized placeholder figures in no-picture Wikipedia editions under **Image captions**. Article transformations and previews are limited to HTML up to 1.5 MB. Larger pages retain the original HTML with reader styling. The section list considers up to 250 headings in HTML up to 6 MB.

Android 0.6 opens with a cover gallery. Swipe the featured article left or right, or use its arrow. Use **Library layout and order** beside Collections to switch between the gallery, a list and compact rows. The gallery adapts to two or three columns and uses a single list on narrow screens or at large font sizes. A previously selected compact layout stays compact.

Open **Saved** to search your bookmarks by article, collection or private note. Write a tag such as **#night_sky** in a note to create a filter. Tags start at a word boundary after whitespace or at the beginning of a note. They support letters, digits, hyphens and underscores up to 40 characters, beginning with a letter or digit. Filter by **Notes** to see all annotated articles. Tap a note to edit it, or delete it and use **Undo** to recover it. Unsave an article after deleting its note to remove the bookmark as well. History has its own search and filters.

An empty library search now suggests illustrated articles from the included guides. Refresh to see more. The guide reader includes a progress line and a link to the next article. Focus mode hides the extra controls.

Android 0.5 introduces the [Field Atlas identity](../../brand/Folio.html), a Pinned filter that appears after your first pin, and offline **Privacy & licenses** in Preferences. With history paused, Folio skips saving and restoring scroll positions. History → Clear removes visits and reading positions while leaving bookmarks and notes intact.

Android 0.4 added a Storage view, article previews, a reading focus mode, new picks per collection, and resumable local imports. Tap the drive beside Collections to inspect space, or use the sort control to switch ordering and row density. Search can filter by collection name without opening archives. Choose a serif or sans serif typeface in Reading preferences. The reader collapses standalone Wikipedia infoboxes on pages up to 1.5 MB, keeping the introduction visible. The toolbar’s focus mode hides reader controls until you exit it. Search presents early title matches while full-text indexes are still being searched.

See [Android release checks](../android/release.md) for the release pipeline and performance methodology.
