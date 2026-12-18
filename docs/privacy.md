# Folio privacy notice · Android and Windows

Updated 18 December 2026 for the 0.2 beta candidate. Folio works without an account. It includes no advertising or analytics SDK. Reading and searching a downloaded collection happens on your device. Explore, downloads, update checks and sharing can involve network connections.

## Your library and history

Folio stores library records, reading positions, preferences, bookmarks and notes locally. In settings, turn off Remember history to stop recording visits and scroll positions. Clear history to remove existing visits and positions. This leaves bookmarks and notes intact. Removing Folio does not erase files you saved elsewhere, backups or copies shared with other people.

On Android, Folio disables automatic app-data backup. Export your notebook before uninstalling. Windows keeps local application data separately from the portable program folder. Deleting the program folder alone does not clear that data. Your device backup tools or cloud file providers may retain additional copies.

## Windows interactive reading

Opening interactive content runs code from the selected archive in a separate local Chromium browser context using Edge or Chrome. Folio requests offline mode and disables service workers and browser downloads for that context. Your browser and operating system have their own settings and policies. Only open interactive content from publishers you trust.

## Questions and reports

[Contact the project on GitHub](https://github.com/ciaranwhiteside/Folio/issues). Reports there are public. Leave out private titles, notes, location data, access links and unredacted screenshots. You can describe an issue using a built-in sample collection.

## Removing a collection

By default Folio keeps saved page titles, collection names, page identifiers and notes on this device when you remove a collection. You can choose to delete the associated bookmarks and notes during removal. For an unavailable collection you can also delete individual notes and bookmarks from Saved.

## Notebook exports

Folio JSON exports and ZIP backups include saved page titles, archive identifiers, article paths, notes and available collection names. The backup is unencrypted. Imported bookmarks can remain on this device even without their source collections.

Research briefs rank selected passages on your device. Copying a brief places excerpts and source references on the system clipboard, where other apps or clipboard syncing may access them.

EPUB guides include the same reviewed titles, source names and quotations as HTML guides. Private notes and tags require explicit inclusion. Exported files are readable by anyone who has access to them.

In Saved, Notebook (Markdown) includes matching page titles, collection names and notes, including tags. Quotes only (Markdown) and reading guides (HTML) include standalone quotations, even ones you typed manually. Guides also include the guide title and the selected page and collection titles. If you enable private notes, the guide includes all notes and tags for those pages. Review the selected pages before sharing. CSL JSON, RIS and BibTeX include page titles, collection names and PDF viewer page numbers when available. For documents inside archives, page titles can include the embedded document name. The file is unencrypted. The destination you choose may sync it to a cloud provider. Deleting notes in Folio leaves exported copies intact.

## Offline catalog

Choosing Save catalog or Refresh catalog downloads public listings from Kiwix without sending your search terms. In offline catalog mode Explore searches this local copy and keeps the query separate from online search. Remove saved catalog deletes the full local listing file and returns Explore to online search. The smaller topic previews remain separate. Saving a catalog does not change the schedule for optional edition checks.

## Edition checks

When you check for updates, Folio downloads public catalog metadata in pages and compares filenames locally. It sends no list of your installed archives for these checks. The catalog service receives ordinary connection information including your IP address. Folio keeps the latest matching updates and check time on the device. Optional weekly checks run on unmetered networks when the battery is not low. Downloads still require a separate action.

## Maps and location

The Android map viewer requests location only when you use the location control. The GPS provider requires precise access. Browsing and searching offline maps work without it. Folio stops requesting updates when you leave the foreground, close the map or stop GPS. Folio does not send your position to the catalog, expose it to archive scripts or save a location trail. Android manages the permission and the device’s location services.

Optional Android article indexes contain extracted text, titles and paths from the selected archive in private, unencrypted SQLite files excluded from Android backup. Remove index deletes the local search database. Linked file providers may download archive data while Folio indexes it.

Map search runs against the local archive. Named pins are saved only at your request, as coordinates, zoom level and name in app storage. They persist across history clearing and download removal. Use map search → Saved → Edit → Remove place to delete one. Coordinates copied to your clipboard are subject to your system’s clipboard settings.

When you select Search linked documents on Android, Folio asks the chosen document providers for read access using existing file grants. A provider may download a file. Folio temporarily copies each document into private cache for local text extraction. It does not send the query to the provider or create a permanent text index. A crash during copying can leave a temporary file in the app cache.

On Android, compatible linked ZIMs can be searched through a read-only file descriptor. Search snippets are derived locally and excluded from the page references saved for bookmarks, history and tabs.

## Optional actions

When reading history is enabled, Folio saves a bounded list of tab and page references. Turning off history clears the saved tab list. Notebook exports are unencrypted ZIP or JSON containing saved titles, collection identifiers, paths and note text. Folio does not control copies you export or the storage service you choose. Import keeps existing notes on conflicts. In the development build you can review changes and choose to append imported text before confirming. Kiwix XML is read locally. Identifiers are matched against your collections and the importer does not visit the supplied URLs.

On macOS and Linux, Read aloud sends short passages to the local system voice via standard input. Folio stores one temporary WAV file per phrase in its reader cache and deletes it after decoding. If Folio stops unexpectedly, a later startup attempts to remove abandoned files.

Windows Read aloud passes short passages over a local pipe to a fixed Windows PowerShell program using System.Speech. Folio plays the generated audio from memory. The installed speech engine receives the text.

On Android and desktop, passage comparisons stay in memory. Saving selected passages stores article bookmarks, collection titles and quoted excerpts in your notebook. Copy with sources sends selected text and titles to the system clipboard. Clipboard managers or clipboard sync may retain it.

The desktop reader copies extracted text to the system clipboard or writes it to a file only on request. Clipboard managers and devices with clipboard sync may retain copied text.

Read aloud requests an installed voice marked as offline from the Android text-to-speech engine. The engine receives the text being read. Voice search opens a separate speech recognition app and requests offline recognition. That provider may process audio online. Share text opens the Android chooser with a title and up to 50,000 characters of text.

Nearby sharing starts only after you tap Start sharing. Folio may request local network access. Folio encodes the link in a QR code locally. The link grants access to the selected collection without another password. Local HTTP traffic is unencrypted and may be observed on the network. Use a trusted network and only share material you can redistribute. When you select several collections, the link opens a catalog of those titles and file sizes. Download names include collection titles. If you enable browser reading, the sender receives title and article text searches and requests for articles, images and media, including the portions requested when seeking. Folio does not save a log of these requests. Other devices on the network may observe them. The recipient’s browser can retain URLs, search terms and history after sharing ends. The link and any active transfers expire after 15 minutes by default, or after one or three hours if you select a longer timer. Closing the sharing dialog stops sharing immediately. Moving the app to the background may leave sharing active until timeout. Stop sharing explicitly when done.

## Android interactive reading

Folio works without an account. Searches within your library run on this device. The default article reader blocks network loads, scripts and external links. The optional interactive view runs scripts supplied by the selected archive after you choose Open once. It uses a fresh web origin for each session, blocks WebView network loads and direct file access, and has no JavaScript bridge to Folio. Only use this feature with trusted archives. Folio has no advertising or analytics SDK.

Folio stores your settings, pinned collections, notes, saved articles, import information, transfer state and, if enabled, reading history and positions locally. Remember history is on by default. Turning it off pauses new visits and scroll checkpoints. Existing history and positions stay until you choose **History → Clear**. That action keeps saved articles and notes. Delete a note in the article editor. Removing a collection also removes its bookmarks and notes. Folio requests exclusion of its internal files and settings from Android backup and device transfer.

The home screen can display a photograph and approximate progress for an article in your history. Search results can display an image from the matching article. These images come from your selected archives. Folio does not send article titles to an online image service.

## Files and downloads

Standalone PDFs and EPUBs are linked to the file you select. While searching or reading documents or playing compressed media, Folio may create a temporary copy in private cache storage. Selecting multiple files links them in place after confirmation. Open in place keeps permission to read a file you choose through Android’s file picker. A provider such as a cloud drive may use its own network service to open that file. Copy into Folio stores a separate copy. Removing a collection leaves the original file intact. Clearing app storage deletes local app data, including private copies and notes.

Explore contacts the Kiwix catalog over HTTPS. Folio caches the first page of each browsed topic and language locally for offline viewing. It excludes typed catalog searches from this cache. The request may include your catalog search, language filter and result page. A download contacts the selected server and may follow redirects to a mirror. These services receive ordinary connection information including your IP address, the requested resource and any byte ranges needed to resume. Their logging and retention are controlled by their operators. Folio does not attach your reading history, notes or bookmarks to catalog requests.

In Downloads, use Transfer notifications to enable alerts or open Android settings. Folio does not request notification permission automatically when a queue is restored. Android may show transfer information in notifications, including on the lock screen depending on your device settings. You can control notification visibility in Android settings. You can pause or remove queued transfers in Folio.
