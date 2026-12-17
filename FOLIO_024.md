# Folio 0.24 preview

## Read and search documents

Library search can take you straight to highlighted PDF and EPUB passages. Android asks before including linked documents for each query. The file provider may use data. Android stages one document at a time with a 512 MB per-file limit. Library search returns up to 30 matching pages or chapters per file.

In PDFs, choose Text view to read selectable text at your preferred size and theme on desktop and Android 15 or newer. The match counter and arrows navigate occurrences on the current page. Choose Original page for scans, illustrations or complex layouts. There is no OCR.

In EPUBs, use Search document on Android or Find in book on desktop to search across chapters. These controls also work with EPUBs opened inside ZIMs. Title matches can open a chapter without a matching body passage.

## Checks

129 host tests passed with archive fixtures required and no skips. Android release lint reported no issues. Both APKs passed v2 signature and 16 KB alignment checks. The Android bundle passed native ELF alignment checks. Windows app image checks passed for SQLite FTS5, FFmpeg, Zstandard, PDF rendering and search, and the interactive runtime.

On a fresh API 36 x86-64 emulator, the optimized 0.23 universal APK saved a tagged note on Meteor showers and linked Listening.epub through Android Files. After an in-place update to 0.24, the saved note, tag, combined notebook search and Markdown dialog passed. Searching linked documents for playback returned Chapter 1 and opened the highlighted text without another permission prompt. This checks a local Downloads provider, not removable media or cloud providers.

The Android APKs use a test key. The Windows ZIP and release bundle are unsigned. Physical ARM64 devices, older Android versions, publisher signing and distribution checks remain open. See [Android release checks](ANDROID_RELEASE.md).
