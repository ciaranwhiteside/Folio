# Folio release roadmap

Folio is in preview. Android leads, Windows follows, and iOS remains a porting target. A passed test covers its fixture and environment. Record the build, device, input files and observed result for each release decision.

## 1. Clear publication blockers

- [ ] Produce the signed candidate and verify certificate continuity, clean installation and upgrade from an installed preview with a populated library. Check archive access, notes, history, bookmarks and paused transfers after upgrade.
- [ ] Review dependency provenance, redistributed native libraries, corresponding source obligations, publisher details and [privacy disclosures](privacy.md) against that exact build.
- [ ] Run the [release checks](android/release.md) on physical Android devices. Include TalkBack, large text, interrupted writes, external storage permission loss, low disk space and background transfer recovery.
- [ ] Exercise packaged Windows installation, update and removal with an existing library. Verify media dependencies and signing on a clean machine.

## 2. Verify everyday workflows

| Area | Current evidence | Next acceptance check |
| --- | --- | --- |
| Search | Real climate ZIM paging on Android and desktop. Android 16 emulator and desktop tests restore the selected row on page nine with synthetic results. | Test index refresh during reading and repeat on a physical device. |
| Explore | Desktop filter stress tests and Android large-text recovery checks | Check live catalog changes, touch targets and image relevance for each topic. |
| Reader | Gutenberg EPUB fixture, PDF controls, Wikipedia excerpts and offline media tests | Audit image-heavy and script-dependent archives. Verify the separate desktop browser session with trusted interactive archives. |
| Library and transfers | [Scale procedures](android/performance.md) and [recovery checks](android/release.md) | Record results on the candidate with distinct large archives, interrupted downloads and constrained storage. |
| Maps | Downloaded region viewer and Android GPS | Check permission denial, inaccurate location and battery use on real devices. Keep navigation outside scope. |

## 3. Establish competitive coverage

Extend the [feature matrix](compatibility.md) against pinned Kiwix revisions. Record each capability, platform, Folio equivalent, verification fixture, gaps and exclusions. Compare paired cold and warm launches, searches, article rendering, memory, storage and energy under equivalent conditions. Publish raw measurements and variability before claiming a performance lead.

## 4. Expand without risking local data

Verify portable notebook and library round trips before adding optional sync. Test local sharing with disconnected peers, interrupted transfers and corrupt input. Require offline operation, source citations and explicit opt-in for local AI. The [experimental iOS host](../ios/README.md) adds opt-in Kotlin targets and a Swift PDFKit text importer. Shared metadata and the portable reader tests pass on Windows. Verify native linking, persistence and rendering on Apple hardware, then add a native ZIM adapter.

## Recent engineering record

- `de96feb` moved large Explore merges off the UI thread and added repeated filter recovery tests.
- `4f79568` flushed pending ranked results while full-text workers were busy.
- `b44a33f` enriched matching titles with full-text excerpts without double counting.
- `c2a2ab6` added full-text paging beyond 960 ranked hits.
- Nearby media supports single byte ranges and suffix reads. A desktop fixture verifies WebM playback and seeking in Edge, with range boundaries checked for raw, XZ and Zstandard entries. Full 12 MiB compressed fixture transfers are checked by SHA-256. Verify physical receivers and sustained Wi-Fi playback.
- Nearby full-text search uses a collection-specific index. Edge exercised desktop search, paging and article opening over loopback. Android 16 exercised page nine via the shared response generator and an embedded index. A cross-device test is still pending.
- Browser reading is opt-in. A headless Edge fixture opens a Wikipedia article from the local server at phone width. Test a separate receiver on a real network before release.
- Nearby sharing offers a selected archive catalog. Loopback tests cover access boundaries and transfer controls. A desktop UI fixture exercises 10,000 selectable entries at 160% text size.
- Search navigation now keeps the current completed batch and ranked results in memory while reading. Leaving search or changing the query, scope or tracking setting drops the session. Process restart recovery is outside this cache.
