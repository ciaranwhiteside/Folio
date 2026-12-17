# Folio 0.43 Android preview

Explore now checks archive sources when browsing categories. Books includes Project Gutenberg in both the books and gutenberg directories. During a keyword search, Categories switches scope without losing the query or loaded pages. All categories removes that restriction. Find more matches scans up to ten additional pages per request.

Filter buttons preview the number of loaded editions after a toggle. Storage is estimated from the last free space check and queued transfers. The offline category picker includes artwork, source names, searchable aliases and counts for the current search and filters.

## Verification

The shared JVM tests cover filter combinations, duplicates and conflicting publisher names. Ten desktop Explore tests passed, including the saved catalog replay, category switching across pages and repeated large catalog loads. The replay uses the saved December 2026 catalog. Run the Android interaction check on a fresh English preview with `./tools/test-preview-categories.ps1 -Serial $Serial`.

The staged universal APK passed the category check on a fresh Android 16 x86_64 emulator at 135% text size. The radio query survived switching to Travel. Returning to All categories kept the image filter until Clear filters was tapped. The resulting screen showed Amateur Radio Q&A and one matching edition on each filter. The full-text label wrapped to two lines without clipping.

Both APKs passed signer continuity against 0.42, alignment and native checks. The ARM64 payload matched the universal build after excluding other architectures. Release lint reported zero errors and three warnings. The release bundle remains unsigned. Physical ARM and in-place upgrade testing remain open for 0.43.
