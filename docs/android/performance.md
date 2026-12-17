# Reproducing Android scale and timing checks

Use a separate disposable AVD. FolioScale used the Pixel 5 hardware profile, Android API 36 Google APIs x86_64, 2 GB RAM and an 8500 MB data partition. Do not use the test runner on a personal phone. The driver clicks within installed apps and records screen contents. Keep production credentials out of this environment.

## Repeated passage navigation

Use a fresh API 36 emulator with the debug and instrumentation APKs installed. The climate-change fixture is pinned in tools/test-archives.ps1. Keep the test filename paper61.zim so the reader opens the same article as the extraction code.

```powershell
adb -s $Serial push build/nopic15.zim /data/local/tmp/paper61.zim
adb -s $Serial shell run-as io.folio.reader mkdir -p files/archives
adb -s $Serial shell run-as io.folio.reader cp /data/local/tmp/paper61.zim files/archives/paper61.zim
adb -s $Serial shell am instrument -w -e passages yes -e class 'io.folio.reader.DocumentReaderTest#repeatedPhraseNavigation,io.folio.reader.DocumentReaderTest#keyPassageNavigation' io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

The repeated phrase test selects the second paragraph matching “carbon dioxide” and checks that its surrounding text differs from the first and produces one rendered match. The automatic passage test checks all five selected excerpts for unique WebView matches. These checks do not establish uniqueness for duplicated paragraphs in other archives.

## Notebook persistence and export on Android

On a fresh English Android 16 (API 36) x86_64 emulator with the debug and instrumentation APKs installed, use the following PowerShell commands. Set `$serial` to the disposable emulator serial. Use an empty notebook and Downloads directory. The second test removes the test bookmark and leaves three synthetic exports in Downloads.

```powershell
$runner = 'io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner'
$test = 'io.folio.reader.NotebookFlowTest'
adb -s $serial shell am instrument -w -e stopAfterEdit true -e class "$test#saveFilterAndUndo" $runner
adb -s $serial shell am force-stop io.folio.reader
adb -s $serial shell am instrument -w -e resumeEdited true -e saveBibTeX true -e saveMarkdown true -e saveReferences true -e class "$test#resumeEditedNotebook" $runner
adb -s $serial shell cat /sdcard/Download/Folio-references.bib
adb -s $serial shell cat /sdcard/Download/Folio-references.ris
adb -s $serial shell cat /sdcard/Download/Folio-notebook.md
```

Check for `OK (1 test)` on each run. The first creates a note on Meteor showers and edits it from library search. The second checks the stored page and revised note before opening Folio, filters by tag, saves all three files through DocumentsUI and exercises delete, Undo and removal. On the API 36 emulator, both citation files identified Meteor showers and The Night Sky. Only Markdown included the revised note and sky tag. The separate `offlineNotebook` and uninterrupted `saveFilterAndUndo` tests also passed. These tests cover debug builds on an emulator.

## Search while indexing on Android

Use the pinned Top mini archive in build/top.zim and a disposable API 36 emulator with both debug APKs installed. The generated copy hides the embedded full-text key but keeps the original UUID. Do not install the original alongside it.

```powershell
node tools/make-index-fixture.cjs top
adb -s $Serial push build/noindex92.zim /data/local/tmp/noindex92.zim
adb -s $Serial shell run-as io.folio.reader mkdir -p files/archives
adb -s $Serial shell run-as io.folio.reader cp /data/local/tmp/noindex92.zim files/archives/noindex92.zim
adb -s $Serial shell am instrument -w -e indexScale yes -e indexAfter 5000 -e class io.folio.reader.ArticleIndexTest#concurrentSearch io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb -s $Serial logcat -d -s IndexScale:I
```

The test runs 40 FTS4 queries for “the” with a 20-row limit and a 75 ms interval after each read. It checks that the scan advances, pauses at a durable checkpoint, and removes the index. Timings include database opening and excerpt retrieval. They exclude title lookup and rendering.

On the API 36 x86-64 emulator, starting after 512 indexed articles, the original implementation failed 39 of 40 queries with database locks. With HTML parsing outside transactions and write-ahead logging enabled, all 40 succeeded (median 2 ms, p95 4 ms). Repeating from 5,001 through 5,724 indexed articles also passed (median 2 ms, p95 3 ms, maximum 26 ms). The latter scan reached entry 80,896 of 705,601. This is a concurrent-read test on a partial index. Full build throughput and physical-device performance remain unmeasured.

## Complete archive scan and local text index

Use the same Top mini setup described above, with no existing index. Run the following separately from the concurrent read test.

```powershell
adb -s $Serial shell am instrument -w -e fullIndex yes -e class io.folio.reader.ArticleIndexTest#fullIndex io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb -s $Serial logcat -d -s FullIndex:I
```

The Android test records elapsed time and index bytes every 5,000 articles. It checks all 705,601 directory entries, verifies the final checkpoint, searches for London, Paris and Earth, checks for duplicate paths in each result set, and removes the test index. Use an emulator with at least 2 GiB free before copying the test file. The full-index run has a 20-minute timeout.

On a disposable Pixel 5 profile running API 36 x86-64 with 3 GiB RAM, the debug build finished in 232,378 ms. It indexed 50,002 articles with zero skipped entries. The index occupied 308,256,768 bytes for a 296,858,160-byte archive. All three searches and index removal passed. Host tests ran concurrently for part of the run. This single emulator measurement does not predict throughput, battery use or storage ratios on physical devices or other editions.

For the desktop reader run `./gradlew.bat :desktop:test --tests LargeArchiveTest.scanWikipediaTop` with the original pinned archive. The digest includes every article path and title separated by zero bytes, followed by the decompressed HTML. The baseline read 50,002 articles in 26,024 ms. Using separate 64 KiB windows for the directory and its pointer table took 22,958 ms and 22,927 ms in two runs with identical SHA-256 output. These local timings include digest computation and exclude HTML parsing and database insertion. Cache state and concurrent host load can affect results.

## Transfer recovery beyond 2 GiB

Install the debug APK and its Android test APK on a disposable API 36 emulator named FolioQA followed by digits with at least 3 GiB free. Run `./tools/test-large-transfer.ps1 -Serial emulator-5586` with its actual serial. The script force-stops Folio between two instrumentation runs. A deterministic synthetic HTTP response ends at 2,149,580,923 bytes. The script checks the saved length after force-stop. The second run verifies a 64 KiB overlap request, appends the remaining bytes, verifies the ZIM trailer and independent SHA-256, and removes the staged file.

Passed twice on API 36 x86_64 with a 6 GiB data partition. The payload contains numbered blocks and a checksum, with no readable articles. This exercises actual file I/O and staging across process restarts. Network transport, WorkManager scheduling, background quotas and publication into the library require separate tests.

## Large, distinct archives

Use real single-file archives, one at a time, and retain the manifest after verification. The two large fixtures used here have different content, UUIDs and SHA-256 digests. Public mirrors rotate their catalog. If a named version disappears, use a previously verified copy. Do not silently replace the data or reuse timings for another version.

| Local name | Source | SHA-256 |
| --- | --- | --- |
| build/large0.zim | [Wikibooks English maxi 2026-10](https://lb.download.kiwix.org/zim/wikibooks/wikibooks_en_all_maxi_2026-10.zim) | 835014cde2c385f80a6388847fb8962429966a3a64a03b58552f1684cc83e7c8 |
| build/large1.zim | [Wikipedia English top1m mini 2026-11](https://lb.download.kiwix.org/zim/wikipedia/wikipedia_en_top1m_mini_2026-11.zim) | 5b1e992139023362715de9eedbb366a23d95849c513c53e955a943b7f5efc517 |

Build and install the debug reader and debugAndroidTest APKs. Use the SDK platform tools on PATH. Substitute the isolated serial below. The Wikipedia staging helper also verifies the AVD name FolioScale. Keep room for a copy on the host and one on the emulator, plus system and Gradle overhead.

1. Run `node tools/verify-fixture.mjs build/large0.zim`. Check its hash. Push it to Download on the emulator and choose Open in place in Folio.
2. Run the linked test. It checks 30 searches and reads up to four results per query through the same seekable document path as Folio. Inspect the log and verify distinct content digests. Unlink and remove the test fixture from this AVD before the second transfer.
3. Verify large1 with the same Node tool. Run the staging helper. It serves only this fixture on a single-use loopback socket with a random token. Android instrumentation connects to the host emulator loopback alias and uses the real streaming copy, trailer verification, SHA-256, metadata and publish routines. This bypasses the file picker, foreground notifications and WorkManager scheduling for the large copy.
4. Run the three-worker soak separately. It samples random articles, extracts content via libzim, hashes the HTML and searches for every third article by title. It reports the number of original paths among the top results. Redirects and aliases can differ. Test failures, time to resolve and decompress bytes, and search relevance are separate signals.

```powershell
adb -s emulator-5582 shell am instrument -w -e class io.folio.reader.DistinctTest -e volume books io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
node tools/verify-fixture.mjs build/large1.zim
node tools/stage-wikipedia.mjs emulator-5582
adb -s emulator-5582 shell am instrument -w -e class io.folio.reader.NativeSoakTest -e soak yes io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5582 logcat -d -s FolioDistinct:I FolioSoak:I
```

## Matched search and article comparison

Use the same 296,858,160-byte [Wikipedia Top mini](https://lb.download.kiwix.org/zim/wikipedia/wikipedia_en_top_mini_2026-09.zim) in both apps. The expected SHA-256 is 9e75b5f03b4ff61864772d811bd9715c9cdc27a429229abb779aaa3cc3aa8e05. Start the official Kiwix standalone 4.0.1 reader on that file. Install Folio's universal optimized preview and leave it on Library with Best of Wikipedia visible. Both apps should be past onboarding. The independent driver has no reader code or archive access.

```powershell
.\gradlew.bat :benchmark:assembleDebug :benchmark:assembleDebugAndroidTest
.\tools\compare-reader.ps1 -Serial emulator-5582
```

The 0.4 final comparison used `-Words 'Oslo,Stockholm,Helsinki,Copenhagen,Brisbane,Seoul,Mumbai,Cairo,Athens,Prague,Warsaw,Vancouver,Amsterdam'`. The original set is the default in the script.

Use fresh target names each run so history cannot supply the result. Pair zero warms both apps. Remaining pairs alternate app order. The driver scopes Folio to a collection, sets the full word in the focused field, and polls for an accessible matching label below the field. It accepts a repeated city alias such as Osaka, Osaka. A miss after 6.5 seconds stays in the raw CSV. This measures suggestion discovery, excluding time to open search and keyboard input. It does not measure exhaustive full-text completion.

After 550 ms to allow a user to see the result and previews to settle, the driver taps the result. It samples screenshots for 1.85 seconds. The endpoint is the first sample after the last mismatch with the final viewport. It compares a 160 × 120 downsample of the central 90% of the screen from 15% to 47% of screen height, with a 1% pixel tolerance. Both apps must show a WebView. Review saved screenshots for correct titles, errors and blank views. Restrict paired speed comparisons to matches on both sides, retaining misses and mismatches in the evidence. Displayed content, styling and prefetch policies differ. Sample intervals, screenshot capture, the emulator, OS caches and UI animations all affect these results.

The driver writes to build/reader-timing. Keep reports and selected frames, then dispose of the AVD and project-only test data. There is no need for personal files, accounts or access to a physical device.
