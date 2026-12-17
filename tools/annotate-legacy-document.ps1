# Run after opening the unannotated fixture at its first page in the old preview.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('pdf','epub')][string]$Format
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-controls.ps1"
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$') {
    throw 'Use only a disposable FolioQA emulator.'
}
if ($Format -eq 'pdf') {
    Find-FolioControl 'Next page' -Tap
    Find-FolioControl 'Page 2 of 3'
} else {
    Find-FolioControl 'Next chapter' -Tap
    Start-Sleep -Seconds 1
}
Find-FolioControl 'Save' -Tap
Find-FolioControl 'Unsave'
Find-FolioControl 'Article note' -Tap
Find-FolioControl 'Save note'
Enter-FolioText 'Legacy reader annotation'
Find-FolioControl 'Legacy reader annotation'
Find-FolioControl 'Save note' -Tap
Find-FolioControl 'Unsave'
