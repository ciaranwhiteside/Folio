# Folio

**Folio is a free, open-source offline library for Android and Windows.** Open your own books and PDFs, or download collections of web pages while you’re online. Search across them, listen to an article and save passages with your notes, even in airplane mode.

<p align="center">
  <a href="brand/screenshots/windows-hubble.png"><img src="brand/screenshots/windows-hubble.png" width="66%" alt="NASA’s Hubble Focus PDF open on Windows"></a>
  <a href="brand/screenshots/android-thimphu.png"><img src="brand/screenshots/android-thimphu.png" width="23%" alt="Thimphu Dzongkhag selected on an offline map of Bhutan on Android"></a>
</p>

*[Hubble Focus on Windows](brand/screenshots/windows-hubble.png) and [Bhutan on Android](brand/screenshots/android-thimphu.png). Map © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). [Screenshot sources](brand/screenshots/README.md).*

## Get Folio 0.2 Beta 1

**Android 8 or later** · Back up your notes before upgrading. If you used a private build, export and verify your data before uninstalling. Uninstalling deletes local data.

- [Android ARM64 APK · 26.6 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-arm64.apk) for most devices
- [Android Universal APK · 93.7 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-universal.apk) if you’re unsure

**Windows x64** · This beta is unsigned.

- [Windows portable ZIP · 186.5 MB](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/Folio-0.2.0-beta.1-windows-x64.zip) with Java included

Open one APK to install on Android. On Windows, extract the entire ZIP and open **Folio/Folio.exe**.

[Release notes and upgrade instructions](https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.1) · [SHA-256 checksums](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.1/SHA256SUMS.txt)

## Build your offline library

[Website](https://ciaranwhiteside.github.io/Folio/) · [Reader guide](docs/guide.md) · [Supported formats](docs/compatibility.md) · [Privacy](docs/privacy.md)

1. **Choose a collection.** In **Explore**, look for classic books from Project Gutenberg, travel guides from Wikivoyage or a Wikipedia edition in your language. Compare languages, download sizes, pictures and full-text indexes. Download your edition while online. Saving the catalog stores only the listings.
2. **Add your own files.** Tap **+** on Android or press <kbd>Ctrl</kbd> + <kbd>O</kbd> on Windows. Folio opens PDFs, EPUB ebooks and ZIM archives. A ZIM stores a collection of linked web pages in one file.
3. **Search and read offline.** Look across your library or narrow results to one source. Full-text coverage depends on the collection. Bookmark a page or save a passage with a note.

## More ways to use Folio

- **On a trip** · Read a downloaded guide. On Android, search supported offline maps, save pins and locate yourself with GPS.
- **While studying** · [Compare passages](docs/guide.md#compare-offline-sources), tag quotes and [build an EPUB reading guide](docs/guide.md#make-an-epub-reading-guide). Export references as RIS or BibTeX.
- **Hands-free** · Listen with an installed voice or play audio and video from [compatible collections](docs/compatibility.md).
- **With a group** · [Share a supported archive](docs/guide.md#share-a-collection-nearby) over a trusted local network. Readers can scan a QR code and [browse without installing Folio](docs/guide.md#read-on-another-device-without-installing-folio).

## Android

<p align="center">
  <a href="brand/screenshots/android-glacier.png"><img src="brand/screenshots/android-glacier.png" width="31%" alt="Glacier in the archived Wikipedia climate change collection"></a>
  <a href="brand/screenshots/android-hubble.png"><img src="brand/screenshots/android-hubble.png" width="31%" alt="Hubble Focus showing the planets on page one of the PDF"></a>
  <a href="brand/screenshots/android-moon.png"><img src="brand/screenshots/android-moon.png" width="31%" alt="NASA’s lunar animation paused in the Android video player"></a>
</p>

*From left to right, a Wikipedia article in a ZIM archive, a NASA PDF and a lunar video in Folio’s offline player. Select any screenshot to enlarge it.*

## Windows

Keep several articles open in the sidebar while you read. Press <kbd>Ctrl</kbd> + <kbd>K</kbd> to search, <kbd>Ctrl</kbd> + <kbd>O</kbd> to open files, or <kbd>F11</kbd> to hide the controls and focus on the page.

<p align="center">
  <a href="brand/screenshots/windows-alice.png"><img src="brand/screenshots/windows-alice.png" width="49%" alt="The first chapter of Alice’s Adventures in Wonderland in dark mode"></a>
  <a href="brand/screenshots/windows-bhutan.png"><img src="brand/screenshots/windows-bhutan.png" width="49%" alt="Bhutan in the Windows offline map viewer"></a>
</p>

*Read Project Gutenberg’s Alice’s Adventures in Wonderland in dark mode or explore Bhutan offline. Map © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).*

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
