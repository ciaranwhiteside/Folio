# Folio 0.42 Android preview

Explore now has a searchable category picker, an All categories view and source counts for loaded results. A chosen category stays active when typing. Clear source keeps the search and other filters. The initial Wikipedia shelf leaves searches unrestricted. Online filtering covers the pages loaded so far. Use Find more matches to scan further.

Reader search prefers continuous passages, limits excerpt highlight storage and supports trying individual words and restoring a phrase.

## Verification

The packaged universal preview installed cleanly on Android 16 x86_64. At 1.35 font scale, run `./tools/test-preview-categories.ps1 -Serial $Serial` on a fresh English FolioQA emulator. Selecting iFixit, typing radio and clearing the source retained the query. The category dialog showed the source labels and selection marker. This check does not assert network isolation or result counts.

All ten desktop Explore tests passed including the saved catalog replay. Android release lint reported zero errors and three warnings. Both preview APKs passed signer continuity against 0.41, alignment, mapping and native inventory checks. The ARM64 payload matched the universal APK after excluding other architectures. See Previews/Android-0.42/SHA256SUMS.txt for digests.

The release bundle is unsigned. Physical ARM testing and the 0.41 upgrade test remain open.
