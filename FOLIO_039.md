# Folio 0.39

[Universal Android preview](Previews/Folio-0.39-universal.apk) · [Library screenshot](Previews/Folio-039-library.png)

Version code 39, 93,670,324 bytes. SHA-256 `910EE52EA614FDA0DEA14320C1C97A267E25C3B4E9C7DEE630C002035AD3A9B8`.

The library offers filters for pinned items, ZIMs, PDFs, EPUBs, maps and guides when those choices narrow the list. Select All to restore everything. Search and reading history keep their full scope.

Built with `./gradlew.bat :app:assemblePreview`. Verified signing continuity with 0.38 r2, native checks, ZIP alignment, mapping and inventory. On Android 16 x86_64, linked a real PDF and EPUB in the debug app, installed the optimized preview in place and checked each filter and reset. Debug instrumentation passed ReaderSmokeTest.formatShelves and pinnedShelfAndOfflineNotices. Android unit tests, shared JVM tests and desktop compilation passed. LibraryShelfTest exercises 100,000 synthetic records. Physical devices and optimized 0.38 upgrade remain unverified for this version.

## Windows x64

[Unsigned preview ZIP](Previews/Folio-Windows-0.39.0-x64.zip) · [Rendered library](Previews/Folio-Windows-039.png)

Extract the entire ZIP and run Folio/Folio.exe. SHA-256 `B866F695A0953F8F67E476B35C9779DFB5D5484C3C2FEB79C51B3EF7F912C48E`. The desktop image uses package version 1.0.39.

DesktopShelfTest rendered a 1120 by 850 Compose scene with fixture metadata and verified format selection, grid and list switching, pinning, filtering and unpinning. The scene uses an in-memory preference store. Windows now bundles the existing topic illustrations. Run `:desktop:createDistributable`, then tools/package-windows.ps1 and tools/verify-windows-preview.ps1 with `-Version 0.39.0`. Verification compared 320 files and exercised the packaged runtime. Clean-machine installation, signing and redistribution review are open. The notice scanner found 29 JARs without recognized embedded notices. These Windows changes postdate the Android APK.
