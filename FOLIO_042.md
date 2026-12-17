# Folio 0.42 Android preview

Explore now has a searchable category picker, an All categories view and source counts for loaded results. A chosen category stays active when typing. Clear source keeps the search and other filters. The initial Wikipedia shelf leaves searches unrestricted. Online filtering covers the pages loaded so far. Use Find more matches to scan further.

Reader search prefers continuous passages, limits excerpt highlight storage and supports trying individual words and restoring a phrase.

## Verification

The packaged universal preview installed cleanly on Android 16 x86_64. At 1.35 font scale, run `./tools/test-preview-categories.ps1 -Serial $Serial` on a fresh English FolioQA emulator. Selecting iFixit, typing radio and clearing the source retained the query. The category dialog showed the source labels and selection marker. This check does not assert network isolation or result counts.

All ten desktop Explore tests passed including the saved catalog replay. Android release lint reported zero errors and three warnings. Both preview APKs passed signer continuity against 0.41, alignment, mapping and native inventory checks. The ARM64 payload matched the universal APK after excluding other architectures. See Previews/Android-0.42/SHA256SUMS.txt for digests.

## Upgrade from 0.41

Both runs use staged universal previews on the disposable Android 16 x86_64 FolioQA311 emulator. The scripts compare the installed APK bytes to each staged APK. The tests start with separate clean installations.

The offline transfer test passed. A synthetic 50 MB transfer retained its 2 MB partial file, validator bytes, paused state and unmetered-only preference across the upgrade. Resume entered the waiting state, which survived a force-stop. Cancelling removed the queue record and partial files. No server download or network reconnection was tested.

The notebook upgrade test passed. The Meteor showers note retained its text and #upgrade tag. Saved filtering, recovery from a search with no results, reference review through the Choose file action and reopening the article note passed. The test did not write an export.

The release bundle is unsigned. Physical ARM testing remains open.
