# Folio 0.37.0 Android preview

Version code 37 is a local preview. The APKs use the same test certificate as 0.36. The bundle is unsigned.

## Reader changes

Article progress waits for WebView layout. Folio saves the scroll range alongside the pixel offset to restore relative progress after resizing, rotating or reopening. Previous positions migrate when the reader next saves them. A reader can still land on a different sentence when images or tables reflow.

EPUB search preserves matches from readable chapters and reports inaccessible chapters. The reader follows usable alternatives for missing, empty or oversized chapters and remembers chapter paths. The Privacy & licenses dialog lists runtime versions offline.

## Local artifacts

Files are in `Previews/Android-0.37` alongside both R8 mappings and SHA256SUMS.txt.

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| Folio-arm64.apk | 26,555,639 | `11A0B12C31E0E67F9788B35FBA856AA68CC606654992E6B48E64FE52EFAEA9AA` |
| Folio.apk | 93,670,320 | `726F77652350FAC229A9C4E088DB19D580070CB6E4524F3F705D0BFDD1332213` |
| Folio-unsigned.aab | 76,817,581 | `0B0424384BFC3789AF36B462690AC60B48A120994F57C4B9318237FF7123CC59` |

## Upgrade evidence

On a disposable Android 8 x86 emulator, install the previous universal APK and run `tools/test-preview-upgrade.ps1 -Serial $Serial -Phase seed`. Run `tools/import-preview-climate.ps1 -Serial $Serial` with the pinned [climate fixture](ANDROID_RELEASE.md). Search for greenhouse, open Greenhouse Effect, bookmark it and scroll partway. Record the percentage. Install the new universal APK with `adb -s $Serial install -r` while offline. Reopen the result, then run the upgrade script with `-Phase verify`.

The installed 0.37 APK matched the universal hash. The copied archive returned 43 matches, and the bookmark and 22% reading position survived. The tagged note survived filtered search and reopening its article. The export check reached Choose file and cancelled without writing. Library versions opened without a default network.

Packaging checked ABI coverage, native alignment and linkage, runtime dependencies, notice contents, mapping identifiers and APK signing continuity. Lint reported no errors and one update warning for the test-only JSON dependency.

The optimized 0.36 to 0.37 upgrade passed an offline API 36 x86_64 emulator test. A synthetic paused download retained all 2,000,000 bytes, its validator and unmetered preference. Resume waited for connectivity across another restart. Cancellation removed the ticket, partial file and validator.

## Still open

Test physical ARM64 installation and upgrades, live transfer resumption through completion, permission loss, low storage, accessibility and battery use. Review redistribution and corresponding source, publisher details, production signing and distribution-track upgrades before public release.
