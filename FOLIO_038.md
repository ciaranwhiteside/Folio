# Folio 0.38 Android preview

[Revised universal APK](Previews/Folio-0.38-r2-universal.apk) · same preview version code 38 · 93,670,324 bytes

SHA-256 `D6D28FA3B56432D0422B3B55622E6203BF3D087C8DAB9EFCD3D3A4AEEE4DB243`

[Reader and Explore screenshots](Previews/Folio-038-r2.png)

The revision balances paper swatches for phone widths and waits for Android to commit custom styles and Explore defaults before confirming. On Android 16 x86_64 the original preview upgraded 0.37 and narrowed “water” from three matches to two in Ocean Life. An immediate force-stop after tapping Set as default missed the change once. Waiting until the button changed succeeded. The revised debug build saved Book and both With images and Under 1 GB. After restart the filters showed eight of thirty editions. Installing the revised optimized APK in place retained both filters and the personal preset. Verification included native checks, inventory, R8 mapping, ZIP alignment and signing continuity. Physical hardware, large fonts and production signing remain open.

[Original universal APK](Previews/Folio-0.38-universal.apk) · version code 38 · 93,670,324 bytes

SHA-256 `D8F4A0500641CF19952DD09B6E26DA8772FC16B243EB6C159E011DF278BE32C5`

Open Reading preferences on an article to preview Book, Study, Evening, Compact or Large print. Save my style stores one personal preset locally. Apply the draft to use it in the reader. Explore can remember sort and edition filters independently of language, query and available storage. Library search shows shortcuts to up to six matching collections after the search finishes.

Built with `./gradlew.bat :app:assemblePreview`. The preview uses the same test certificate as 0.37. Verified package version, signing continuity, ZIP alignment, R8 mapping, native checks and inventory. Android unit tests, shared JVM tests and desktop compilation passed. Keep production distribution disabled.
