# Folio 0.45 Android preview

In Explore, tap the current category and search for a subject or publisher. Books & literature includes Project Gutenberg, Wikisource, Wikibooks, LibreTexts and other book collections. Choose Books for Project Gutenberg alone.

Online, a broad category filters the catalog pages loaded so far. Use Find more matches to scan up to ten additional pages. Clearing search retains the category. Choose All categories to remove it.

In a saved catalog, category counts reflect the selected language, search and edition filters. Groups appear when multiple member sources are present. Some collections belong to several groups, so adding group counts can double-count editions.

Use Folio-arm64.apk for ARM64 phones or Folio.apk for other supported devices. Both are preview builds. The unsigned bundle is for release preparation only.

Verified on an API 36 x86_64 emulator after upgrading from 0.44. With the keyboard visible, searching for videos and tapping Videos & talks returned nine of thirty loaded editions. Switching to Books & literature returned one. All categories restored the source picker. The saved With images filter survived the upgrade and category changes. Live counts vary with catalog updates.

Release lint reported no errors and three warnings (WebViewApiAvailability, NewerVersionAvailable, UseKtx). Physical ARM64 validation and production signing remain open.
