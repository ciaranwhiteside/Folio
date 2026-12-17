# Folio 0.39

[Universal Android preview](Previews/Folio-0.39-universal.apk) · [Library screenshot](Previews/Folio-039-library.png)

Version code 39, 93,670,324 bytes. SHA-256 `910EE52EA614FDA0DEA14320C1C97A267E25C3B4E9C7DEE630C002035AD3A9B8`.

The library offers filters for pinned items, ZIMs, PDFs, EPUBs, maps and guides when those choices narrow the list. Select All to restore everything. Search and reading history keep their full scope.

Built with `./gradlew.bat :app:assemblePreview`. Verified signing continuity with 0.38 r2, native checks, ZIP alignment, mapping and inventory. On Android 16 x86_64, linked a real PDF and EPUB in the debug app, installed the optimized preview in place and checked each filter and reset. Debug instrumentation passed ReaderSmokeTest.formatShelves and pinnedShelfAndOfflineNotices. Android unit tests, shared JVM tests and desktop compilation passed. LibraryShelfTest exercises 100,000 synthetic records. Physical devices, optimized 0.38 upgrade and desktop UI remain unverified for this version.
