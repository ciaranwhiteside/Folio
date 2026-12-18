# Folio

**Read Wikipedia offline alongside your books and PDFs.** Folio is a free, open-source reader for Android and Windows. Download a collection while you’re connected, then search across your library, follow article links and take notes in airplane mode.

[Website](https://ciaranwhiteside.github.io/Folio/) · [Reader guide](docs/guide.md) · [Supported formats](docs/compatibility.md) · [Privacy](docs/privacy.md)

## Get Folio 0.2 Beta 1

**Android 8 or later** · [Download ARM64 APK · 26.6 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-arm64.apk) for most phones, or [Universal APK · 93.7 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-universal.apk) if you’re unsure. Open one APK to install.

**Windows x64** · [Download portable ZIP · 186.5 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-windows-x64.zip). This beta is unsigned. Extract the whole folder and open **Folio/Folio.exe**. Java is included.

[Release notes and upgrade instructions](https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1) · [SHA-256 checksums](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/SHA256SUMS.txt)

<p align="center">
  <a href="https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1"><img src="brand/showcase.png" width="100%" alt="Folio — Your library, anywhere. The Windows library alongside Whale song on Android."></a>
</p>

## Build your offline library

1. **Choose a collection.** Open **Explore** and search for Wikipedia. Compare languages, download sizes, pictures and full-text indexes. Download your edition while online. Saving the catalog alone only saves the listings.
2. **Add your own files.** Tap **+** on Android or press <kbd>Ctrl</kbd> + <kbd>O</kbd> on Windows. Folio opens PDFs, EPUB ebooks and ZIM archives. A ZIM stores a collection of linked web pages in one file.
3. **Search and read offline.** Look across your library or narrow results to one source. Full-text coverage depends on the collection. Bookmark a page or save a passage with a note.

## Android

<p align="center">
  <a href="brand/screenshots/android-explore.png"><img src="brand/screenshots/android-explore.png" width="31%" alt="Explore Wikipedia editions with filters for size, images, storage and full-text search"></a>&nbsp;
  <a href="brand/screenshots/android-search.png"><img src="brand/screenshots/android-search.png" width="31%" alt="A search for night finds three articles across Ocean Life and The Night Sky"></a>&nbsp;
  <a href="brand/screenshots/android-reader.png"><img src="brand/screenshots/android-reader.png" width="31%" alt="Whale song in the Android reader with an illustrated ocean header and controls for type, notes and bookmarks"></a>
</p>

*From left to right, choose a Wikipedia edition, search across collections and read an article. Select a screenshot to enlarge it.*

**Try it without a download.** Four sample guides come with Folio. Search for **night** to find articles about the Milky Way and ocean life. Wikipedia and other publisher collections are separate downloads.

## Windows

Keep several articles open in the sidebar while you read. Press <kbd>Ctrl</kbd> + <kbd>K</kbd> to search, <kbd>Ctrl</kbd> + <kbd>O</kbd> to open files, or <kbd>F11</kbd> to hide the controls and focus on the page.

<a href="brand/screenshots/windows-reader.png"><img src="brand/screenshots/windows-reader.png" width="100%" alt="The Milky Way in Folio’s dark Windows reader, with a moonlit panorama and a reading tab in the sidebar"></a>

### From a passage to a reading list

1. **Compare sources.** Choose **Compare passages** in search results, select excerpts and trace each one back to its collection.
2. **Keep the context.** Save a quotation with a note. Add a tag like `#fieldwork` to find it again.
3. **Take your work with you.** Make an EPUB reading guide or export references as RIS or BibTeX.

[Compare offline sources](docs/guide.md#compare-offline-sources) · [Create a research brief](docs/guide.md#create-a-research-brief) · [Make an EPUB reading guide](docs/guide.md#make-an-epub-reading-guide)

## Build from source

Use JDK 21 with jpackage and Android SDK platform 37.1. Set `ANDROID_HOME` or configure `local.properties`.

```sh
./gradlew :desktop:run
./gradlew :app:assemblePreview
```

On Windows use `.\gradlew.bat`. See the [build guide](docs/development.md#build), [Android release checks](docs/android/release.md) and [performance measurements](docs/android/performance.md). Android and Windows are the beta targets. iOS is experimental.

## About Folio

Folio is an independent reader built with Kotlin Multiplatform and Compose. It uses [Kiwix](https://kiwix.org/) infrastructure and libraries for archive access. Publisher collections are downloaded separately and retain their own terms.

[Documentation](docs/README.md) · [Field Atlas brand kit](brand/README.md) · [Report a problem](https://github.com/ciaranwhiteside/Folio/issues/new) · [Release boundaries](docs/development.md#release-boundaries)

## License and credits

Folio’s original code is licensed under [GNU GPLv3](LICENSE). See [credits, component inventories and corresponding source links](docs/credits/README.md) for Kiwix, openZIM, FFmpeg and the other projects behind Folio.
