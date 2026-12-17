# Folio Android release checks

## Android UI checks

The android job uses a fresh API 36 Pixel 5 emulator. It runs Explore filter recovery at 200% text, then EPUB and PDF search at 160%. At standard scale it checks the Android file picker and parses a CSL JSON export after deselecting a reference and switching formats. Each test runs offline in its own instrumentation invocation. Before uploading a preview, the job runs `tools/test-optimized-preview.ps1` on the same emulator. It checks the signature and ZIP alignment, installs the optimized APK over debug, compares the installed SHA-256 and waits for the library search control. The Folio-android-ui artifact contains the emulator log, raw test status, launch report and verified digest. This same-version smoke test complements the separate previous-version upgrade check.

For a local run, assemble debug and debugAndroidTest, boot a fresh API 36 emulator named FolioQA followed by digits and run `./tools/test-android-ui.ps1 -Serial $Serial`. The script disables networking, changes font scale and leaves both packages installed. Dispose of the test emulator afterward.

## Wikipedia citation navigation

Use a fresh disposable FolioQA emulator with both debug APKs installed and the pinned nopic15 fixture from tools/test-archives.ps1. Set $Serial to its emulator serial. This test requires the Glacier article and skips unless explicitly enabled.

```powershell
adb -s $Serial push build/nopic15.zim /data/local/tmp/glacier.zim
adb -s $Serial shell run-as io.folio.reader mkdir -p files/archives
adb -s $Serial shell "cat /data/local/tmp/glacier.zim | run-as io.folio.reader sh -c 'cat > files/archives/glacier.zim'"
adb -s $Serial shell am instrument -w -e glacier yes -e class io.folio.reader.DocumentReaderTest#wikipediaCitation io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

The test taps a visible WebView citation, checks the note text and verifies that closing the dialog preserves the marker’s screen bounds.

## Concurrent legacy reads

On a disposable emulator with both debug APKs installed, use the pinned OpenZIM fixture. Set `$Serial` to the test emulator. Check for the log message confirming 24 XZ and 24 image reads. The test skips if the fixture is missing.

```powershell
./tools/fetch-legacy-fixtures.ps1 -Fetch
adb -s $Serial push build/legacy-small.zim /data/local/tmp/legacy-small.zim
adb -s $Serial shell "cat /data/local/tmp/legacy-small.zim | run-as io.folio.reader tee cache/legacy-small.zim >/dev/null"
adb -s $Serial shell am instrument -w -e class io.folio.reader.LegacyImageTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb -s $Serial logcat -d -s LegacyImageTest:I
```

## Stage the Android previews

With JDK 21, Android build tools 37.0.0 and the preceding universal preview present, run from the repository root in PowerShell. Leave production signing credentials unset. Each phase verifies the application ID, version, expected native architectures, signing continuity, ZIP alignment and native alignment. The first phase creates a new version directory. The preview mapping must match the R8 identifier in each APK and pass its embedded content hash. The release mapping must match the copy embedded in the bundle. The second writes SHA-256 checksums for the two APKs and bundle.

```powershell
.\gradlew.bat :app:assemblePreview :app:bundleRelease :app:nativeInventory
if ($LASTEXITCODE) { throw 'Universal build failed' }
./tools/package-android.ps1 -Phase universal
.\gradlew.bat -PqaAbi=arm64-v8a :app:assemblePreview
if ($LASTEXITCODE) { throw 'ARM64 build failed' }
./tools/package-android.ps1 -Phase arm64
```

## Android local article indexing

On a fresh disposable emulator with both debug APKs installed, run `node tools/make-index-fixture.cjs` against the pinned climate archive in build/climate.zim. The remove phase checks the Indexed filter, cancels removal, verifies full-text search, then confirms removal and verifies title search. The generated test copy hides the embedded full-text key and recomputes the trailer. It shares the original archive UUID. Keep it out of personal libraries.

```powershell
adb -s $Serial push build/noindex91.zim /data/local/tmp/noindex91.zim
adb -s $Serial shell run-as io.folio.reader mkdir -p files/archives
adb -s $Serial shell run-as io.folio.reader cp /data/local/tmp/noindex91.zim files/archives/noindex91.zim
foreach ($phase in 'pause','resume','remove') {
    adb -s $Serial shell am force-stop io.folio.reader
    $result = adb -s $Serial shell am instrument -w -e indexPhase $phase -e class io.folio.reader.ArticleIndexTest#restart io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    $result
    if ($result -notcontains 'OK (1 test)') { throw "Failed $phase" }
}
```

On the same disposable emulator, use the following test to simulate low storage without filling the device. It checks that a blocked build creates no database, a partial build keeps its checkpoint, and resuming indexes all 3,701 articles. It also checks the index footprint after removal.

```powershell
adb -s $Serial shell am instrument -w -e indexSpace yes -e class io.folio.reader.ArticleIndexTest#storagePressure io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

