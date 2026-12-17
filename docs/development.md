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
./tools/sign-android.ps1 -Backup E:\Folio-release.p12
```

Use your own offline drive path. Enter a unique, strong backup password in the keytool prompt, save it separately in a password manager and compare the backup fingerprint with the release notes. Never commit or upload the backup. The working password uses Windows DPAPI for the current account under %LOCALAPPDATA%\FolioSigning. Copying that folder alone is insufficient for disaster recovery. The Initialize switch is only for a new app identity. Never generate a replacement key for updates.
