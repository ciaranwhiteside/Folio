# Folio 0.22 preview

## Android

Save the all-language catalog in Explore, then browse collections and search listings without a connection. Downloading the actual books still needs a network. A waiting Wi-Fi transfer no longer holds up local imports or transfers allowed on mobile data. Pause a download to change its network preference.

## Windows

Open Contents in a ZIM article or EPUB chapter to filter headings. Use Ctrl+F to find passages and F3 or Shift+F3 to move between them. The percentage control estimates position by content block. Reading history also remembers the offset within a block. Interrupted library registration can reuse a verified download.

## Preview upgrade

Run `./tools/verify-preview-pair.ps1 -Serial emulator-5606 -FromCode 21 -ToCode 22` using the serial of a fresh FolioQA emulator. Both universal APKs and their SHA256SUMS.txt files must be present in their local preview folders.

Passed on API 36 x86-64. The 0.21 note survived a restart and an in-place update to 0.22. The tag filter found the saved article, the Markdown dialog opened and was cancelled, and the article editor displayed the original note. Running again refused the populated device. This covers the built-in Meteor showers article with preview signing. It does not establish external archive permission retention, file export or production signing continuity.

## Checks and limits

112 host tests passed with archive fixtures required and no skips. Android release lint reported no issues. Windows app image checks passed for SQLite FTS5, FFmpeg, Zstandard, PDFBox and the interactive runtime. Desktop reader controls were rendered at 350 and 760 dp. Live keyboard and slider interaction still needs testing.

The Android APKs use a test key. The Android bundle and Windows preview are unsigned. Physical ARM64 devices, accessibility and publisher signing still require verification before distribution. See [release checks](ANDROID_RELEASE.md) for the remaining gates.