## Preview upgrade

On a fresh disposable FolioQA emulator, run `./tools/verify-preview-pair.ps1 -Serial $Serial` to check the universal 0.46 to 0.47 upgrade, saved notes, Explore defaults, category selection across a forced restart and export chooser. The script verifies both APK hashes first. The staged universal 0.34 and 0.35 previews passed this upgrade on 17 December 2026 on API 36 x86_64 with no pre-existing Folio installation. The note remained accessible after upgrading and reopening the article. Export was checked through the reference review screen and its Choose file action. No file was written.

## Large notebook restart

Use a fresh disposable FolioQA emulator with the debug app and test APK installed. Run `io.folio.reader.NotebookRestartTest` with `-e notebookPhase seed`, force-stop `io.folio.reader`, then repeat with `-e notebookPhase verify`. The seed requires empty notebook keys. Both phases compare 20,000 synthetic bookmarks, 20,000 multilingual notes and 100 source names after JSON decoding and import planning. Remove the disposable emulator afterward. This tests the persistence path separately from the system file picker.

For a separate cross-platform ZIP check, run the desktop NotebookBackupTest to generate `desktop/build/desktop-notebook.zip`. On another fresh emulator, copy this fixture into the test app’s cache under the same filename. Run the same seed and verify steps with `-e notebookZip yes` in both phases. This checks 25,000 bookmarks, 25,000 notes and 100 collection names. Retrieve `cache/android-notebook.zip` with run-as and compare the SHA-256 of the uncompressed `folio-notebook-v1` member in both ZIPs. ZIP timestamps can differ.

## Interrupted reader cache recovery

Use a fresh disposable emulator with the debug app and instrumentation APKs. Run io.folio.reader.CacheRestartTest with `-e cachePhase seed`, force-stop io.folio.reader and rerun with `-e cachePhase verify`. Seed leaves three 1 MiB simulated partial copies, an unrelated file and a symlink. Verify checks that startup removes only the copies before cleaning the two test controls. Run the linked PDF and EPUB reader tests afterward.

## Paused transfer upgrade

Use a fresh offline English API 36 x86_64 emulator named FolioQA followed by digits. Enable airplane mode and disable Wi-Fi after boot on that emulator. Mobile data can reconnect during initial setup. Set $Serial to its adb serial. Use the staged 0.46 and 0.47 previews with SHA256SUMS.txt. Both APKs must share the probe signer.

```powershell
.\gradlew.bat -PpreviewProbe=true -PqaAbi=x86_64 :app:assembleDebugAndroidTest
.\tools\test-preview-transfer-upgrade.ps1 -Serial $Serial -IncludeReader
.\gradlew.bat -PqaAbi=x86_64 :app:assembleDebugAndroidTest
```

The final build restores AndroidJUnitRunner. The probe seeds synthetic data in the old app and checks it across the upgrade. With `-IncludeReader`, the script saves a tagged article note and an Explore preference before seeding the transfer. After the upgrade it checks the paused data before and after exercising note search, export review, the reader and Explore. Omit the switch for the transfer-only check. Also test a live download on physical hardware through reconnection and completion.

## Live download after reconnect

Use a fresh API 36 x86_64 FolioQA emulator with airplane mode enabled, Wi-Fi and cellular data disabled, and the debug and standard Android test APKs installed. Put the pinned October 2026 Wikipedia climate archive at `build/climate.zim`. Run `./tools/test-live-reconnect.ps1 -Serial $Serial`. This opt-in check enables Wi-Fi temporarily and can download the full 12.1 MB archive.

The API 36 emulator passed with the debug build on 17 December 2026. After a cold restart offline, Downloads showed the seeded 2,000,000 bytes. Wi-Fi reconnection triggered automatic completion. With Wi-Fi disabled again, the installed 12,143,778-byte archive matched the pinned SHA-256, search returned 43 matches for greenhouse and the Greenhouse effect article rendered. This checks recovery from a seeded prefix without a validator. It does not measure network bytes saved or simulate an interruption during a live write. Physical hardware and signed release testing remain open.

For a process interruption during a real transfer, add `-Interrupt` on a fresh emulator. The script limits emulator network speed, waits for at least 1 MB of new data beyond the seed, force-stops Folio and disables Wi-Fi. It checks the partial file against the corresponding bytes of the fixture and verifies the same digest after restarting offline. It restores full emulator network speed before reconnecting. Budget for two full downloads if a mirror resends the prefix.

