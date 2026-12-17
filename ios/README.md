# Folio on iOS

This experimental host needs an Apple Silicon Mac, Xcode with an iOS simulator runtime, JDK 21 and the Android SDK for the multi-project Gradle configuration. From the project root, run `bash ios/simulator.sh`. Set `FOLIO_SIMULATOR_UDID` to a booted simulator identifier to install and launch it. The script uses ad hoc simulator signing. It creates no production credentials. Run `./gradlew -PfolioIos=true :shared:linkDebugFrameworkIosArm64` to build the device framework separately.

The host uses the shared Folio library, guide reader, search, notes and saved items. The plus button imports selectable PDF text via PDFKit. It stores one protected JSON file per document in Application Support. Reimporting an identical PDF preserves page identities using the SHA-256 of the original bytes. No file grant or original PDF is retained. The import limit is 32 MB, 500 pages, 65,536 UTF-16 units per page and two million units total. This early implementation loads imported text into memory. It lacks PDF layout, OCR, images, ZIM, EPUB, downloads and production distribution support.

## Validation

On 17 December 2026 Windows compiled shared and iOS Kotlin metadata with `gradlew.bat -PfolioIos=true :shared:compileCommonMainKotlinMetadata :shared:compileIosMainKotlinMetadata`. The manual Folio CI workflow also has an Apple Silicon simulator linking job. It has not been run. Run `gradlew.bat :desktop:test --tests PortableReaderTest` for the shared reader, search, identity and storage failure tests. These checks do not compile Swift or run the iOS framework.

On a Mac, verify native linking, boot the simulator, import a selectable PDF from Files, search for a phrase from a later page, bookmark it and save a note. Relaunch offline, reopen from Saved, and check that the page and note are intact. Check denied access, image-only PDFs, locked PDFs and the text limits. Verify that deleting imported text leaves the source untouched. Check VoiceOver, Dynamic Type, rotation, memory and background persistence on hardware before distribution.
