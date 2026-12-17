# Folio 0.28 preview

## Find a passage

Choose a ZIM under Sources and select Search deeper in this archive for up to 960 results. If a preview includes your exact phrase, open it to start Find and step through occurrences. The first occurrence may differ from the preview.

On Android, Folio uses a built-in full-text index when available. For titles-only archives you can build a local text index. On Windows, choose Build index to search article bodies. Indexing uses extra disk space and may exceed the original archive size. Pause and resume as needed. In Storage, select Indexed to review disk usage. Removing a local index preserves the archive and saved pages.

## Work with notes

Tap a title in notebook search results to open the page, or tap an excerpt to edit the full note. Editing preserves bookmark order. If saving fails, keep the editor open and retry after freeing space. In Saved, filter by tag or phrase before choosing Export. Markdown includes private notes. RIS and BibTeX include page and collection titles. Check author and date details before citing.

## Verification

All 210 host tests passed with required archive fixtures and no skips. Android release lint found no issues. Both APKs passed signature continuity and alignment checks. The unsigned Android bundle passed native alignment checks. SHA-256 checks passed for both APKs, the bundle and the Windows ZIP.

The extracted Windows ZIP passed SQLite FTS5, FFmpeg, Zstandard, PDFBox rendering and search, interactive runtime and narration checks. Narration verification uses in-memory speech synthesis.

On a fresh Android 16 x86-64 emulator, the optimized universal APK upgraded from 0.27 in place. A tagged note survived, combined search found it, all three export options appeared and the article reopened with the note intact.

The Android 16 debug notebook test checked a force-stop between editing and exporting. See [Android test details](ANDROID_SCALE.md) for the procedure and index measurements.

## Before installing

Back up important notes. The APKs use a test key. The Android bundle and Windows ZIP are unsigned. Physical ARM64 testing, long-running background transfers, hardware accessibility testing, licensing review, publisher signing and distribution checks remain open. See [release checks](ANDROID_RELEASE.md).
