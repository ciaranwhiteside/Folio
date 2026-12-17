# Folio 0.46 preview

Explore checks up to two more catalog pages when a broad category has no matches on the first page. It stops at the first matching page. Stop search cancels this check. Find more matches lets you continue manually.

When a selected source or group has no matches, Explore suggests up to three alternatives in the saved catalog or loaded search results. It ranks related sources first. Selecting one keeps your search, language and edition filters.

## Android

The reader keeps hardware acceleration if Android 8 cannot report its WebView version. Known Chromium 69 providers on Android 8 still use software rendering to avoid black tiles after jumping to a section.

Use Folio-arm64.apk on ARM64 phones or Folio.apk on other supported devices. Both are signed previews. The unsigned app bundle is for release preparation only.

The universal 0.45 to 0.46 upgrade passed on a clean API 36 x86_64 emulator. The test verified a tagged note in search and in the article, reached the export file selection action without writing a file, and confirmed that With images stayed checked after switching to Books & literature and back to All categories. Release lint reported no errors and one test dependency version warning. Physical ARM64 verification and production signing remain open.

## Windows x64

Extract the entire Folio-Windows-0.46.0-x64.zip archive and open Folio/Folio.exe. The launcher reports 1.0.46. The preview includes the shared Explore category picker, saved catalog counts and source suggestions.

The verifier compared 320 extracted files with the app image. The extracted launcher passed SQLite FTS5, WebM audio and video, FFmpeg, Zstandard, XZ, Windows narration, PDF rendering and search, and interactive runtime checks.

The desktop suite passed 201 tests and the shared JVM suite passed 123. The opt-in restore benchmark passed separately. Across seven warm runs with 40 generated PDFs and one Gutenberg EPUB, median time to publish the first verified document was 2.907 ms and the full set took 113.587 ms. These development machine measurements exclude application startup.

The ZIP is unsigned. Clean-machine testing and redistribution review remain open. Of 74 JARs, 45 had recognized embedded notices. The report classifies the rest as two project modules, six with release-tagged texts and 21 with supplemental texts.

The standalone notice report verified 72 native entries (182,912,677 uncompressed bytes) inside the packaged JARs against NativeEntries.csv. JavaCPP contributed 52, FFmpeg 17, and Playwright, SQLite and Zstandard one each. This check compares the archive to its own inventory. It does not establish external provenance or permission to redistribute.
