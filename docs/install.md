# Install Folio 0.2 Beta 2

[Download from the release](https://github.com/ciaranwhiteside/Folio/releases/tag/v0.2.0-beta.2) · [Android](#android) · [Windows](#windows) · [Get help](#get-help)

## Android

Already have Folio? [Back up your notebook first](#keep-your-notebook).

On Android 8 or later, download **one** APK. Choose ARM64 for most modern phones or Universal if you’re unsure. Open the completed download and follow the installation prompts.

### Keep your notebook

1. Before updating, return to the library. Open **Reading preferences → Bookmarks and notes → Back up**.
2. Save the ZIP outside Folio’s app storage. Wait for **Backup saved** and confirm you can open the ZIP. It contains private notes and bookmarks in plain text. Keep it private. Preserve your books and downloaded archives separately.
3. Install over **Beta 1 or the public 0.1 Preview** without uninstalling. Private builds used a different signing key. If you cannot verify your backup or your older version lacks these controls, keep the old app installed and [ask for help](#get-help). Uninstalling deletes local app data.
4. If your notebook is missing after installation, use **Import** under **Bookmarks and notes**, select your ZIP and review the entries before merging.

### Android will not install

- **Incompatible device** · Check the Android version. If ARM64 fails on a supported version, try Universal.
- **Package conflict** · Keep the existing app installed while you [protect your notebook](#keep-your-notebook). A private build may use another key.
- **Blocked by policy** · Leave device protections in place. On managed devices, ask the administrator.

## Windows

Use 64-bit x64 Windows. Download the **portable ZIP**, choose **Extract All**, then open **Folio/Folio.exe** from the extracted folder. Java is included.

- **Missing files or no launch** · Extract the entire ZIP into a fresh folder. Keep the launcher with its runtime and application folders.
- **Publisher warning** · This beta is unsigned. If Windows blocks it, leave protections enabled and [report the warning](#get-help).
- **Damaged download** · Compare the file’s SHA-256 with [the published checksums](https://github.com/ciaranwhiteside/Folio/releases/download/v0.2.0-beta.2/SHA256SUMS.txt). If it differs, discard the file and download it again from the release.

## Get help

[Report an installation problem](https://github.com/ciaranwhiteside/Folio/issues/new/choose). Include your OS version, the package filename, the exact error and whether this was an update. Keep private notes, backups and personal file paths out of public reports.

Once Folio opens, switch to airplane mode and search for **night**. Open a result, bookmark it and find it in **Saved**. [Explore the reader guide](guide.md).
