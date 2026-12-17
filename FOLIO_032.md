# Folio 0.32 preview

## Reading and research

- Open a PDF’s page number for thumbnails, page entry and searchable contents. The current chapter is highlighted. Clearing the filter returns to it. Some encrypted or complex files only offer page navigation.
- Compare offline excerpts and create a research brief with numbered sources. Review excerpts in context before citing them. Ranking runs locally and does not generate new text.
- Export selected Saved pages as an EPUB reading guide. Private notes and tags are optional. Review the contents before sharing the unencrypted file.
- Explore filters run in the background and can look beyond the first catalog page. A bounded scan may still miss later results.

## Verification

The local build passed 69 Android unit tests, 133 desktop tests and 88 shared JVM tests with no skips. Release lint reported one available update for a test dependency and no errors. The extracted Windows x64 package passed runtime checks for search, compression, media, narration, PDF handling and interactive content.

On an offline Android 16 x86_64 emulator, the universal APK upgraded from 0.31 to 0.32. The saved article, note and tag survived. Filtering, opening the export chooser, cancelling and reopening the note passed.

## Distribution

Use Previews/Android-0.32/Folio-arm64.apk on ARM64 phones or Folio.apk for all supported architectures. On Windows x64 extract Previews/Folio-Windows-0.32-x64.zip before running Folio.exe. Check the adjacent SHA-256 manifests.

These APKs use a test signature. The bundle is unsigned. Publisher signing, distribution rights review, public privacy details and physical-device validation remain outstanding. This build does not establish a performance advantage over Kiwix.