On 17 December 2026 the API 36 x86_64 debug run retained 4,286,332 verified bytes across the interruption and restart. After reconnection the installed archive passed its full SHA-256 check. The transfer directory was empty. With no active network, search found 43 matches and the Greenhouse effect article rendered. This proves content integrity across process death. It does not quantify HTTP range reuse.

## Changed download recovery

On a fresh offline FolioQA emulator with an empty queue, run `adb shell am instrument -w -e changedEdition yes -e class io.folio.reader.TransferRestartTest#changedEdition io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner`. The test seeds the prior version’s mismatch reason, cancels the first confirmation, then confirms a restart while another transfer holds the disk gate. It checks removal of the partial file and validator, retention of the URL, queue identifier and unmetered restriction, then cancels the offline job. This test uses a simulated failed ticket. The staging and desktop recovery tests separately exercise changed prefixes and replacement with a real climate archive.

For stale confirmations run that test with `-e checkpoint` set to each of `stale`, `change`, `restore`, `seed`, `unchanged`, `normal` in order. Force-stop Folio between runs. The change and restore pair replaces the partial file with different bytes of the same size and modification time. The seed and unchanged pair checks that the restart option survives a process restart when the file stays intact.

Android tickets and desktop conflict markers bind the restart action to file metadata and a SHA-256 digest sampling up to three 4 KiB regions. This is a stale-confirmation check. It can miss edits outside those regions when metadata is preserved. Full archive verification still runs before installation.

## Linked ZIM and paused import

Use a fresh English API 36 emulator with the debug app and instrumentation APKs installed and notification permission granted. Push a valid ZIM with random articles to /sdcard/Download/FolioGrantFixture.zim and have Android scan it. The tested Climate change by Wikipedia fixture had SHA-256 dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67.

```powershell
foreach ($phase in 'link','pause','copy') {
    adb -s $Serial shell am force-stop io.folio.reader
    $result = adb -s $Serial shell am instrument -w -e grantPhase $phase -e class io.folio.reader.LinkedImportTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    $result
    if ($result -notcontains 'OK (1 test)') { throw "Failed $phase" }
}
```

The first phase uses Android Files. The second pauses an import of the same URI before unlinking. The third checks the pause survived, releases the fixture grant, picks the file again in Android Files and checks the original ticket resumes with its filename and a renewed grant. After the copy it checks grant release and opens a random article. Compare the private copy and original file hashes. This does not test removable storage or third-party file providers.

For linked PDFs and EPUBs, repeat for both formats on a physical device. Link a file, save a note and reading position, then move it outside Folio. Open the unavailable document and choose Reconnect file on the reader error screen. Reject a different document of the same size and a copy already linked to another collection. Choose a renamed identical copy, restart offline and check the note, position and grant cleanup. Repeat with a pre-upgrade link, which requires the original URI once before it can move. New links read the entire file once for SHA-256 on an IO thread. Test latency on removable storage. On 17 December 2026 a fresh English Android 16 x86_64 emulator passed all three phases for both formats. Use a three-page PDF or two-chapter EPUB in Downloads named FolioGrantFixture, an identical MovedBook and a same-size WrongBook with one changed byte, all with the appropriate extension. Start with an empty library for each format. Run the following with $format set to pdf or epub.

```powershell
foreach ($phase in 'document','move','reopen') {
    adb -s $Serial shell am force-stop io.folio.reader
    adb -s $Serial shell am instrument -w -e grantPhase $phase -e format $format -e class io.folio.reader.LinkedImportTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
}
```

The test seeds a note and position through storage APIs, revokes the read grant, rejects the changed file, checks grant cleanup, reconnects via DocumentsUI and observes page or chapter two. A fresh process then checks stored data and opens the replacement with the document parser. Duplicate links and physical storage remain manual checks.

Legacy migration passed both formats on Android 16 x86_64 on 17 December 2026. Install the staged universal 0.36 preview (SHA-256 2C24A2B0AE09FEF85F0DD90931C1C57C156648E78E9D623DABE6035D3EEF0BC4), link only FolioGrantFixture through Downloads, then install the x86_64 debug build (76EA3AB897B4A00775929B033D0DCD98C003115121D12410C99DFFC7722AB524) in place with adb install -r and install its test APK. Run the loop above with 'legacy','move','reopen'. The legacy phase checks that the link has no fingerprint before opening it and that the first successful open adds one without changing the ID or grant. By default this seeds data after upgrade. For the stronger test, open FolioGrantFixture on its first page in 0.36, run `./tools/annotate-legacy-document.ps1 -Serial $Serial -Format $format` before installing the debug build, then add `-e annotated yes` to all three instrumentation invocations. The setup uses the old reader controls because its optimized APK lacks the Kotlin runtime expected by the debug instrumentation. Both formats passed the annotated variant on the same builds on 17 December 2026. The original bookmark and note text were present before migration, visible through the reader on page or chapter two after reconnecting, and persisted after force-stop. The earlier synthetic test encoded a placeholder title instead of the intended note text. Its checks established record continuity only. Let fingerprinting finish before moving an older document. Interrupted checks retry on the next successful open. A file moved before migration still needs its original URI.

