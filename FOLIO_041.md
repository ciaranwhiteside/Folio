# Folio 0.41 Android preview

[Universal preview](Previews/Folio-0.41-r2-universal.apk) · [Offline Wikipedia reader](Previews/Folio-041.png)

SHA-256 `708B85D75E112F995E67E51D8524658C144DC79CA1126D09DDD69892DDAAEC31`. Version code 41. Preview signing continuity with 0.40 r2, ZIP alignment, R8 mapping, inventory and native checks passed.

After a jump, use the curved arrow to return or tap the percentage to select an earlier position. The last eight positions are kept in memory for the open article. Relative positions can shift when content reflows.

On a fresh English Android 8 x86 emulator, import the climate fixture in 0.40 with tools/import-preview-climate.ps1. Upgrade in place, disconnect and run `./tools/test-preview-reader.ps1 -Serial $Serial -Trail`. Offline search returned 43 matches. Greenhouse Effect jumped from start through 50% to end, then returned to 50% and start. Contents → Top of page also retained the midpoint. Initial screenshots showed black tiles with Chrome 69.0.3497.100. The revised preview used software rendering on Android 8 with that provider major version, passed the trail test and displayed the text without black tiles. Physical-device performance and newer WebView paths remain unverified for this build.

## Packaged preview

Previews/Android-0.41 contains Folio-arm64.apk (26,572,027 bytes), Folio.apk (93,686,708 bytes), their SHA256SUMS.txt and the unsigned release bundle. All 140 ARM64 entries matched the universal package after excluding other architectures. The comparison rejected a universal APK substituted for the ARM64 build.

Android 16 x86_64 passed verify-preview-pair.ps1 from 0.40-r2 to 0.41. Installed bytes matched both packages. Saved search, filters, export review through Choose file and reopening the annotated article passed. No export file was written.
