# Folio 0.1 Preview · credits and source

[Download the dependency source companion](https://github.com/ciaranwhiteside/Folio/releases/download/v0.1.0-preview/Folio-0.1-dependency-sources.zip) · [Source URLs and SHA-256 digests](https://github.com/ciaranwhiteside/Folio/blob/main/docs/credits/Sources.csv)

The companion contains 39 upstream archives, including the source, licensing files and build recipes for the Android archive engines, the Windows media stack and the Java runtime. Use the [online version of this guide](https://github.com/ciaranwhiteside/Folio/tree/main/docs/credits) for repository links. Keep the upstream license and copyright notices with their respective components.

Folio’s original software is licensed under [GNU GPL version 3 only](../../LICENSE), SPDX identifier `GPL-3.0-only`. This grant covers the original code in the [0.1 Preview source](https://github.com/ciaranwhiteside/Folio/tree/v0.1.0-preview) too. See the [build instructions](../development.md). Third-party code, fonts, artwork and publications retain their respective terms. The software license does not grant trademark rights.

## Android

The Android archive libraries include Xapian 1.4.23. Both ARM64 binaries identify that version, which matches the [source digest in the build recipe](https://github.com/kiwix/kiwix-build/blob/0c18c758289d426335c42c9068355fdc7caac4a1/kiwixbuild/dependencies/xapian.py). See the two kiwix-build archives for Android patches, build settings and dependencies. Thanks to the Xapian, ICU, curl, pugixml, GNU libmicrohttpd, Mustache, XZ, zlib and Zstandard contributors.

Thanks to **Kiwix** for the catalog and Android archive engine and **openZIM** for ZIM access. Folio is independent of those projects. The following links provide source and build files for the versions used by the Android binding.

- [java-libkiwix 2.7.0](https://github.com/kiwix/java-libkiwix/tree/2.7.0) · [Android build and native version pins](https://github.com/kiwix/java-libkiwix/blob/2.7.0/lib/build.gradle)
- [libkiwix 14.2.1](https://github.com/kiwix/libkiwix/tree/14.2.1) · [libzim 9.8.2](https://github.com/openzim/libzim/tree/9.8.2) · [native build tooling](https://github.com/kiwix/kiwix-build)
- [Android dependency inventory before shrinking](runtime.txt) extracted from the universal APK. The APK includes license texts in assets/notices. Thanks also to AndroidX, ReLinker, Guava and Tukaani XZ.

## Windows

The [runtime report](FFmpeg.json) records the public ZIP digest, tested codecs, configuration and the LGPL version 3 or later license reported by FFmpeg. The JavaCPP preset archive includes ffmpeg/cppbuild.sh and patches. Folio uses Bytedeco’s shared-library build. Users may modify and replace the LGPL libraries and reverse engineer for debugging those modifications. To test replacements, work on a copy of the extracted app, replace matching DLLs in the Windows FFmpeg JAR under Folio/app and restart with a clean JavaCPP cache. Keep compatible ABI versions.

Thanks to LAME, Speex, Opus, OpenCORE AMR, VisualOn, OpenSSL, OpenH264, libvpx, FreeType, HarfBuzz, MFX Dispatch, FFmpeg NVCodec headers, libxml2, SRT, WebP, AOM, SVT-AV1 and zimg. The companion includes these upstream sources and their notices. Build flags describe the library configuration, not patent clearance or a guarantee that every codec works.

The runtime uses Eclipse Temurin 21.0.13.1+2. See [JDK source](https://github.com/adoptium/jdk21u/tree/8799347eca78943c35c07c3b1842df37f0467f11), [Temurin build scripts](https://github.com/adoptium/temurin-build/tree/8d9fd6fa96e5066571a13823b07c2934e5958d8b) and the module-specific legal files in the ZIP. [Windows packaging changes](WindowsLibraries.csv) record the original and trimmed JAR digests for SQLite JDBC and zstd-jni. Only the platform-specific native entries are retained by the [packaging task](../../desktop/build.gradle.kts).

[Windows inventory](Components.csv) contains 74 packaged entries with checksums and available license metadata. Keep the ZIP’s Folio/Notices and runtime/legal directories with the application.

- Thanks to Apache PDFBox and FontBox, SQLite and Xerial SQLite JDBC, Microsoft Playwright, JSON-java, Gson, Skiko and the OpenJDK contributors.
- Folio uses [FFmpeg 8.1.2](https://github.com/FFmpeg/FFmpeg/tree/n8.1.2) via [JavaCV](https://github.com/bytedeco/javacv/tree/1.5.14) and [JavaCPP](https://github.com/bytedeco/javacpp/tree/1.5.14). See the [Bytedeco build scripts and patches](https://github.com/bytedeco/javacpp-presets/tree/1.5.14/ffmpeg), [LGPL text](../../desktop/src/main/resources/notices/ffmpeg-lgpl.txt) and [GPL text](../../desktop/src/main/resources/notices/ffmpeg-gpl.txt). FFmpeg is a project of the FFmpeg developers.

## Shared foundations and design

Thanks to JetBrains and the Kotlin and Compose Multiplatform contributors, jsoup, ZXing, Zstandard and zstd-jni. See [shared notices](../../app/src/main/assets/notices/) and [desktop notices](../../desktop/src/main/resources/notices/).

[DM Sans](../../brand/fonts/dmsans.txt) © 2014 The DM Sans Project Authors and [Fraunces](../../brand/fonts/fraunces.txt) © 2018 The Fraunces Project Authors are distributed under the SIL Open Font License 1.1. Archive authors and publishers retain their own rights. Check each publication before sharing it.

[Notice index](NoticeIndex.csv) lists locations of license and attribution files in each source archive. NVIDIA headers carry notices in individual files. Additional file-specific notices remain in the upstream trees.
