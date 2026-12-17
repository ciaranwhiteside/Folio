# Run on a dedicated FolioQA emulator with a fresh English preview. Works offline.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
    (adb -s $Serial shell getprop sys.boot_completed) -ne '1') { throw 'Requires booted FolioQA emulator' }
. "$PSScriptRoot/preview-controls.ps1"
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Search your library'
Find-FolioControl 'Explore' -Tap
Find-FolioControl 'Browse topics' -Tap
Find-FolioControl 'Category or source' -Tap
Enter-FolioText 'ifixit'
Find-FolioControl 'Repair guides' -Tap
Find-FolioControl 'Search iFixit' -Tap
Enter-FolioText 'radio'
Find-FolioControl 'Clear source' -Tap
Find-FolioControl 'All sources'
Find-FolioControl 'radio'
Find-FolioControl 'Categories' -Tap
Find-FolioControl 'Travel' -Tap
Find-FolioControl 'Wikivoyage'
Find-FolioControl 'radio'
Find-FolioControl 'With images' -Tap
Find-FolioControl 'Categories' -Tap
Find-FolioControl 'All categories' -Tap
Find-FolioControl 'All sources'
Find-FolioControl 'radio'
Find-FolioControl 'Clear filters' -Tap
