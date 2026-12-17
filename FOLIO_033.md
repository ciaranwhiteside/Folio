# Folio 0.33 preview

## Try it offline

- In Saved, select a collection or filter, then open Quotes. Search the quotation itself using words in any order. Private commentary stays out of the results. Each page holds up to 50 matches.
- Follow a quote back to its source. A missing archive leaves the citation visible so you can identify which download to restore.
- Preview reading styles on a passage, follow Wikipedia references and jump between EPUB chapters from citations.
- Search image galleries on Android and desktop. In wide tables, keep the headers in view as you read down the rows.
- Narrow Explore by language and source. Library search can show title matches while slower full-text results arrive.

## Verification

- Android 16 x86_64 emulator, offline. Installed 0.32, created a tagged note, upgraded to 0.33 and verified search, filters, export chooser and reopening the note.
- Android lint, JVM tests, desktop tests and native inventory passed. Both APKs passed signature and ABI checks. The ARM64 build still needs hardware testing.
- Extracted Windows x64 package passed SQLite FTS5, FFmpeg, Zstandard, XZ, narration, PDFBox and interactive runtime checks.

## Distribution

The Android preview uses a test signing key. Back up important notes before upgrading. The unsigned bundle requires publisher signing. Physical-device testing, publisher details and licensing review remain open.
