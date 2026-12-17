# Folio 0.40 Android preview

[Universal APK](Previews/Folio-0.40-r2-universal.apk) · [Gallery and compact list](Previews/Folio-040.png)

Version code 40, 93,686,704 bytes. SHA-256 `5B67336152266FCDA72C1C633DD218A4FB460D0257B434A24F46E6F10456E83A`.

Linked documents show the saved position in gallery and list views when tracking is enabled. The percentage represents the page or chapter index between the first and last positions. Reaching the last chapter shows 100% even if unread text remains. Generated format covers use local metadata without reopening the document. The featured panel follows the size of its controls so photographs cannot expand the shelf header.

On an Android 16 x86_64 emulator, the signed 0.39 preview linked a three-page PDF and two-chapter EPUB. Page two carried over into the first 0.40 build as 50%. After navigating to chapter two and installing the revised preview in place, the compact list showed both positions. Returning to gallery and opening the PDF restored page two. The revised preview passed signature continuity, native, inventory, mapping and ZIP alignment checks. Android unit tests passed. Physical-device and production signing checks remain open.
