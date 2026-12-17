# Folio 0.16 · Preview report

[Android outputs and test records](Previews/Android-0.16/) · [Windows x64](Previews/Folio-Windows-0.16-x64.zip) · [Windows checksum](Previews/Folio-Windows-0.16-x64.zip.sha256)

## Try the build

Android supports selecting several files in the system picker and linking them in place. Choose one file for the existing verified-copy flow. For nearby sharing, open an installed ZIM and tap Wi-Fi. A local QR code carries the same private HTTP link as the text. Anyone who obtains the link on the network can read the file while sharing is active. Only use a trusted network. Stop sharing explicitly.

In Library preferences on either platform, import Folio JSON or Kiwix XML up to 4 MB. Open the exact matching archives first. The XML reader supports the bookmark structure and kiwix.app paths illustrated by [Kiwix’s public test fixture](https://github.com/kiwix/kiwix-android/blob/main/app/src/androidTest/java/org/kiwix/kiwixmobile/page/bookmarks/ImportBookmarkTest.kt). Folio matches the embedded UUID and reports unmatched or invalid rows. A different edition may have another ID. It does not follow imported URLs. Export writes Folio JSON. New exports map recognized copied and linked ZIMs to portable IDs. Standalone documents and earlier backups using local IDs may require the original library. Existing notes take precedence.

Extract the entire Windows ZIP and open Folio.exe. The desktop sidebar appears at 840 dp. Use the button beside My collections to toggle illustrated gallery and list. Select several files with Open files. Desktop uses a host package revision of 1.0.16 for this 0.16 preview.

| Desktop keys | Action |
| --- | --- |
| Ctrl or Command + O | Choose files |
| Ctrl or Command + K | Search library |
| Ctrl or Command + T | Start a new tab |
| Ctrl or Command + Tab | Show reading tabs |
| Ctrl or Command + D | Toggle bookmark or review an existing note |
| Ctrl or Command + comma | Preferences |
| Alt + left arrow | Back |
| F11 | Toggle reading focus |

## Reader and storage

Desktop can render PDFs, select pages, change zoom and search extractable text. EPUBs use the shared spine and manifest parser, chapter list, text search and local images. Desktop can extract embedded PDF and EPUB entries temporarily. Browse pages through ZIM title listings in batches of 48. HTML media links can hand supported formats to a system player on explicit request. Temporary copies are limited to 512 MiB with a free-space reserve. The player can have its own network and privacy behavior. It may retain a file handle and prevent deletion at exit.

Desktop caches first-page topic results locally and shows downloads and storage in the sidebar. Removing a collection leaves its file on disk. Storage totals cover registered copies in the downloads directory and partial transfers. The app does not manage other user files.

## Verification

- 70 host cases passed with zero skips across shared, desktop and Android suites. The desktop strict run used both climate editions, Wikipedia Top and the catalog fixture. [Reproduction steps](ANDROID_RELEASE.md) include a checksum gate and a missing-input check.
- 200 warmed, repeated desktop path-prefix lookups with article extraction on Wikipedia Top measured 2.854 ms median and 3.929 ms p95 in the [archived run](Previews/Android-0.16/TEST-LargeArchiveTest.xml). This measures eight queries repeated 25 times, excluding screen rendering, full-text indexing and cold launch. There was no matched Kiwix run.
- 10 combined emulator cases passed after an initial failure locating Clear filters. The revised test waits for the Saved destination to appear before returning. The action now precedes catalog connection messages. Real Glacier navigation passed separately. The optimized universal APK was installed on API 36 and both [combined](Previews/Android-0.16/both16.png) and [cleared](Previews/Android-0.16/cleared16.png) filter states were checked. Large library navigation used generated metadata for 50,000 records.
- Generated document tests covered PDF rendering and search, embedded PDF byte integrity, EPUB chapter order and search, and notebook migration. Desktop offscreen renders covered [wide](Previews/Android-0.16/workspace-1180.png) and [compact](Previews/Android-0.16/workspace-660.png) sizes. The packaged Windows executable started and created state under a temporary home. This is a startup smoke check.
- Release lint was clean. Preview APK signatures and 16 KB ZIP alignment passed, as did bundle native alignment and synthetic wrong-key, unsigned, signed and tampering signature tests. Windows packaging collects JAR fingerprints and available embedded notices. Temporary archives and the emulator were removed.

## Outstanding before production

The APKs use a development signature. The bundle is unsigned. The Windows distribution is unsigned. The publisher still needs to supply signing credentials, rehearse a signed upgrade, review licensing and source distribution, publish privacy and store information and test on physical devices. A disclosure draft is in [PRIVACY.md](PRIVACY.md).

Test real multi-select providers, migration with user backups, player handoff, QR scanning, LAN transfer and permission revocation on two devices. Verify desktop keyboard access and screen readers, large-PDF memory use and interrupted transfers. Windows does not yet have Android’s native ZIM full-text index, isolated interactive WebView, integrated video playback or speech controls. Android uses system hotspot settings. Complete translations, automatic hotspot setup, full Kiwix behavior parity, Linux and macOS package validation, and iOS remain open.
