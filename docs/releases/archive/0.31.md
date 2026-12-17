# Folio 0.31 preview

## Compare sources offline

Choose **Compare passages** when two or more results contain text. The comparison alternates collections and shows results available when you opened it. Select passages to narrow the view, copy them with source titles or save them to your notebook. Opening a source and going back retains the selection. Close the comparison to discard the temporary selection.

Saving bookmarks the articles and adds the excerpts to existing notes in one operation. If a note would exceed 4,000 characters, adjust the selection before saving. Copied text goes to the system clipboard. Other software may have access to it.

## Return to the relevant words

Search previews favor nearby terms and support overlapping matches in unspaced text. Tap an excerpt to look for the passage in the reader, even when the query uses a different word order. A preview may combine distant fragments. When a long quotation cannot be found, try **Find beginning**, **Find middle** or **Find ending** where available. Shorter searches can match more than one passage.

## Keep downloading

Folio can resume through mirrors that limit each HTTP range. Pausing a stalled request interrupts the connection. Temporary server failures can retry without blocking fresh downloads. Long server waits may require manual resumption after the displayed time. Android progress notifications are optional.

## Verification

All 270 host tests passed with the required archive fixtures. Android release lint reported zero errors and one available update for a test dependency. The Android 16 emulator upgraded from the universal 0.30 APK to 0.31 and retained the test note. Search filters and export choices were verified. The ARM64 APK was signature and ABI checked only.

The extracted Windows package passed SQLite FTS5, FFmpeg, Zstandard, XZ, narration, PDFBox rendering and search, and interactive runtime checks. SHA-256 manifests were verified for both APKs, the bundle and Windows ZIP.

## Distribution

The Android APKs use a test signature. Install the ARM64 APK on compatible phones or the universal APK for broader device support. The unsigned bundle requires publisher signing. The Windows x64 preview includes its runtime. These are local preview builds. Physical-device performance, battery use, publisher signing, distribution rights and macOS and Linux runtime validation remain open.
