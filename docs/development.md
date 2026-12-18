# Developing Folio

A Kotlin and Compose Multiplatform offline reader. Android is the primary target. The Windows build uses the same library, bookmarks, history, settings and built-in field guides.

## Build

Use a full JDK 21 with jpackage, Android SDK platform 37.1 and an Android SDK path in ANDROID_HOME or local.properties. From PowerShell run

```powershell
.\gradlew.bat :shared:jvmTest :desktop:test :app:testDebugUnitTest :app:lintRelease
.\gradlew.bat :app:assemblePreview :app:nativeInventory
.\gradlew.bat :desktop:run
.\gradlew.bat :desktop:createDistributable
```

The optimized preview is debug-signed for local testing. It supports Android 8 or newer. The Android build output is app/build/outputs/apk/preview/app-preview.apk. The desktop app image under desktop/build/compose/binaries/main/app/Folio includes its runtime. Keep the whole directory together.

## Implementation

- **desktop:renderCovers** regenerates the checked-in Android PNG covers from shared drawing code. Run it after editing Landscape.kt. Android reads the precomputed covers on the library screen, while the full reader can still draw the responsive artwork.
- **shared** owns the Compose UI, generated vector landscapes, original guide text, navigation and persistence format.
- **app** provides a native recycled Android library shelf and integrates Android document selection, private storage, Kiwix OPDS catalog queries, title suggestions and indexed full-text search via libkiwix and libzim. A restricted WebView resolves local resources inside the archive. External navigation and direct file access are disabled. The optional interactive view runs archive scripts. Large resources and interactive archives may still have limitations.
- **archive** reads version 5.0 and 6 ZIMs from a seekable stream on both platforms. This path supports legacy 5.0 and 6.0 article and resource namespaces and modern content paths. XZ decoding has a 65 MiB memory limit per stream. Folio reads uncompressed, XZ and Zstandard data with bounded reads and individual resources up to 8 MB.
- **benchmark** is an independent test driver. It is excluded from the reader APK. See [reader comparison and scale tests](android/performance.md).
- **desktop** uses this read-only parser and a Compose reader with Jsoup article extraction. It keeps file references in Java Preferences and reading state in the user's .folio folder.

Use trusted archives. Folio verifies the embedded ZIM checksum of downloaded or copied archives and uses SHA-256 for copy deduplication. Linked files skip the full checksum pass and are identified separately. Neither proves publisher identity. Reading activity stays local. Catalog queries and downloads contact Kiwix and its mirrors.

## Verification

### Native layout review

On Windows, set `$env:FOLIO_NATIVE_REVIEW = '1'` in PowerShell and run `.\gradlew.bat :desktop:test --tests NativeReviewCapture --rerun`. Check `desktop/build/native` for the light 1180 × 780 and dark 660 × 780 captures. The compact layout uses 135% text. These are offscreen Compose renders with sample data. Test window chrome and system dialogs separately.

On a disposable Android emulator with both debug APKs installed, run `adb -s $Serial shell am instrument -w -e review true -e class io.folio.reader.NativeReviewCapture io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner`. The test navigates the installed library and writes screenshots to the app cache. Use a clean test library because captures can include private content. List the images with `adb -s $Serial shell run-as io.folio.reader ls cache`. Check at 320 dp wide with 130% text as well as the default display size.

### Functional checks

On a fresh disposable Android emulator with both debug APKs installed, run `./tools/verify-android-guide.ps1 -Serial $Serial` to save an EPUB through DocumentsUI and verify the resulting file for privacy and conformance.

Run `./gradlew :desktop:validateEpub` to generate and check three EPUB fixtures with EPUBCheck 5.4.0. The task fails on warnings or errors. It covers Unicode and escaped markup, a 20,000-entry book and a filtered export from the review screen. The validator runs separately from the shipped application.

