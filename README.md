<p align="center">
  <a href="https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1"><img src="brand/showcase.png" width="100%" alt="Folio — Your library, anywhere. The Windows library alongside Whale song on Android."></a>
</p>

<h1 align="center"><a href="https://ciaranwhiteside.github.io/Folio/">Folio</a></h1>

<p align="center">
  <strong>Read ZIM archives, PDFs and EPUBs offline. Search them together. Keep the passages that matter.</strong>
</p>

<p align="center">
  <a href="https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1"><strong>Get Folio 0.2 Beta 1</strong></a> &nbsp; · &nbsp;
  <a href="#android">Android</a> &nbsp; · &nbsp;
  <a href="#windows">Windows</a> &nbsp; · &nbsp;
  <a href="docs/guide.md">Reader guide</a> &nbsp; · &nbsp;
  <a href="docs/privacy.md">Privacy</a>
</p>

## One search, from the stars to the sea

Turn on airplane mode and type **night** into a fresh library. You’ll find *The Milky Way* and *Moonlight*, alongside *The midnight migration*, about the creatures that rise through the ocean at sunset.

Folio comes with **four illustrated guides and twelve articles**. Open a guide to browse its contents, or search across the whole shelf. Add your own files when you’re ready.

<a href="brand/screenshots/windows-library.png"><img src="brand/screenshots/windows-library.png" width="100%" alt="Folio on Windows with The Night Sky, Wild Earth, Ocean Life and Ancient Worlds in a two-column library"></a>

<p align="center"><sub>Windows · The built-in library. Select any screenshot to see it at full size.</sub></p>

## Android

<p align="center">
  <a href="brand/screenshots/android-explore.png"><img src="brand/screenshots/android-explore.png" width="31%" alt="Explore Wikipedia editions with filters for size, images, storage and full-text search"></a>&nbsp;
  <a href="brand/screenshots/android-search.png"><img src="brand/screenshots/android-search.png" width="31%" alt="A search for night finds three articles across Ocean Life and The Night Sky"></a>&nbsp;
  <a href="brand/screenshots/android-reader.png"><img src="brand/screenshots/android-reader.png" width="31%" alt="Whale song in the Android reader with an illustrated ocean header and controls for type, notes and bookmarks"></a>
</p>

| Choose what fits | Search across sources | Read at your pace |
| --- | --- | --- |
| Compare editions before downloading. See how many have images, include an index or fit the space left on your phone. | Follow a highlighted passage or narrow the results to one collection. The source stays visible as you search. | Open [Ocean Life](brand/screenshots/android-collection.png), change the type and paper, then bookmark a page or add a note. |

**Heading off the grid?** Save the catalog to browse it offline. Download the collections you want while connected. If a transfer breaks, Folio can check the saved bytes and resume from a compatible mirror.

## Windows

Keep several articles open in the sidebar while you read. Press <kbd>Ctrl</kbd> + <kbd>K</kbd> to search, <kbd>Ctrl</kbd> + <kbd>O</kbd> to open files, or <kbd>F11</kbd> to hide the controls and focus on the page.

<a href="brand/screenshots/windows-reader.png"><img src="brand/screenshots/windows-reader.png" width="100%" alt="The Milky Way in Folio’s dark Windows reader, with a moonlit panorama and a reading tab in the sidebar"></a>

### From a passage to a reading list

1. **Compare sources.** Choose **Compare passages** in search results, select excerpts and trace each one back to its collection.
2. **Keep the context.** Save a quotation with a note. Add a tag like `#fieldwork` to find it again.
3. **Take your work with you.** Make an EPUB reading guide or export references as RIS or BibTeX.

[Compare offline sources](docs/guide.md#compare-offline-sources) · [Create a research brief](docs/guide.md#create-a-research-brief) · [Make an EPUB reading guide](docs/guide.md#make-an-epub-reading-guide)

## Download 0.2 Beta 1

| Device | Download | Getting started |
| --- | --- | --- |
| Most Android phones | [ARM64 APK](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-arm64.apk) | Android 8 or later. Install one APK. |
| Other Android devices | [Universal APK](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-universal.apk) | Choose this if you’re unsure of your processor. |
| Windows x64 | [Portable ZIP](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-windows-x64.zip) | Extract everything and open `Folio/Folio.exe`. The runtime is included. |

**Public beta.** Android users can install the beta over the public 0.1 Preview. Back up your notes first. If you installed a private Android build, export your data before uninstalling it. Windows is unsigned. [Checksums and release notes](https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1) · [Format compatibility](docs/compatibility.md)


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
