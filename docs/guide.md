# Folio field guide

Folio is an offline library and reader. Prioritize opening downloaded content reliably, finding information across sources and making long reading sessions comfortable.

In the desktop media player, click the video to play or pause. Space or K toggles playback, J and L skip ten seconds, M toggles mute and Home returns to the start. Left and right arrows also skip when the player surface has focus.

## Try it

Start with **The Night Sky**, **Wild Earth**, **Ocean Life** or **Ancient Worlds**. Each built-in guide has three articles. Search the library for **night** to find articles across two collections, or open one collection to search just its pages. Save a page with the bookmark icon. The last opened article appears on the library cover.

On Android, use **Explore** to compare sizes, editions, dates and languages. Large downloads default to unmetered networks. **Manage** opens a persistent transfer queue with pause, resume, retry and cancel actions. Android schedules background work, which may wait for a suitable network or device resources. Reopen Folio after an explicit force-stop. If a server does not support byte ranges, Folio restarts that file.

**Reconnect file** in an Android linked collection restores access without removing the library entry. A moved ZIM must match the saved archive UUID. When a PDF or EPUB loses its permission, reselect the same Android document. A matching filename alone cannot reconnect it.

**Open in place** links a modern, local, seekable single-file archive via Android's document picker. Leave it in place and keep the storage mounted. **Copy into Folio** makes a separate, checksum-verified copy. After cancellation by the system or pausing, local copies can resume when the provider exposes a seekable stream with the same length, ZIM header and overlap. For non-seekable sources, Folio compares the saved bytes as the provider streams them again, then writes only the remaining data. An interrupted comparison preserves the checkpoint. If Android loses file access, select the same document again and choose **Copy into Folio** to resume the stopped import. A mismatched copy restarts. Explicitly removing a transfer discards partial data. Compatible linked files and copies support native title search and full-text matches when the archive includes a usable index. Linked files retain page-path prefix search as a fallback. Removing an archive keeps its bookmarks and notes unless you select **Also delete bookmarks and notes**. Originals stay untouched.

**Find** searches within an archive article. **Contents** lists section headings with link targets. Use the pencil or **More reading options → Article note** to add a private note and save the article. Search these notes under **Saved**. Reading preferences let you pause new history entries. This does not erase existing history, reading positions, notes or saved articles.

Windows opens local files in place. Leave them at the selected path. Windows supports version 5.0 and 6 single-file archives with uncompressed, XZ or Zstandard content, page path prefix lookup, headings, internal article links, compatible images, in-page search, Explore and verified downloads. Partial downloads reopen paused. If a verified archive was moved into place but registration was interrupted, Downloads shows Downloaded · Ready to add. Retry checks the stored file against its recorded SHA-256 and adds it without another download. Cancelling removes the queue entry and partial files, leaving completed archives intact. Completed files remain under .folio/downloads when removed from the library. The standard desktop reader leaves archive scripts off. For trusted content, the interactive view opens a separate temporary browser window. It requires Edge on Windows or Chrome on macOS or Linux.

### Manage reading tabs

Open **Reading tabs** from the library or select the title while reading. With five or more background tabs, search by page title or collection. **Close duplicate tabs** keeps tabs with different sections or navigation histories. Scrolling to different places on the same page does not make the tabs distinct. **Undo close** restores the most recent change until you leave the chooser, even after **Close all**. With history enabled, **Reopen closed tabs** restores the most recently closed group in the same workspace. Repeat to recover earlier groups, up to 24 tabs. Closing the workspace or clearing history forgets that set.

On Windows, press **F1** for shortcuts. **Ctrl + K** starts or refocuses search, **Ctrl + Tab** opens reading tabs, **Ctrl + Shift + T** reopens the last set of closed tabs and **F11** toggles focus mode while reading.

### Share a collection nearby

On a trusted private network, open **Share nearby** on a supported local ZIM. Choose **Add collections** to include other local ZIMs. Search by title and check each collection to include. The original collection stays selected. Choose a timer before starting, then scan the QR code with the receiving device. By default a single selection downloads directly. Multiple selections open a browser catalog with individual download links. Linked Android archives and standalone documents are excluded. The link uses unencrypted HTTP. Keep the dialog open until the recipient confirms the download. The byte count includes retries and partial requests, so it cannot confirm delivery. Closing the dialog or reaching the time limit stops all active transfers.

### Read on another device without installing Folio

Before starting **Share nearby**, turn on **Allow browser reading**. Open the QR link, choose **Read**, and browse titles or search by the beginning of a title. Choose **Search article text instead** on a title results page to search the selected collection’s available index. Folio returns up to 120 matches per page with highlighted excerpts. Android can use an embedded index or a local one. Desktop uses the local index. An unfinished index can give incomplete results. The browser receives simplified articles with local links, supported raster images and expandable quick facts. Embedded audio and video use browser controls with autoplay disabled. Uncompressed clips stream directly from the archive and support seeking. Compressed clips up to 512 MiB stream one at a time. Seeking far ahead can take longer because decoding starts at the cluster boundary. Transfers that stall for over a minute may disconnect. Playback depends on the receiver’s codecs. Archive scripts, external resources and embedded documents are excluded. Use the download link for the full archive. The share link and article requests travel over unencrypted HTTP, so use a trusted private network.

