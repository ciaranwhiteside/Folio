# Run against a dedicated, fresh test AVD. Leave the upgraded app and test note for inspection.
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('seed','verify')][string]$Phase,
    [ValidateRange(1,2100000000)][int]$FromCode = 47,
    [ValidateRange(1,2100000000)][int]$ToCode = 48
)
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^emulator-\d+$' -or
    (adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$') {
    throw 'Requires a disposable FolioQA emulator'
}
if ($ToCode -le $FromCode) { throw 'Target version must be newer' }
$version = if ($Phase -eq 'seed') { $FromCode } else { $ToCode }
if (!(adb -s $Serial shell dumpsys package io.folio.reader | Select-String "versionCode=$version ")) {
    throw "Install Folio version code $version first"
}
. "$PSScriptRoot/preview-controls.ps1"
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Search your library'
if ($Phase -eq 'seed') {
    Find-FolioControl 'Saved' -Tap
    Find-FolioControl 'Keep a field notebook'
    Find-FolioControl 'Library' -Tap
    Find-FolioControl 'Search your library' -Tap
    Start-Sleep -Seconds 1
    adb -s $Serial shell input text meteor
    Find-FolioControl 'Meteor showers' -Tap
    Find-FolioControl 'Article note' -Tap
    Find-FolioControl 'Save note'
    Enter-FolioText 'Stars at dawn #upgrade'
    Find-FolioControl 'Stars at dawn #upgrade'
    Find-FolioControl 'Save note' -Tap
    Start-Sleep -Seconds 1
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
}
Find-FolioControl 'Saved' -Tap
Find-FolioControl '#upgrade' -Tap
Find-FolioControl 'Stars at dawn #upgrade'
if ($Phase -eq 'verify') {
    if ($ToCode -ge 23) {
        Find-FolioControl 'Search notes, titles or #tags' -Tap
        Start-Sleep -Seconds 1
        Enter-FolioText 'meteor night dawn #upgrad'
        Find-FolioControl 'No matches with this filter.'
        adb -s $Serial shell input text e
        Find-FolioControl 'meteor night dawn #upgrade'
        adb -s $Serial shell input keyevent KEYCODE_BACK
        Find-FolioControl 'Meteor showers'
        Find-FolioControl 'Stars at dawn #upgrade'
    }
    if ($ToCode -ge 25) {
        Find-FolioControl 'Export' -Tap
        Find-FolioControl 'Notebook (Markdown)'
        if ($ToCode -ge 30) { Find-FolioControl 'Reading guide (HTML)' }
        Find-FolioControl 'References (RIS)' -Tap
        if ($ToCode -ge 28) { Find-FolioControl 'References (BibTeX)' -Tap }
        if ($ToCode -ge 34) { Find-FolioControl 'Review references' -Tap }
        Find-FolioControl 'Choose file'
        if ($ToCode -ge 34) { Find-FolioControl 'Back' -Tap }
    } else {
        Find-FolioControl 'Export Markdown' -Tap
        Find-FolioControl 'Export to Markdown'
    }
    Find-FolioControl 'Cancel' -Tap
    Find-FolioControl 'Meteor showers' -Tap
    Find-FolioControl 'Article note' -Tap
    Find-FolioControl 'Stars at dawn #upgrade'
}
if ($FromCode -ge 45) {
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
    Find-FolioControl 'Explore' -Tap
    Find-FolioControl 'Show filters' -Tap -IfVisible
    if ($Phase -eq 'seed') {
        Find-FolioControl 'With images' -Tap
        Find-FolioControl 'Set as default' -Tap
    }
    Find-FolioControl 'Forget defaults'
    Find-FolioControl 'With images' -Checked
    if ($Phase -eq 'verify') {
        Find-FolioControl 'Browse topics' -Tap
        Find-FolioControl 'Category or source' -Tap
        Enter-FolioText 'literature'
        Find-FolioControl 'Books & literature' -Tap
        Find-FolioControl 'Search Books & literature'
        if ($ToCode -ge 47) {
            Find-FolioControl 'Start here' -Tap
            Find-FolioControl 'Reset start category'
            adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
            Find-FolioControl 'Explore' -Tap
            Find-FolioControl 'Search Books & literature'
            Find-FolioControl 'Show filters' -Tap -IfVisible
            Find-FolioControl 'With images' -Checked
            Find-FolioControl 'Reset start category' -Tap
            Find-FolioControl 'Start here'
        }
        Find-FolioControl 'Browse topics' -Tap
        Find-FolioControl 'All categories' -Tap
        Find-FolioControl 'All sources'
        Find-FolioControl 'Forget defaults'
        Find-FolioControl 'With images' -Checked
    }
}