For the separate moved-file test, use a fresh emulator with the same original, another copy named MovedBook.zim and the Gutenberg fixture (SHA-256 d7df6be6da500ea4f3bb3156d52fb8be7edd6860973c12d3c5a2b177c1884bd5) named WrongBook.zim in Downloads. Scan the three files before running the loop with phases 'link','reconnect'. The second phase revokes the original grant and checks wrong-file rejection, permission cleanup, archive identity and opening the replacement. This passed on Android 16 x86_64 on 17 December 2026. The replacement also rendered the illustrated main page after a cold restart.

On 17 December 2026, the API 36 x86_64 emulator passed all three phases with the climate fixture above. Android Files restored the same transfer ID after permission loss. Both the private copy and original returned the pinned SHA-256 from Android's sha256sum. This exercised the debug build after 0.35.

## Download controls across restarts

Use a fresh offline FolioQA emulator with the debug and test APKs installed, an empty queue and no downloaded catalog. On a fresh English API 36 test device, add `-TestNotifications` to verify that a restored queue leaves notification permission untouched until Enable is tapped. The test declines the prompt and checks the paused task. Run `./tools/verify-transfer-restart.ps1 -Serial $Serial`. Each phase starts in a separate process. The synthetic URL uses the reserved .invalid domain. The Explore phase opens a local catalog with two editions, checks that Full opens first with Resume available even though Mini is listed first, enables unmetered-only, resumes and pauses again. The next process checks the persisted restriction. The first pass verifies ordinary cancellation across restart. A second pass blocks validator cleanup with a nonempty directory, verifies its contents survive restart and taps Retry removal in Explore after clearing the test fixture and checks that the space estimate returns. The script leaves network settings alone.

For live network transitions on a disposable Android emulator, start with Wi-Fi and cellular data disabled. Run the instrumentation phases manually with `-e restartPhase` in the order seed, policy, resume, network, cancel, empty. Add `-e toggleData yes` for network. Force-stop the app between phases. This opt-in test waits for Downloads to report the offline state, temporarily enables cellular data, checks the unmetered restriction and disables cellular data again. It requires a metered cellular network. The queued URL is synthetic.

For the failure variant, grant the test app notification permission on a disposable emulator before starting. Use phases seed, failure, cancel and empty. The failure phase temporarily makes the app’s preferences directory read-only, then restores its mode in a finally block. It checks rollback of the network setting, resume and cancellation, opens Downloads, checks the unsaved restriction warning and taps Resume. The next process verifies unmetered-only persisted. Discard the emulator if interrupted.

## Metered queue verification

Use an empty disposable Android emulator with debug and test APKs installed. Allow notifications for this test app. In airplane mode with no active network run QueueNetworkTest with the offline phase. After the process exits, confirm both entries are present in queue.xml. Reconnect using a validated metered network with Wi-Fi off, then run the metered phase. This downloads about 1 MB from the public catalog. If the catalog retires either test edition, update the fixture URLs first.

```powershell
adb shell am instrument -w -e queuePhase offline -e class io.folio.reader.QueueNetworkTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb shell run-as io.folio.reader cat shared_prefs/queue.xml
# Reconnect the test device to the metered network before running the second phase.
adb shell am instrument -w -e queuePhase metered -e class io.folio.reader.QueueNetworkTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

Vulkan Docs must install while Leaflet Docs remains queued. The test pauses Leaflet, changes the network setting, resumes and verifies both titles in the library. The emulator test uses simulated cellular service and does not establish physical-device carrier behavior.

## Live catalog verification

On a disposable Android emulator with an empty Folio profile and both debug APKs installed, run the two phases below against the same device. The first phase uses the public Kiwix catalog. The second requires no active network and uses the saved listings. The commands assume a single connected test emulator.

```powershell
adb shell am instrument -w -e liveCatalog save -e class io.folio.reader.ExploreControlsTest#liveCatalog io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb shell am force-stop io.folio.reader
adb shell cmd connectivity airplane-mode enable
adb shell dumpsys connectivity | Select-String "Active default network"
adb shell am instrument -w -e liveCatalog restart -e class io.folio.reader.ExploreControlsTest#liveCatalog io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

