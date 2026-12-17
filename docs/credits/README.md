# Folio 0.1 Preview · credits and source

Folio’s original software is licensed under [GNU GPL version 3 only](../../LICENSE), SPDX identifier `GPL-3.0-only`. This grant covers the original code in the [0.1 Preview source](https://github.com/ciaranwhiteside/Folio/tree/v0.1.0-preview) too. See the [build instructions](../development.md). Third-party code, fonts, artwork and publications retain their respective terms. The software license does not grant trademark rights.

## Android

Thanks to **Kiwix** for the catalog and Android archive engine and **openZIM** for ZIM access. Folio is independent of those projects. The following links provide source and build files for the versions used by the Android binding.

- [java-libkiwix 2.7.0](https://github.com/kiwix/java-libkiwix/tree/2.7.0) · [Android build and native version pins](https://github.com/kiwix/java-libkiwix/blob/2.7.0/lib/build.gradle)
- [libkiwix 14.2.1](https://github.com/kiwix/libkiwix/tree/14.2.1) · [libzim 9.8.2](https://github.com/openzim/libzim/tree/9.8.2) · [native build tooling](https://github.com/kiwix/kiwix-build)
- [Android dependency inventory before shrinking](runtime.txt) extracted from the universal APK. The APK includes license texts in assets/notices. Thanks also to AndroidX, ReLinker, Guava and Tukaani XZ.

## Windows

[Windows inventory](Components.csv) contains 74 packaged entries with checksums and available license metadata. Keep the ZIP’s Folio/Notices and runtime/legal directories with the application.

- Thanks to Apache PDFBox and FontBox, SQLite and Xerial SQLite JDBC, Microsoft Playwright, JSON-java, Gson, Skiko and the OpenJDK contributors.
- Folio uses [FFmpeg 8.1.2](https://github.com/FFmpeg/FFmpeg/tree/n8.1.2) via [JavaCV](https://github.com/bytedeco/javacv/tree/1.5.14) and [JavaCPP](https://github.com/bytedeco/javacpp/tree/1.5.14). See the [Bytedeco build scripts and patches](https://github.com/bytedeco/javacpp-presets/tree/1.5.14/ffmpeg), [LGPL text](../../desktop/src/main/resources/notices/ffmpeg-lgpl.txt) and [GPL text](../../desktop/src/main/resources/notices/ffmpeg-gpl.txt). FFmpeg is a project of the FFmpeg developers.

## Shared foundations and design

Thanks to JetBrains and the Kotlin and Compose Multiplatform contributors, jsoup, ZXing, Zstandard and zstd-jni. See [shared notices](../../app/src/main/assets/notices/) and [desktop notices](../../desktop/src/main/resources/notices/).

[DM Sans](../../brand/fonts/dmsans.txt) © 2014 The DM Sans Project Authors and [Fraunces](../../brand/fonts/fraunces.txt) © 2018 The Fraunces Project Authors are distributed under the SIL Open Font License 1.1. Archive authors and publishers retain their own rights. Check each publication before sharing it.