### Navigate a long PDF

Select the page number to browse thumbnails. With more than four pages, drag the slider to preview a different part of the document or type a page number. Choose **Go** or select a thumbnail. On Android and desktop, use **Contents** to search embedded bookmarks that point to pages in the same PDF. External actions are ignored. Android may skip bookmarks in encrypted documents or when compression or document complexity exceeds what the reader supports. You can still navigate by page number in any PDF that opens.

### Resume a desktop EPUB

Open a standalone EPUB or an EPUB inside a ZIM without choosing a chapter to resume the last chapter viewed. Direct links, bookmarks and search results take priority. Turn off **Remember history** to read from the beginning without changing your saved place. Embedded books keep separate scroll positions even when their chapter filenames match.

### Make an EPUB reading guide

In Saved, narrow the notebook with search or tags, then choose **Export → Reading guide (EPUB)**. Review the selected pages before saving. The book contains titles, source names and standalone quotations by default. Turn on private notes only when you intend to share those too. Full articles and archive files stay out of the export. Folio groups notebooks larger than 512 pages into chapters of up to 50 entries.

### Read wide tables

Scroll sideways to compare columns. In simple data tables with a header row, Folio keeps the first column visible when there’s enough room. Tables with merged cells, images or nested tables retain normal scrolling.

### Browse article images

Open an illustration, then select **Browse images** in an article with multiple pictures. Search by caption or image number, or select a thumbnail to jump to it. Clear the search to return to the current image. Pictures come from the offline archive. Android includes up to 512 distinct eligible images per article or EPUB chapter.

On desktop, use Left and Right or Page Up and Page Down to move between images. Home and End jump to the first and last pictures. Use + and − to zoom, 0 to reset and Escape to close.

### Search saved quotations

Open **Saved → Quotes** to browse quotations across the currently filtered pages. Enter words in any order to search only the quotation text. Choose **Find in source** to reopen the passage when supported. Quotations from unavailable sources remain readable. Results show up to 50 quotations per page.

### Read a citation in place

Select a numbered citation in a supported offline article to read and select its text. **Back to reading** closes the reference without scrolling the article. Choose **Add to note** to review a quotation in the current article or chapter’s note. Save it explicitly or discard the draft. Saved quotations can appear in quotation exports and reading guides. This works for same-page Wikipedia references and marked HTML or EPUB footnotes. For EPUBs, Folio can also open marked notes from a separate HTML file in the book, even if that file is absent from the chapter list. The reader looks up a cross-chapter reference only when tapped, in files up to 1.5 MB. Ordinary section links retain their navigation behaviour. Previews are plain text and limited to 512 notes and 128,000 characters per page. Android skips preview preparation for HTML larger than 1.5 MB.

### Try a reading style

Open **Reading preferences** in an article. Preview a passage with **Book**, **Compact** or **Large print** while keeping the selected paper colour. Fine-tune the text size, typeface, margins and line spacing, then choose **Done** to save or **Cancel** to discard. A sample appears if no text is available. Fixed-layout PDFs retain their original typography.

### Browse beyond 960 results

Select a single indexed ZIM in **Sources** and choose **Search deeper in this archive**. When the ranked list overflows and the index returns excerpts, choose **Browse all full-text matches**. Previous and Next move through 120 index matches at a time. Page one starts at the beginning of the full-text index results, so some entries can also appear in the ranked list. **Back to ranked results** restores the combined title and text search.

### How library results are ordered

Exact titles come first, followed by whole phrases, partial title matches and other hits. For example, searching for “art” puts “Modern art” above “Artisan”. Results can move as slower collections finish. Within each group Folio alternates between collections in library order.

### Create a research brief

In **Compare passages**, select at least two excerpts, then choose **Create research brief**. Folio ranks passages on your device by search relevance, distinctive words and collection diversity. It picks up to six excerpts, skips near-duplicates and includes a numbered source list when you copy. Open each source to check the surrounding context. Index snippets can be incomplete, and repeated wording can hide genuine differences between sources. The brief uses extractive ranking without a generative model or a network request.

### Look beyond the first page in Explore

Apply an edition filter in the online catalog and choose **Find more matches**. Folio checks up to ten additional pages, stopping at twelve or more new matching editions, two consecutive pages with no new editions or the end of the catalog. If pages repeat, you can continue checking later pages. Stop keeps the pages already received. Retry resumes at the failed page. The offline catalog searches its saved entries without network requests.

### Compare offline sources

Search for a topic and choose **Compare passages** once two results include text. Folio takes a snapshot of the current results and alternates collections. Wait for search to finish before opening the comparison if you want all returned passages.

Select excerpts, choose **Selected** to narrow the view, then use **Copy with sources** to copy them in selection order with their article and collection titles. **Open source** opens the reader. Back returns to the comparison with your selections and scroll position intact. **Save selected to notebook** bookmarks the sources and appends the displayed excerpts to their notes. Existing notes are preserved. If a note would exceed 4,000 characters, Folio leaves the whole batch unsaved so you can adjust your selection. Closing the comparison or changing the query clears the temporary selection. It is kept in memory and does not survive an app restart.
