# Folio 0.44 Android preview

Use the sliders button beside Explore search to collapse the filter grid. The summary keeps the language, sort order and active edition filters visible. Tap the summary to reopen the grid.

The catalog picker includes 79 named languages and additional codes from saved catalogs. Search by native name, English name or code. Offline language counts respect the current query, source and edition filters. When nothing matches, Explore suggests up to three other languages with matching editions. Switching sources reuses the current offline keyword results.

French and Spanish interface settings now translate category names and common filtering actions. Some messages remain in English. The interface and catalog language are separate settings.

Large print preserves the selected paper colour.

## Reproducing the Explore upgrade check

Use a fresh English FolioQA emulator with the universal 0.43 preview. Run the seed phase at the default font size. Install the staged universal 0.44 preview over it without clearing data. Run the verify phase. The script compares installed bytes with the staged APKs.

```powershell
./tools/test-preview-explore-upgrade.ps1 -Serial $Serial -Phase seed
adb -s $Serial install -r Previews/Android-0.44/Folio.apk
./tools/test-preview-explore-upgrade.ps1 -Serial $Serial -Phase verify
```

On Android 16 x86_64 the staged universal builds passed the Explore upgrade scenario. The seed steps were run directly and the verify phase ran from the script. With images survived the upgrade. Searching for ga selected Gaeilge, and the language and saved filter persisted after a forced restart. At 135% text size the expanded grid had aligned rows with generous padding. Collapsing it exposed the entire Vicipéid card and preserved the filter summary.

Both preview APKs passed signing continuity, alignment, mapping, notice and native checks. ARM64 entries matched the universal build. Release lint reported zero errors and three warnings. The production bundle is unsigned and physical ARM validation remains open.
