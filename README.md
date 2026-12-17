<p align="center">
  <img src="brand/feature.png" alt="Folio — a sunrise over a forest lake, with the open-book emblem" width="100%">
</p>

<h1 align="center">A library for the places Wi-Fi doesn’t reach.</h1>

<p align="center">Keep encyclopedias, field guides and books on your device.<br>Search them together, follow references and take notes offline.</p>

<p align="center">
  <a href="https://github.com/ciaranwhiteside/Folio/releases/tag/v0.1.0-preview"><strong>Download 0.1 Preview</strong></a> &nbsp; · &nbsp;
  <a href="docs/guide.md#try-it">Reader guide</a> &nbsp; · &nbsp;
  <a href="docs/privacy.md">Privacy</a> &nbsp; · &nbsp;
  <a href="docs/roadmap.md">Roadmap</a>
</p>

---

<img align="right" src="brand/library.png" width="230" alt="Folio’s Android library with illustrated collections and a featured forest article">

## Your first five minutes

**Open the forest.** Start with *Forests in the clouds*. It’s built in, so you can try the reader before downloading anything.

**Choose a collection.** In Explore, pick a language and a category. Try **Books & literature** or **Science simulations**. Use **Start here** to remember your favourite. The online and saved catalogs each keep their own choice.

**Try airplane mode.** Once a collection finishes downloading, disconnect and search for a subject. Open an article, follow a link and return to the passage that caught your eye.

**Keep the good bits.** Save a quotation, add a note with a tag like `#fieldwork`, then find it again in Saved. Turn the material into a reading guide or export references for your research.

<br clear="right">

## Get Folio

| Device | Download | Getting started |
| --- | --- | --- |
| Most Android phones | [ARM64 APK](https://github.com/ciaranwhiteside/Folio/releases/download/v0.1.0-preview/Folio-0.1-preview-android-arm64.apk) | Android 8 or later. Install one APK. |
| Other Android devices | [Universal APK](https://github.com/ciaranwhiteside/Folio/releases/download/v0.1.0-preview/Folio-0.1-preview-android-universal.apk) | Choose this if you’re unsure of your processor. |
| Windows x64 | [Portable ZIP](https://github.com/ciaranwhiteside/Folio/releases/download/v0.1.0-preview/Folio-0.1-preview-windows-x64.zip) | Extract the entire ZIP and open `Folio/Folio.exe`. The runtime is included. |

**Private preview.** Sign in to GitHub with repository access to download. Android builds use a development certificate. The Windows build is unsigned. Back up important notes before testing. [Release notes and checksums](https://github.com/ciaranwhiteside/Folio/releases/tag/v0.1.0-preview)

## Inside the library

| | |
| --- | --- |
| <img src="brand/topics/topic_wikipedia.svg" width="70" alt=""> | **Search across collections** · Find articles in ZIM archives and passages in PDFs and EPUBs. Search coverage depends on the indexes available in each archive. |
| <img src="brand/topics/topic_gutenberg.svg" width="70" alt=""> | **Read at your pace** · Adjust the paper and type, follow citations, inspect images and pick up where you left off. |
| <img src="brand/topics/topic_wikivoyage.svg" width="70" alt=""> | **Pack for a trip** · Filter by available space, save the catalog and resume interrupted downloads. Android also supports GPS positioning in downloaded map regions. |
| <img src="brand/topics/topic_library.svg" width="70" alt=""> | **Bring your own library** · Import local files with **+**. See [format compatibility](docs/compatibility.md) before relying on interactive or media-heavy collections. |

## Build from source

Use JDK 21 with jpackage and Android SDK platform 37.1. Set `ANDROID_HOME` or configure `local.properties`.

```sh
./gradlew :desktop:run
./gradlew :app:assemblePreview
```

On Windows use `.\gradlew.bat`. See the [build guide](docs/development.md#build), [Android release checks](docs/android/release.md) and [performance measurements](docs/android/performance.md). Android and Windows are the preview targets. iOS is experimental.

## About Folio

Folio is an independent reader built with Kotlin Multiplatform and Compose. It uses [Kiwix](https://kiwix.org/) infrastructure and libraries for archive access. Publisher collections are downloaded separately and retain their own terms.

[Documentation](docs/README.md) · [Field Atlas brand kit](brand/README.md) · [Report a problem](https://github.com/ciaranwhiteside/Folio/issues/new) · [Release boundaries](docs/development.md#release-boundaries)
