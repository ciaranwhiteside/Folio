# Run against a dedicated, fresh test AVD. Leave the upgraded app and test note for inspection.
param(
    [Parameter(Mandatory)][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('seed','verify')][string]$Phase,
    [ValidateRange(1,2100000000)][int]$FromCode = 20,
    [ValidateRange(1,2100000000)][int]$ToCode = 21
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
    adb -s $Serial shell input text 'Perseids%sat%sdawn%s#upgrade'
    Find-FolioControl 'Perseids at dawn #upgrade'
    Find-FolioControl 'Save note' -Tap
    Start-Sleep -Seconds 1
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
}
Find-FolioControl 'Saved' -Tap
Find-FolioControl '#upgrade' -Tap
Find-FolioControl 'Perseids at dawn #upgrade'
if ($Phase -eq 'verify') {
    Find-FolioControl 'Export Markdown' -Tap
    Find-FolioControl 'Export to Markdown'
    Find-FolioControl 'Cancel' -Tap
    Find-FolioControl 'Meteor showers' -Tap
    Find-FolioControl 'Article note' -Tap
    Find-FolioControl 'Perseids at dawn #upgrade'
}