Run `./tools/check-android.ps1 -Serial emulator-5582` on a dedicated test emulator, replacing the serial as needed. This installs debug and optimized test builds, runs an Android UI test, checks preview signing and ZIP alignment, then collects five startup timings and a memory snapshot. The script assumes Android build tools 37.0.0. It changes app history on the selected emulator. No physical device is targeted.

For the optional desktop archive integration test, place the English Wikipedia climate-change mini ZIM at build/climate.zim before running :desktop:test --rerun-tasks. The test checks metadata, path search and decompression. The sample archive is excluded from version control.

On an Android emulator, import that same archive, search for climate, save Climate Action, follow the climate change link, restart the app and check Saved. Search Explore for Markdown Docs, download it and open the main page. Try a duplicate file and verify the original library entry remains usable.

## Release boundaries

Release builds are unsigned by default. To sign, provide FOLIO_KEYSTORE (absolute path), FOLIO_STORE_PASSWORD, FOLIO_KEY_ALIAS and FOLIO_KEY_PASSWORD in the build environment. Keep credentials out of version control. The preview uses a development key and is unsuitable for store upload. The release bundle is generated under app/build/outputs/bundle/release.

For a production candidate use the [verified signing workflow](android/release.md). Before public distribution, verify signing and update compatibility, Android vitals and accessibility on physical devices, long transfers under background quotas, native ABI support, and third-party license and source distribution requirements. No Kiwix app source or publisher archives are bundled. The Android build depends on [libkiwix](https://github.com/kiwix/java-libkiwix), which includes native libraries. Content downloaded separately retains the terms of its respective publishers.

### Signing public Android packages on Windows

The Gradle preview task produces internal builds. Public APKs use a separate Folio key. On the signing machine, run PowerShell 7.4 or newer with JDK tools available. Verify input checksums and package contents before signing. Use a new output directory.

```powershell
./tools/sign-android.ps1 -InputDirectory ./build/approved -OutputDirectory ./build/signed
./tools/backup-android.ps1
```

For backup, use PowerShell 7.5+ on the signing machine. Generate a new password of at least 24 characters in your password manager. The local prompt masks input. The script decrypts the working key in memory, checks its public certificate against the published fingerprint and encrypts an independent PKCS#12 backup. It reloads the file and verifies a test signature.

After “Recovery verified”, attach %LOCALAPPDATA%\FolioSigning\Folio-Android-backup.p12 to the password entry. Confirm that the attachment can be downloaded and opened on a recovery device before removing the staged backup. Keep release.p12 and password.dpapi in place. The working password is tied to your Windows account. Never send or commit any of these files.

To recover on a trusted machine, download the backup and run `keytool -list -v -keystore Folio-Android-backup.p12`. Enter the password at the prompt. Check the SHA-256 fingerprint against the release notes and record the displayed key alias, which may differ from the working alias. Use the recovered file, that alias and its password for both Gradle signing password fields. Verify the APK certificate before publishing an update. Never initialize a replacement identity.

### Local Windows signing

Use PowerShell 7 on Windows with a verified, unsigned package. For example, from the repository root:

```powershell
./tools/sign-windows-local.ps1 -Package ./Previews/v0.1.0-preview/Folio-0.1-preview-windows-x64.zip -ExpectedSHA256 7240CBBF5C575C38D7F8AC79F67E3FBBE4E493A053F9062C2EC2EBE881615704 -Destination ./Previews/local-windows-test
```

Choose a fresh destination. The tool creates or reuses a one-year non-exportable test certificate in the current user’s personal store, signs the launcher, verifies the SHA-256 image digest and signature, and writes Folio-local-test.zip. This does not establish publisher trust. Do not install this certificate as a trusted root or publish the test ZIP.

### Preview redistribution

Run `./tools/preview-sources.ps1` on Windows with curl and tar. It checks the source downloads against [the pinned manifest](credits/Sources.csv) and writes the companion ZIP under build. Recheck the pins, notices, binary metadata and source availability for each release. The preview manifest is specific to version code 48.