Check that both phases report one passing test. If the live catalog changes, verify that the English Kotlin Docs and Bhutan listings still exist before interpreting a failure. The test leaves the catalog in the disposable profile for inspection.

## Artifacts

The optimized APKs in Previews/Android-0.37 are signed for testing. Folio-unsigned.aab is for the release pipeline. See [Android 0.37 checks](../releases/archive/0.37.md) and [Windows 0.36.3 checks](../releases/archive/0.36.md).

To build from a clean checkout, use a full JDK 21 and the checked-in wrapper. Set ANDROID_HOME to the Android SDK directory and install the same packages used by CI.

```powershell
& "$env:ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager.bat" "platforms;android-37.1" "build-tools;37.0.0" "ndk;28.2.13676358"
```

The wrapper checks the distribution SHA-256 on download. When upgrading Gradle, verify the wrapper JAR and replace distributionSha256Sum using the matching [Gradle checksums](https://gradle.org/release-checksums/). To test dependency resolution without a warm cache, set GRADLE_USER_HOME to a new, empty directory in a fresh shell before building. The Gradle tasks below run on Windows.

```powershell
.\gradlew.bat :app:lintRelease :app:testDebugUnitTest :shared:jvmTest :desktop:test
.\gradlew.bat :app:assemblePreview :app:bundleRelease :app:nativeInventory
```

An optional single-ABI test build uses `-PqaAbi=arm64-v8a :app:assemblePreview`. The flag only affects preview. For store distribution keep the ABI split in the bundle. Save the mapping from app/build/outputs/mapping/release with each internal release. Do not mix maps from different builds.

## Archive and Windows verification

Use PowerShell 7 and run `./tools/test-archives.ps1 -Fetch` to request the pinned Wikipedia and Estonian Gutenberg files and the live catalog fixture, then run the desktop suite. This keeps about 400 MB of ZIM fixtures in build. Without -Fetch it uses existing inputs. A rotated edition requires an intentional fixture and checksum update. The strict Windows run requires Edge. Ordinary test runs mark missing archive cases as skipped.

Run `./tools/desktop-notices.ps1` before archiving a desktop image. CI checks the extracted copy with `./tools/desktop-notices.ps1 -Image <path> -Verify`. The Notices folder sits beside the macOS app and inside the Linux and Windows images. Components.csv lists each JAR, its SHA-256, resolved build coordinate, original digest, POM digest and direct license declaration when available. The desktop build resolves POM metadata into desktop/build/reports/provenance. A missing POM can indicate an incomplete offline cache. ParentMetadata records the parent chain and hashes when a component has no direct declaration. The reviewParents list in desktop/build.gradle.kts pins the parent coordinates. A parent declaration is evidence about the build metadata only. Review redistributed native code and codecs independently. Graphics.csv records the native Skiko library, its checksum file and ICU data extracted by Compose. Verification compares these with the original runtime JAR. Filter EmbeddedNotices to zero to find components needing manual investigation. Notices.csv maps each copied file to its source and SHA-256. These checks verify file integrity only. Review native binaries, runtime dependencies and redistribution terms separately.

Run `./tools/verify-runtime.ps1` after building the desktop image. CI extracts the distribution archive before testing on Windows, macOS and Linux. The desktop CI artifact pairs Folio.tgz with Folio-media.json. Verify packageSHA256 before reviewing the report. It records the WebM fixture digest, decoded Opus and VP8 streams, registered decoder names, and the configuration and license strings returned by avcodec, avformat and avutil. Registration alone does not establish successful playback. For local builds, extract the package and run `./tools/verify-runtime.ps1 -Image <extracted-image> -Package <archive> -MediaReport <report.json>`.

The self-test exercises SQLite FTS5, FFmpeg, Zstandard, XZ, narration, PDF rendering and search, and an offline headless browser. It requires Edge on Windows or Chrome elsewhere and a system voice (eSpeak NG on Linux). It uses a fresh profile inside build and never reads a personal library.

After `:desktop:createDistributable` on Windows x64, run `./tools/package-windows.ps1` to collect dependency hashes, available notices, a runtime ZIP and checksum. Review licenses and source obligations before publication.

## Rehearse signing

Run `./tools/rehearse-signing.ps1` in PowerShell 7 with a clean build directory, JDK 21 and the Android SDK. It refuses existing production signing settings and an existing output bundle. It generates a disposable test certificate, runs the production Gradle path, checks the signed AAB and ELF alignment, and discards the temporary credentials and test bundle. Run `./tools/test-signature.ps1` for wrong-key and tampering regressions. The rehearsal cannot verify possession of the publisher’s upload key.

## Test on dedicated devices

1. Start a clean emulator and run tools/check-android.ps1 with its serial. Check the instrumentation log, release lint, signing and alignment results. Repeat on the minimum API and a current target. Use the optimized APK for manual checks.
2. With networking unavailable, open a built-in article, change font size, save a note and relaunch. Search in Saved. Verify History can be paused and cleared independently.
3. In Explore, switch languages, filter under 1 GB and compare editions. Start a download on unmetered Wi-Fi. Check notification behavior with and without permission. Pause, resume, interrupt the network, background the app, and verify a single collection after recovery. Test a second item queued behind the first.
4. Select a trusted local single-file ZIM twice. Exercise both a link and a copy. Reboot. Confirm reading, search, internal links and bookmarks. Remove the link and check the original is untouched. Remove the copy and check free storage. Try a truncated ZIM and duplicate imports.
5. Repeat on physical arm64 devices, including low storage, removable storage, 16 KB page size and a multi-gigabyte collection. Check screen rotation, large fonts, TalkBack traversal, long notes, deep navigation and long transfers under background restrictions. Record memory, frames and search latency. Do not extrapolate from a small emulator archive.
6. Verify the previous published build upgrades in place using the same production signing identity. Check the signed release bundle on internal distribution before promotion.

## Performance comparison

Use an isolated, warmed Android 16 emulator. Install the optimized Folio preview and the official Kiwix standalone 4.0.1 build, dismiss onboarding, and leave each on Library without imported archives. Run tools/compare-startup.ps1 with the emulator serial. This script alternates launch order across eight pairs. Each cold launch uses force-stop and am start -W. It records Android's TotalTime and the app process's TOTAL PSS snapshot after 1.8 seconds. The metric does not include all background services or prove that content is ready for interaction. The benchmark changes neither network settings nor compilation modes.

For matched search and article viewport checks and the larger, distinct ZIM stress runs, see [Android scale and timing](performance.md). Run tools/check-native.ps1 against the release App Bundle to verify 16 KB alignment of all 64-bit ELF load segments in addition to checking APK ZIP offsets.

## Reproducing the scale checks

Use a disposable emulator. The Android stress test creates 1,024 temporary symbolic links to one verified copy. It opens each with the production library implementation and stores the test metadata separately. The paths share file contents and the OS page cache. This exercises metadata, search scheduling and native resource lifetime. It cannot reproduce random reads across a large physical disk.

1. Put [Wikipedia Top mini 2026-09](https://lb.download.kiwix.org/zim/wikipedia/wikipedia_en_top_mini_2026-09.zim) in build/top.zim. The file tested was 296,858,160 bytes with SHA-256 9e75b5f03b4ff61864772d811bd9715c9cdc27a429229abb779aaa3cc3aa8e05. If the mirror rotates the file, use the same fixture from your local test cache. The desktop Wikipedia test skips its workload when this file is absent. Use --rerun-tasks after changing external fixtures.
2. Run :shared:jvmTest and :desktop:test. The JVM workload generates 50,000 logical collections and 2.5 million hits. The desktop suite uses a sparse 5 GiB offset fixture for random access and performs 200 lookups plus extractions on Wikipedia Top. The sparse test only checks addressing.
3. Install debug and debugAndroidTest, push the archive into Download and use Copy into Folio once. Run the commands below with your own emulator serial.

```powershell
adb -s emulator-5582 shell am instrument -w -e stress yes -e class io.folio.reader.LibraryStressTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5582 logcat -d -s FolioStress:I
```

The four descriptor readings are baseline, highest observed at batch boundaries, immediately after search and after test-only garbage collection and finalization. Use a physical device with a diverse library to check page faults, resident memory and long-session stability. Keep timing tests separate from concurrent builds.

## Real archive UI regression

Use a disposable emulator with the English Climate Change no-picture archive from October 2026. The fixture used for 0.7 had SHA-256 2a3f2aa5a4c6011f9f73e5b119546763fff099f2c3bb8a1787e750236f555ae5. Install debug and its instrumentation APK. Copy that ZIM into Folio, then run the following with your test serial. This writes test history. The test selects the archive, opens Glacier, jumps to Motion, searches for ice, advances to a second match and returns to the start. It assumes an English UI and that collection title. The snapshot test exercises storage without downloading anything.

```powershell
adb -s emulator-5582 shell am instrument -w -e climate yes -e class io.folio.reader.ArchiveExperienceTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

## Candidate verification

Use PowerShell 7 and JDK 21. The local test command `./tools/test-signature.ps1` creates and removes an isolated test fixture. It exercises an unsigned bundle, a valid signature, a mismatched upload certificate and an altered entry. It does not touch a release key.

For a production build, provision the four signing variables from README.md and set FOLIO_UPLOAD_SHA256 to an independently verified hex SHA-256 fingerprint of the **upload** certificate. Run `./tools/build-production.ps1`. It runs the host tests and lint, creates a minimized App Bundle, verifies signatures for each payload, checks the upload certificate and examines native segment alignment. Do not substitute the fingerprint of a Play app-signing certificate or the local preview key. No upload occurs.

Android generates **Privacy & licenses → Library versions** from the resolved runtime of each build variant. It lists unique external modules before shrinking. Multiple artifacts can share one module version. The release check compares the packaged list against `gradle/android-runtime.tsv` and checks all seven packaged notice files byte for byte against the source checkout. Run `./tools/verify-android-notices.ps1 -Package <apk-or-aab>` independently or through `verify-inventory.ps1`. Run `./tools/test-android-notices.ps1 -Package <preview-apk>` to exercise altered and missing notices, substituted versions and omitted modules. Packages built before this check lack the list. Keep previous previews intact for upgrade testing.

These checks establish packaging integrity. Review the actual terms, attribution, transitive native components and corresponding source separately before distribution.

Set `ANDROID_HOME` to the SDK containing the NDK pinned in `app/build.gradle.kts`. After package verification, `verify-inventory.ps1` runs the NDK's `llvm-readelf` against the hash-matched stripped files. CI archives `app/build/reports/linkage-inventory.tsv`. The phone-only check writes `linkage-arm64-inventory.tsv`. Each row records the ABI, binary hash, contributing artifact, Android API and NDK build from the binary, and direct ELF dependencies. Review additions to the system library list against the minimum supported Android API. Run `./tools/test-native-linkage.ps1` to verify rejection of missing dependencies and changed files.

The local 0.36 rebuild contained five NDK revisions across 28 binaries. In particular, `org.kiwix:libkiwix:2.7.0` supplied the following components on each of four ABIs.

| Component | Embedded NDK | Build | API |
| --- | --- | --- | --- |
| libkiwix.so and libzim.so | r23c | 8568313 | 24 |
| Both JNI wrappers | r27d | 13750724 | 24 |
| libc++_shared.so | r27-beta1 | 11883388 | 21 |

Retain the inventories alongside the exact candidate. Obtain matching source revisions, patches, static dependency lists and build instructions for these components from the artifact producer before publication. The AAR version alone cannot identify those revisions. The ELF check follows declared dependencies within each ABI and compares required imports against reachable exports and the NDK public system stubs for the minimum API. It checks symbol case and versions, counts optional weak imports separately, and excludes runtime lookups such as `dlsym`. This cannot prove calling conventions or device-specific loader behavior.

### Optimized offline reader on Android 8

On a fresh English FolioQA Pixel 5 emulator, run `./tools/test-optimized-preview.ps1 -Serial emulator-5586`. It checks the installed APK hash and verifies that the emulator has no default network. On API 26 it uses the Wi-Fi Settings switch because `svc wifi disable` can exit 137 with Wi-Fi still connected. Push the indexed climate fixture identified below to `/sdcard/Download/FolioClimate.zim`. Choose **Add ZIM, PDF or EPUB**, select the file in Downloads and choose **Copy into Folio**. Confirm 17,008 articles.

Run `./tools/test-preview-reader.ps1 -Serial emulator-5586`. It searches for “greenhouse”, checks 43 matches, opens Greenhouse Effect, jumps to the start, restarts the app, scrolls partway and restarts again. It checks both restored percentages, allowing one percentage point for rounding.

The API 26 x86 emulator reproduced 100% at the top of a scrollable article before the fix. The optimized preview rebuild SHA-256 `80bdbebfb400510e2e09e3f66123f21b4e2a8eea9965935930ac935f975ee03e` restored 27% across an in-place install and passed the automated restart checks at 0% and 23%. This local test build uses the preview signing identity. The previously staged 0.36 package predates this fix.

### Reading position across layout changes

On a disposable API 36 Pixel 5 emulator with the debug and instrumentation APKs installed, stage the same indexed climate fixture before starting the app. Set `ANDROID_SERIAL` to the test emulator.

```sh
adb push build/climate.zim /data/local/tmp/climate.zim
adb shell run-as io.folio.reader mkdir -p files/archives
adb shell run-as io.folio.reader cp /data/local/tmp/climate.zim files/archives/climate.zim
adb shell am instrument -w -e climate yes -e class io.folio.reader.ArchiveExperienceTest#climateReflow io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

The test compares the Glacier article midpoint at 100% text, 130% text, landscape and portrait. Before correction, progress moved from 50% to 46% on rotation. Two repeated Android 16 x86_64 runs held 50% across all four states. The test allows one percentage point of rounding. Check visible text separately where images and tables change the layout unevenly.

To test restoration across processes, run the same instrumentation command with `-e resumePhase save` before the runner name. Run `adb shell am force-stop io.folio.reader`, then repeat with `-e resumePhase restore`. Check for one passing test in each phase. The save phase exits the article in landscape at 130% text. The restore phase opens it in portrait at 100% text. Two Android 16 x86_64 runs restored 50% from a saved midpoint after scaling the pixel offset to the current scroll range. Existing pixel-only entries retain their old offset until the next save. `PositionPrivacyTest` covers migration, tracking revocation and deletion of stored scroll ranges.

### Minimum Android native runtime

On the local 0.36 rebuild, 5,538 required imports resolved across 28 libraries, with 28 weak imports counted separately. Counts are per binary across all ABIs. The debug app passed both tests below on an API 26 x86 Google APIs emulator. This leaves physical ARM and release-mode testing open.

Install matching debug and instrumentation APKs on a disposable device. Use the indexed climate ZIM with SHA-256 `dbcc313b4dd30cf7abbb1e6481c493d82937262158ea97624ca879a0bcf98b67`. Set `ANDROID_SERIAL` to the test device, then run

```sh
adb push build/climate.zim /data/local/tmp/native-climate.zim
adb shell run-as io.folio.reader cp /data/local/tmp/native-climate.zim cache/native-climate.zim
adb shell am instrument -w -e nativeClimate yes -e class io.folio.reader.NativeRuntimeTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```

Require both tests to execute. One loads the graphics library and checks a Zstandard round trip. The other describes the archive, searches its index for “greenhouse” through the native reader and reads HTML at the first result. The routine CI emulator runs only the fixture-free compression and graphics check.

The standalone `:app:releaseInventory` task produces app/build/reports/release-inventory.tsv with coordinates and hashes of external runtime artifacts. The `:app:nativeInventory` task builds the release bundle and both inventories. It records the component and SHA-256 of each packaged native library before and after packaging in app/build/reports/native-inventory.tsv. Run `./tools/verify-inventory.ps1` before cleaning build outputs. It checks the dependency against the merged library and the package against the symbol-stripping output. Pass `-Package` to check a preview APK and add `-Arm64Only` for the phone build. Android Gradle plugin changes may require updating intermediate paths. CI and packaging compare all external Android runtime artifacts against `gradle/android-runtime.tsv`. For an intentional dependency upgrade, inspect the coordinate and hash changes, check the source and notices, and commit the reviewed baseline alongside the upgrade. The baseline detects changes after resolution. It does not cover Gradle plugins or build-time dependencies. These checks do not establish upstream build flags or distribution rights. Review the source and notices of each bundled native dependency, especially libkiwix. The project source ZIP excludes credentials and caches. It is a review snapshot and does not include upstream source trees or grant a project license.

For device regression, use the dedicated emulator script in README.md. Repeat at the minimum API, at large text with night mode, and on physical ARM64 devices with representative storage. For upgrades, save an article with a note in the previous build, install the new APK with the same signing certificate using adb install -r, then confirm Saved, the note and the resume card. Repeat on the actual distribution track with its signing identity before rollout. Device tests and real archive fixtures are separate from the production signing gate.

## Publication

Use the four signing environment variables described in README.md. Keep production keys outside the repository. Verify release signing, package name and version code. Review the dependency notices, license and corresponding source obligations for the actual build. Review PRIVACY.md against deployed services and add the publisher identity and contact before posting it. No distribution upload is automated here.

## 0.8 gallery and library QA

On a disposable Android emulator install the debug and debugAndroidTest APKs. In Explore download the English Wikipedia 100 full archive from November 2026. Run the following with the emulator serial. This changes test history. The large-library case temporarily substitutes in-memory collection metadata and restores the original list afterward.

```powershell
adb -s $serial shell am instrument -w -e images yes -e metadata yes -e class io.folio.reader.ArchiveExperienceTest#londonGallery,io.folio.reader.ArchiveExperienceTest#largeLibraryNavigation,io.folio.reader.ArchiveExperienceTest#snapshotKeepsEditionCapabilities io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
```
