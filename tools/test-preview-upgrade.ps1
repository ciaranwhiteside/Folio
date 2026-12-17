# Run against a dedicated, fresh test AVD. Leave the upgraded app and test note for inspection.
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('seed','verify')][string]$Phase,
    [ValidateRange(1,2100000000)][int]$FromCode = 35,
    [ValidateRange(1,2100000000)][int]$ToCode = 36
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
function Find-FolioControl([string]$Label, [switch]$Tap) {
    for ($attempt = 0; $attempt -lt 5; $attempt++) {
        Start-Sleep -Milliseconds 350
        $dump = adb -s $Serial shell uiautomator dump /data/local/tmp/folio-upgrade.xml
        if ($dump -notmatch 'dumped to') { continue }
        $xml = [xml](adb -s $Serial exec-out cat /data/local/tmp/folio-upgrade.xml)
        foreach ($node in $xml.SelectNodes('//node[@package="io.folio.reader"]')) {
            if ($node.text -ne $Label -and $node.'content-desc' -ne $Label) { continue }
            if ($Tap) {
                if ($node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') { throw 'Invalid bounds' }
                $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
                $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
                adb -s $Serial shell input tap $x $y
            }
            Write-Output "Found $Label"
            return
        }
    }
    throw "Missing $Label"
}
function Enter-FolioText([string]$Value) {
    # Wait for the IME and avoid dropping key events during Compose recomposition.
    Start-Sleep -Milliseconds 800
    foreach ($ch in $Value.ToCharArray()) {
        $key = if ($ch -eq ' ') { '%s' } elseif ($ch -eq '#') { "'#'" } else { "$ch" }
        adb -s $Serial shell input text $key
        if ($LASTEXITCODE) { throw 'Text input failed' }
    }
}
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
    Enter-FolioText 'Perseids at dawn #upgrade'
    Find-FolioControl 'Perseids at dawn #upgrade'
    Find-FolioControl 'Save note' -Tap
    Start-Sleep -Seconds 1
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
}
Find-FolioControl 'Saved' -Tap
Find-FolioControl '#upgrade' -Tap
Find-FolioControl 'Perseids at dawn #upgrade'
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
        Find-FolioControl 'Perseids at dawn #upgrade'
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
    Find-FolioControl 'Perseids at dawn #upgrade'
}
