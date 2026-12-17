# Folio 0.27 preview

## Pick up a reading session

On Android, open Reading preferences and choose Read aloud. Jump between passages, change the voice or adjust the speed. Word-level resume depends on timing information from the installed voice. Closing preferences stops Android narration. Share text lets you check what will leave Folio, with a 50,000-character limit. PDF text requires Android 15 or later.

On Windows, Read aloud uses an installed desktop voice through Windows PowerShell and System.Speech. You can close preferences and keep listening. Pause, resume and stop are available in the reader. Copy or save text previews the current article, PDF page or EPUB chapter. Save TXT creates a new UTF-8 file and leaves existing files untouched.

## Find and keep sources

Search Contents with words from both a section heading and its parent headings. When Explore filters hide every loaded edition, try a suggested change without losing your search or language.

In notebook settings, choose Back up to save bookmarks, notes and collection names in a Folio ZIP. Keep the file private. It is unencrypted and omits the archives themselves. Review incoming notes before import and choose which conflicting notes to append. Cancel leaves your notebook unchanged.

## Understand a waiting download

Android shows whether a download needs internet access or an unmetered connection. If a server starts over during a resume, Matching saved bytes shows how much existing data Folio has compared. Those bytes use bandwidth again. The download continues from the saved position after a complete match.

## Checks completed

All 189 host tests passed with the archive fixtures required and no skips. Android release lint reported no issues. Both APKs passed v2 signature continuity, 16 KB ZIP alignment and 64-bit native alignment checks. The unsigned Android bundle passed native alignment checks. SHA-256 checks passed for all four packages.

On a fresh Android 16 x86-64 emulator, the optimized universal APK upgraded from 0.26 in place. A saved article and tagged note survived. Combined search found the note, Markdown and RIS were available in the export chooser, and the article note reopened with its original text. The test cancelled before writing an export.

The extracted Windows ZIP passed SQLite FTS5, FFmpeg, Zstandard, PDF rendering and search, interactive runtime and local narration checks. Speech synthesis ran in memory without speaker playback.

## Distribution

The Android previews use a test key. The Android bundle and Windows ZIP are unsigned. Back up important notes before upgrading. Physical ARM64 testing, long transfers under Android background quotas, accessibility on real hardware, publisher signing and distribution checks remain open. See [Android release checks](ANDROID_RELEASE.md).
