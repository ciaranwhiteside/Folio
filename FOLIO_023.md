# Folio 0.23 preview

## Find a passage

Saved and History can combine words from a page title, collection and note. Use quotes around a phrase and include multiple #tags to require all of them. For example, `meteor "before dawn" #summer` can match a saved page titled Meteor showers with a note that says “Look before dawn #summer”. A search for #sum skips #summer. Use plain words for partial matches.

Tap an excerpt to edit the complete note. Export Markdown writes the full notes for the filtered pages. In library search, notebook results match saved titles and notes within the selected scope.

## Android transfers

A linked file and a local import can share Android read access. Unlinking while a copy is paused preserves access until that copy finishes or is cancelled. Folio waits for storage confirmation before displaying a paused, resumed or cancelled transfer. An unsaved unmetered restriction stays active for the current session and displays a warning. If you restart after a failed save, recheck the network setting before resuming.

## Verification

All 122 host tests passed with archive fixtures required and no skips. Android release lint found no issues. The APKs passed v2 signature and 16 KB alignment checks. Native libraries in the release bundle passed ELF alignment checks. Windows runtime checks passed for SQLite FTS5, FFmpeg, Zstandard, PDFBox and interactive content.

On a fresh Android API 36 x86-64 emulator, run `./tools/verify-preview-pair.ps1 -Serial emulator-5626 -FromCode 22 -ToCode 23` with the actual FolioQA emulator serial. The first automated input attempt dropped a character before saving on 0.22. With paced input the optimized APKs passed the full test. A note saved on Meteor showers survived restart and upgrade. The partial tag #upgrad failed to match as expected, then `meteor night dawn #upgrade` found the page. The Markdown dialog opened and was cancelled. The article editor showed the original note.

## Distribution

The Android previews are test-signed. The release bundle and Windows ZIP are unsigned. Publisher signing, physical ARM64 and removable storage checks, accessibility review and production distribution checks remain open. See [Android release checks](ANDROID_RELEASE.md).
