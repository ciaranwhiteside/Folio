# Kiwix capability matrix

This first pass compares public upstream documentation and Android UI resources with Folio implementations and test fixtures. A resource name identifies a workflow to examine. It cannot establish behavior in a particular shipped build. No row establishes speed or quality superiority.

## Android workflows

Reference revisions are pinned in the [kiwix-android](https://github.com/kiwix/kiwix-android/blob/a9f0e41163d3f1c56800d00d6bdb53683c18021c/README.md) storage notes and [kiwix-android UI resources](https://github.com/kiwix/kiwix-android/blob/a9f0e41163d3f1c56800d00d6bdb53683c18021c/core/src/main/res/values/strings.xml). Recheck both distribution variants when updating this matrix.

| Workflow | Folio evidence | Remaining check or gap |
| --- | --- | --- |
| Open local and external ZIMs | Android LinkedArchives and LinkedSearchTest exercise linked storage. Windows reads local paths in place. | Test permission revocation, SD card removal and split archives on target devices. |
| Discover and download books | CatalogControls, Transfers and DesktopTransfers. ExploreFilterTest covers large filter sets. | Verify live feeds, migration after a storage change and low-space recovery. |
| Find titles and article text | LibrarySearch, ArticleIndex and SearchIndex. LinkedSearchTest and IndexTest exercise Wikipedia climate data. | Measure recall, memory and latency with identical archives and queries. Desktop uses a local index. |
| Save, annotate and exchange bookmarks | NotebookBackup, NotebookExchange and NotebookBackupTest | Verify legacy Kiwix bookmark interchange separately from Folio backup round trips. |
| Tabs and history | Shared Folio workspace, PositionPrivacyTest and PositionSessionsTest | Check cold-start tab recovery and clearing history during active reading. |
| Speech and controls | Android SpeechPlayback and WindowsVoice | Verify available voices, interruption recovery and seek behavior on devices. |
| Search widget and random articles | Android SearchWidget and shared shelf shuffle | Verify launcher resizing, deep links and selection over large archives. |
| Local server and QR access | LocalShare, ShareButton and CompatibilityTest cover selected ZIMs, catalog access, byte ranges, transfer counters and stop behavior. | Opt-in browser reading supports title lookup, paged full-text queries and simplified articles. Edge playback and seeking passed with an embedded WebM fixture. Archive scripts stay disabled. Additional browser and codec combinations need verification. Test real Wi-Fi and simultaneous recipients. |

## Related projects

| Reference | Scope and Folio decision |
| --- | --- |
| [kiwix-tools](https://github.com/kiwix/kiwix-tools/blob/59968f5feea9b2e33d13f33a97316ef3e10c0af9/README.md) | Library management, indexed queries and HTTP serving. Prioritize browsing shared collections and query comparison. Command-line compatibility is unverified. |
| [libkiwix](https://github.com/kiwix/libkiwix/blob/2f0e72bfa6c469c6e9557a742e97819d83dc6be7/README.md) | Review server and library behavior independently from the reader UI. Test metadata handling, links and resource delivery. |
| [kiwix-desktop](https://github.com/kiwix/kiwix-desktop/blob/80cc580c6c8e030ff421c014b7ab58593ad6c1dd/README.md) | Compare desktop workflows on matched machines. Verify installation, keyboard access, local search and rendering. |
| [kiwix-apple](https://github.com/kiwix/kiwix-apple/blob/d538b2cecc763da4ead467bf03aacc2e2b9b6ea3/README.md) | Validate media codecs and document access on Apple hardware before promising support. Folio has no verified iOS build. |
| [kiwix-js](https://github.com/kiwix/kiwix-js/blob/03fa84d404eff02a0b64ebc68819ff6db0f70e52/README.md) | Compare trusted offline web content and browser restrictions. Folio uses a separate desktop browser for interactive content. No web client is claimed. |

## Updating this matrix

Record exact app builds and archive checksums with each device run. Link failures to reproducible fixtures and verification steps in [release checks](android/release.md) or [performance procedures](android/performance.md). Add independently verified rows for remaining upstream features and scope decisions as the audit proceeds.
