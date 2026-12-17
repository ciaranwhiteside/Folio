# Folio 0.21 preview

Android version code 21 targets API 37 with minimum API 26. The Windows app image uses internal version 1.0.21. Packages are local in Previews.

## Reader and library changes

- Local ZIM lookup, indexing and reading now agree on XHTML and alternate HTML content types.
- Search distributes equally ranked results across sources. Sources lists matches and incomplete searches, including collections beyond the 960 combined result limit. Counts reflect provider limits.
- Saved exports selected entries as Markdown. Notes and bookmarks remain editable after collection removal by default. Deleting them during removal requires an explicit choice.
- JSON backups include collection names. Kiwix XML bookmarks can be restored before their ZIM files. Portable ZIM bookmarks reconnect on an unambiguous UUID match when the target is unoccupied.

## Verification

All 103 host tests passed with no skips, including the strict desktop archive suite. Release lint found no issues. Both APKs passed v2 signature checks and zipalign with 16 KiB page alignment. The release bundle was checked for native alignment. Checksums and reports are in Previews/Android-0.21.

On a fresh API 36 x86-64 emulator, install the 0.20 universal preview and run tools/test-preview-upgrade.ps1 with -Serial emulator-5598 -Phase seed (substitute the actual FolioQA emulator serial). Install the 0.21 universal APK with adb install -r targeting that emulator. Repeat the script with -Phase verify. The test passed on both optimized APKs. It confirmed a saved note survived a restart and upgrade, its tag remained selectable, the Markdown dialog opened and the original article still showed the note. The external script avoids the debug instrumentation runner's missing Kotlin runtime dependency against minified apps.

The Windows app image passed SQLite FTS5, FFmpeg, Zstandard, PDFBox and interactive runtime checks. Packaging verified the ZIP includes the executable, component inventory and JVM.

## Open release work

The APKs use a development key. Windows and the Android bundle are unsigned. Physical ARM64 and older Android testing, desktop native save-dialog checks, accessibility review, license review, publisher privacy details and production signing remain open. The search stress test uses synthetic collections and does not establish a live performance lead over Kiwix.
