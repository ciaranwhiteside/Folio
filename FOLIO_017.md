# Folio 0.17 · Android and Windows preview

## Try it

Install Folio-arm64.apk on a recent ARM64 Android phone or Folio.apk for the universal build. Both are test-signed. On Windows x64 extract the whole ZIP and launch Folio/Folio.exe. The Windows launcher metadata uses 1.0.17. Keep the app and runtime directories together.

- On Android, open a seekable ZIM in place and search for a term from the body of a page. Compatible archives now use native search through the file descriptor. Look for highlighted excerpts and the article text indicator. Archives without usable indexes have more limited results. The linked-file test used a local file. Cloud and removable storage providers still need validation.
- On desktop, open a ZIM collection and select **Build index**. Pause and resume the scan or use **Remove** to recover disk space. Indexes retain unencrypted extracted text under ~/.folio/indexes independently of history. Folio processes one collection at a time, saves progress every 128 records and guards a 256 MiB disk reserve. SQLite FTS5 ranks matches with BM25, boosts titles and supports prefix matching on the last term. Up to 12 terms are used. Extraction covers readable HTML/XHTML up to 6 MiB per item and keeps the first 524,288 characters. Redirects, oversized documents and other formats can be absent.
- Play local archive audio or video in the desktop reader. Scrub, skip ten seconds, pause or mute. Embedded playback stages up to 512 MiB per item in temporary storage. The system player is an explicit fallback. Click reader images to enlarge them and zoom up to 5×.
- For a trusted scripted ZIM, use the code icon. Desktop starts a separate temporary Edge window on Windows through Playwright. It requires an installed browser. The archive route only serves local GET requests. Offline routing, blocked service workers and a restrictive content policy limit active content. Pages requiring workers, frames, remote services or submissions can fail. Browser service activity is still possible. Use trusted files and avoid entering sensitive data. Android uses its WebView. See [Playwright browser contexts](https://playwright.dev/java/docs/api/class-browsercontext).

## Evidence from this build

The [preview folder](Previews/Android-0.17/) holds test records, screenshots, checksums, lint output and alignment results.

- 76 host tests passed with no skips, including the required archive fixtures. Android release lint reported no issues. Both optimized APKs verified with APK Signature Scheme v2 and 16 KiB ZIP alignment. The release bundle passed the native alignment check.
- 10 general Android instrumentation tests and 3 archive tests passed on API 36, including filtering 50,000 synthetic records. A separate optimized universal APK launch returned 31 results for “greenhouse gases” with highlighted snippets. This is a result count for that library, not a recall benchmark.
- On desktop the climate archive scan resumed after a 128-record checkpoint and examined 17,325 entries. It indexed 3,701 articles with zero read errors. The “greenhouse gases” query returned 32 results. The Android fixture was a different edition.
- A real Estonian Gutenberg archive rendered its script-driven listing including Libahunt in Android WebView and headless Windows Edge. This checks one publisher application.
- The desktop media fixture is two seconds of VP8/Opus WebM. Tests cover video and audio decoding, playback controls, seeking, completion, temporary file cleanup and embedded media discovery. Audible output and sustained synchronization on long videos still need hands-on testing.
- The packaged Windows launcher passed tools/verify-runtime.ps1 for SQLite FTS5, FFmpeg, Zstandard, PDFBox and the interactive engine. The ZIP contains the application, JVM and notices inventory. Recreate downloaded test inputs with tools/test-archives.ps1 -Fetch. The disposable emulator and four test downloads were removed after verification.

## Release boundary

Folio implements its own interface and workflows. It uses existing engines including libkiwix/libzim on Android, FFmpeg via JavaCV, SQLite, PDFBox and Playwright on desktop. Review redistribution terms, codecs, source obligations and notices before publishing. The Android bundle and Windows package are unsigned. Production keys, publisher privacy details, store review, physical device testing and clean-machine verification remain open. See [Android release checks](ANDROID_RELEASE.md). CI changes have only been exercised locally.

The [Kiwix organization](https://github.com/orgs/kiwix/repositories) includes reader clients, libraries, command-line and server tools, branded builds, browser and Apple apps, and infrastructure for mirrors, distribution and operations. This preview targets reader features on Android and Windows. It does not deliver an iOS app, browser PWA, equivalent server or command-line suite, branded build service or distribution network. macOS and Linux builds remain unverified. No comparative speed or feature leadership claim follows from this test run.
