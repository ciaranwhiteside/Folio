# Folio 0.26 preview

## Read and collect passages

Open Contents → Key passages in supported articles and EPUB chapters. Folio selects up to five excerpts on the device. Check the surrounding text before quoting. Android finds the opening phrase on the rendered page, so repeated phrases can lead to an earlier paragraph. Desktop jumps to the paragraph. Add to note opens a draft for review. Saving keeps the passage with the bookmark.

Bookmark individual PDF pages and EPUB chapters, including documents inside ZIM collections. Search the chapter picker by number or title. On Android, pinch or double-tap an archive photo or original PDF page to inspect a detail. Desktop PDF zoom keeps the center in view and adds scrollbars.

## Recover interrupted work

Retry in library search revisits incomplete sources while keeping successful results. In Downloads, use Needs attention to find interrupted transfers. Search by title, language and edition. Low-storage messages estimate how much space to free, including a 16 MB reserve. Seekable Android imports can resume from a compatible partial copy.

## Checks completed

All 161 host tests passed with required fixtures and no skips. Android release lint reported no issues. Both APKs passed v2 signature checks against the previous preview signer, 16 KB ZIP alignment and 64-bit native alignment checks. The unsigned bundle passed 64-bit native alignment checks. The packaged Windows runtime passed SQLite FTS5, FFmpeg, Zstandard, PDF rendering and search, and interactive runtime checks.

On a disposable Android 16 x86-64 emulator the optimized universal APK upgraded from 0.25 to 0.26 in place. The saved article and tagged note survived. Combined search found both, the export chooser offered Markdown and RIS, and the note reopened from the article. The upgrade check stopped before creating an export file.

## Distribution

The Android APKs use a test key. The Android bundle and Windows ZIP are unsigned. Keep existing app data when upgrading a compatible preview. Back up important notes first. Physical ARM64, older Android releases, accessibility on real hardware, publisher signing and distribution checks remain open. See [Android release checks](ANDROID_RELEASE.md).
