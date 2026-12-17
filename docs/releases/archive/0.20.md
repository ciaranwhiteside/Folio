# Folio 0.20 preview verification

Android version code 20 targets API 37 and supports API 26 onward. The Windows app image uses internal version 1.0.20. The preview includes notebook search, spelling suggestions, document search, download recovery, optional edition checks and improved desktop article layout.

## Checks

- Gradle reported 87 passing host tests and seven skips across CompatibilityTest, IndexTest, InteractiveTest, LargeArchiveTest, LocalZimTest and MapTest. Run tools/test-archives.ps1 with -Fetch for archive fixtures before repeating those checks.
- Release lint reported no issues. Both test-signed APKs passed v2 signature verification and zipalign with 16 KiB page alignment. Native library alignment results and SHA-256 hashes accompany the packages in Previews/Android-0.20.
- A disposable API 36 x86-64 emulator passed debug instrumentation for PDF paging and search and the notebook flow. The optimized universal APK installed over debug. Searching for “metoer” suggested “Meteor showers” and selecting it opened the correct guide page. Screenshots and instrumentation output accompany the packages.
- The Windows image passed runtime checks for SQLite FTS5, FFmpeg, Zstandard, PDFBox and interactive content.

## Before publication

The APKs use a test key. The Android bundle and Windows distribution are unsigned. Physical ARM64 testing, older Android coverage, real archive regression, accessibility review, publisher privacy details, license review and release signing remain open. No comparative performance claim follows from this run.

## Follow-up source checks after packaging

The seven archive checks skipped during packaging passed after fetching five SHA-256-verified ZIMs (two climate editions, Wikipedia Top, Estonian Gutenberg and Bhutan). The strict source run also included two new synthetic ZIM tests for XHTML and alternate HTML MIME types. All 96 host tests passed with zero skips, 32 each in shared, Android JVM and desktop. Release lint remained clean. These reader fixes are pending the next binary build.

The desktop index resumed after cancellation, scanned 17,325 entries, indexed 3,701 articles and returned 32 body matches. The Wikipedia Top test measured a median 2.042 ms and p95 3.009 ms for combined prefix lookup and text extraction across 200 operations on eight repeated terms. This excludes rendering and device startup. It does not establish performance on cold queries or a lead over Kiwix.

Run tools/test-archives.ps1 -Fetch on Windows with Edge to reproduce the archive suite. The script now collects the full catalog when absent. A separate fresh capture validated 3,705 entries across 15 pages. The catalog is live and can change between runs.
