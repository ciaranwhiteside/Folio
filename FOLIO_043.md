# Folio 0.43 Android preview

Explore now checks archive sources when browsing categories. Books includes Project Gutenberg in both the books and gutenberg directories. During a keyword search, Categories switches scope without losing the query or loaded pages. All categories removes that restriction. Find more matches scans up to ten additional pages per request.

Filter buttons preview the number of loaded editions after a toggle. Storage is estimated from the last free space check and queued transfers. The offline category picker includes artwork, source names, searchable aliases and counts for the current search and filters.

## Verification

The shared JVM tests cover filter combinations, duplicates and conflicting publisher names. Ten desktop Explore tests passed, including the saved catalog replay, category switching across pages and repeated large catalog loads. The replay uses the saved December 2026 catalog. Run the Android interaction check on a fresh English preview with `./tools/test-preview-categories.ps1 -Serial $Serial`.

The staged universal APK passed the category check on a fresh Android 16 x86_64 emulator at 135% text size. The radio query survived switching to Travel. Returning to All categories kept the image filter until Clear filters was tapped. The resulting screen showed Amateur Radio Q&A and one matching edition on each filter. The full-text label wrapped to two lines without clipping.

Both APKs passed signer continuity against 0.42, alignment and native checks. The ARM64 payload matched the universal build after excluding other architectures. Release lint reported zero errors and three warnings. The release bundle remains unsigned. Physical ARM and in-place upgrade testing remain open for 0.43.

## Windows x64

Extract Previews/Folio-Windows-0.43.0-x64.zip and open Folio/Folio.exe. The launcher uses version 1.0.43. The package includes the compact Explore controls and preserves paper choice when switching to Large print. Both changes postdate the 0.43 Android APK.

The desktop suite passed 195 tests. Its optional warm restore benchmark passed separately with 40 synthetic PDFs and one Gutenberg EPUB. Seven timed samples had medians of 3.105 ms to the first verified entry and 111.053 ms for all 41. These measure library state publication on the development machine, excluding startup.

The verifier matched 320 extracted files to the app image. Packaged FTS5, WebM audio and video, FFmpeg, Zstandard, XZ, narration, PDF rendering and search, and interactive runtime checks passed. The ZIP is unsigned. Clean-machine testing and redistribution review remain open. Of 74 JARs, 29 lacked recognized embedded notices. The review report lists 2 project modules, 6 release-tagged texts and 21 supplemental texts for those entries.
