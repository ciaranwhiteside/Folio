# Folio 0.20 preview verification

Android version code 20 targets API 37 and supports API 26 onward. The Windows app image uses internal version 1.0.20. The preview includes notebook search, spelling suggestions, document search, download recovery, optional edition checks and improved desktop article layout.

## Checks

- Gradle reported 87 passing host tests and seven skips across CompatibilityTest, IndexTest, InteractiveTest, LargeArchiveTest, LocalZimTest and MapTest. Run tools/test-archives.ps1 with -Fetch for archive fixtures before repeating those checks.
- Release lint reported no issues. Both test-signed APKs passed v2 signature verification and zipalign with 16 KiB page alignment. Native library alignment results and SHA-256 hashes accompany the packages in Previews/Android-0.20.
- A disposable API 36 x86-64 emulator passed debug instrumentation for PDF paging and search and the notebook flow. The optimized universal APK installed over debug. Searching for “metoer” suggested “Meteor showers” and selecting it opened the correct guide page. Screenshots and instrumentation output accompany the packages.
- The Windows image passed runtime checks for SQLite FTS5, FFmpeg, Zstandard, PDFBox and interactive content.

## Before publication

The APKs use a test key. The Android bundle and Windows distribution are unsigned. Physical ARM64 testing, older Android coverage, real archive regression, accessibility review, publisher privacy details, license review and release signing remain open. No comparative performance claim follows from this run.
