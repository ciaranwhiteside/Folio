# Folio 0.47 Android preview

Open Explore, choose a category and tap **Start here** with the filters expanded. The online and saved catalogs remember their own starting categories. **Reset start category** changes what opens next time and leaves the current results in place. Edition filters still have a separate default.

If a saved catalog no longer contains the starting category, Explore shows all sources and keeps the preference for later refreshes. When matching editions exist in another language, Explore can offer a language switch instead.

The picker keeps the selected category near the top and prioritizes exact names over related matches. Search tolerates punctuation and common French and Spanish accent variations.

Use Folio-arm64.apk for ARM64 phones or Folio.apk for other supported devices. These are signed previews. The app bundle is unsigned.

The combined offline upgrade check passed on API 36 x86_64 with the universal 0.46 and 0.47 APKs. A synthetic 2 MB prefix and validator survived the upgrade, tagged note search, export review, reopening the note in its article and restarting Explore with a saved category. Resume queued the transfer with its unmetered restriction. After another restart, cancellation removed the ticket, prefix and validator. This check did not exercise a live server or reconnection.

The universal APK upgraded 0.46 on an API 36 x86_64 emulator with 150% font size. Books & literature was selectable with the keyboard open. The category and With images preference survived a forced restart. Resetting the category restored Wikipedia on the next launch and kept With images checked. Release lint reported one dependency version warning and no errors. Physical ARM64 testing and production signing remain open.
