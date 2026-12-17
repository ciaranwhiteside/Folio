# Folio 0.36 preview

## Windows x64 package update 0.36.3

The desktop article reader saves the first visible line’s character offset after scrolling settles. Reopening a paragraph at another width or type size keeps that character visible. Images and tables retain pixel offsets. The update also covers EPUB chapter fallbacks, incomplete search results and restoration by chapter path.

The build at `f154314` passed 185 desktop tests with the optional library restore benchmark skipped. A real Wikipedia archive exercised migration from a pixel offset and reopening at a different scale. A separate layout test covered rapid resizing, closing before the next frame and overriding a queued scroll. All 320 files in the extracted ZIP matched the build image and the packaged runtime checks passed. The launcher remains 1.0.36. Signing, native redistribution review and clean-machine checks remain open.

Folio-Windows-0.36.3-x64.zip is 185,918,282 bytes. SHA-256 is `96A300D295ADD9B4895240D0AF1493C5D34DADEEB85AA4712DA03FED6F1BA095`. Run `./tools/verify-windows-preview.ps1 -Version 0.36.3` with the corresponding build image.

## Windows x64 package update 0.36.2

The ZIP is 185,894,217 bytes, down from 203,449,930 bytes in 0.36.1. The Windows x64 build removes SQLite and Zstandard native binaries intended for other architectures and systems. Gradle compares the contents of each retained entry with its upstream JAR. The launcher version remains 1.0.36.

The Notices folder includes WindowsLibraries.csv for the original and filtered hashes and NativeEntries.csv for the 72 executable and native library entries in application JARs. Graphics.csv separately covers the extracted Skiko files. These inventories do not enumerate statically linked code or the Java runtime.

All 320 packaged files matched the build image. The extracted application passed runtime checks including SQLite FTS5, Zstandard, XZ, WebM, PDF rendering and search, narration and the interactive engine. Native dependency redistribution review remains open.

SHA-256 for Folio-Windows-0.36.2-x64.zip is `15E06EE998ECE476E7B2B977EE74B10CE55EB006C86A2A38A3BDE9D858FCB1C6`. Run `./tools/verify-windows-preview.ps1 -Version 0.36.2` with the corresponding build image.

## Windows notice update 0.36.1

The updated portable ZIP includes release-tagged JSON-java, JavaCPP, JavaCV, preset and FFmpeg texts in the app and Notices folder. Sources.csv records the upstream URLs and hashes. All 318 extracted files matched the build image and packaged runtime checks passed. The 74-JAR inventory includes 45 with embedded notices, 21 with supplemental texts, six with release-tagged texts and two Folio modules.

Only the Windows package and notice resources changed. The internal launcher version remains 1.0.36. Review of native library redistribution, source availability and attribution remains open. The original 0.36 results below apply to the earlier ZIP.

SHA-256 for Folio-Windows-0.36.1-x64.zip is `40760D8291B1B01803F7588886BFA1A6A92FCBBB5A8343F8EC2FC3EFAC8578C0`. Use `./tools/windows-notice-report.ps1 -Package Previews/Folio-Windows-0.36.1-x64.zip` to inspect this older ZIP.

## Reading and search

Find in PDF and EPUB now lists up to 960 matching pages or chapters on Android and Windows. On Android, First and Last jump through the results. Android PDF text search requires Android 15 or later. Whole, seekable linked PDFs open directly. Embedded documents and provider streams can still require temporary space.

On Windows, matches appear during the PDF scan. PDFs that restrict text extraction are marked incomplete in library search. Select **Review sources** to see which collections could not be searched completely. **Retry** keeps results from successful sources.

## Recovering files

On Android, reselect the original document and choose **Copy into Folio** to resume a stopped import. For a linked ZIM, use **Reconnect file** in the collection. Folio checks the archive UUID before changing the link.

On Windows, reconnect an external drive and choose **Check again** in the library. **Show files** lists the missing documents. Let existing PDFs and EPUBs load once before moving them so Folio can record their fingerprints. Open the moved file again to reconnect it. A changed document gets a separate identity.

## Installation

Use the universal Android APK for the broadest device support or the smaller ARM64 APK for a compatible phone. Both are preview-signed. Keep the existing app installed when upgrading from 0.35 to retain its data. The unsigned bundle is for release preparation only.

Extract the full Windows x64 ZIP before launching Folio.exe. This portable preview includes its Java runtime and component notices. Keep the original archives available at their saved paths.

## Verification on 17 December 2026

The local Gradle run passed 85 Android unit tests, 106 shared JVM tests and 180 desktop tests. The opt-in desktop restore benchmark was skipped. EPUB validation passed. Android release lint reported zero errors and one available update for the test-only JSON dependency.

Both APKs passed signature continuity, ABI, alignment, inventory and mapping checks. The universal APK includes ARM64, ARMv7, x86 and x86_64. The smaller build contains ARM64 only. On an Android 16 x86_64 emulator, the universal upgrade from 0.35 to 0.36 retained the saved note. Filtering, reopening the note and reaching the export review screen passed. The test stopped before writing an export.

On Windows, run `./tools/verify-windows-preview.ps1 -Version 0.36` with the corresponding build image and ZIP present. The extracted package matched all 313 files. Its test mode verified SQLite FTS5, FFmpeg, WebM audio and video decoding, Zstandard, XZ, narration, PDF rendering and search, and the interactive runtime.

## SHA-256

| Package | Digest |
| --- | --- |
| Folio-arm64.apk | `669594913C26F638490B540C4CFE22D16326AC98DAE5556CA3154742BD937594` |
| Folio.apk | `2C24A2B0AE09FEF85F0DD90931C1C57C156648E78E9D623DABE6035D3EEF0BC4` |
| Folio-unsigned.aab | `58889ED278FCC0EEC194E02EF6AD7776FD364E7FE1B1F4D58F440EF2A7698F55` |
| Folio-Windows-0.36-x64.zip | `8D4A89DF771AFA262594CC6B4FDCB0DF3BDF499BFDA661883AA75DEBBF6F3EA7` |

Production signing, physical Android hardware testing and distribution review remain open. The Windows inventory found 29 of 74 JARs without recognized embedded notices. Two are project modules. For 21 others the archive includes text matching a single declaration (19 Apache, XZ and zstd-jni). The other six need individual review. JSON-java references external text. JavaCPP and FFmpeg each have two artifacts with multiple declared options, and JavaCV has one. Parent metadata for Java wrappers does not establish the terms of native binaries.

Run `./tools/windows-notice-report.ps1 -Package Previews/Folio-Windows-0.36-x64.zip -Report build/windows-0.36-notices.csv` against the local ZIP and checksum to regenerate the component evidence. The report checks packaged JARs and text hashes. It does not establish that attribution, source availability or distribution requirements are satisfied. Review all components before redistribution.
