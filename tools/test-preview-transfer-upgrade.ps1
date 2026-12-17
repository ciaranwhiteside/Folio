# Use only on a fresh offline disposable emulator. No network requests are required.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [switch]$IncludeReader,
    [int]$FromCode = 46,
    [int]$ToCode = 47
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-controls.ps1"
. "$PSScriptRoot/preview-artifacts.ps1"
$root = Split-Path $PSScriptRoot -Parent
$probe = "$root/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
$runner = 'io.folio.reader.test/io.folio.reader.PreviewTransferProbe'
function Assert-OfflinePreviewDevice {
    if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
        (adb -s $Serial shell getprop sys.boot_completed) -ne '1' -or
        !((adb -s $Serial shell dumpsys connectivity) -match '^\s*Active default network:\s*none\s*$')) {
        throw 'Requires a booted offline disposable FolioQA emulator'
    }
}
function Invoke-TransferProbe([string]$Phase) {
    Assert-OfflinePreviewDevice
    adb -s $Serial shell am force-stop io.folio.reader
    $result = adb -s $Serial shell am instrument -w -e phase $Phase $runner
    if ($LASTEXITCODE -or $result -notcontains "INSTRUMENTATION_RESULT: verified=$Phase" -or
        $result -notcontains 'INSTRUMENTATION_CODE: -1') { throw "Probe failed: $result" }
    "Verified transfer data: $Phase"
}
if ($ToCode -le $FromCode -or !(Test-Path -LiteralPath $probe)) { throw 'Check versions and build the test probe first' }
Assert-OfflinePreviewDevice
$packages = adb -s $Serial shell pm list packages -u
if ($LASTEXITCODE -or !$packages -or ($packages -match '^package:io\.folio\.reader(\.test)?$')) {
    throw 'Requires a fresh emulator without Folio or its tests'
}
foreach ($code in $FromCode,$ToCode) {
    Assert-OfflinePreviewDevice
    $apk = Get-FolioPreview $code
    $result = if ($code -eq $ToCode) {
        adb -s $Serial install -r $apk
    } else {
        adb -s $Serial install $apk
    }
    if ($LASTEXITCODE -or $result -notcontains 'Success') { throw "Failed to install $apk ($result)" }
    Assert-FolioInstalled $Serial $apk
    "Installed $code"
    if ($code -eq $FromCode) {
        $result = adb -s $Serial install $probe
        if ($LASTEXITCODE -or $result -notcontains 'Success') { throw "Probe install failed ($result)" }
        if (!((adb -s $Serial shell pm list instrumentation) -like "instrumentation:$runner *")) {
            throw 'Rebuild the instrumentation APK with -PpreviewProbe=true'
        }
        if ($IncludeReader) {
            & "$PSScriptRoot/test-preview-upgrade.ps1" -Serial $Serial -Phase seed -FromCode $FromCode -ToCode $ToCode
        }
        Invoke-TransferProbe seed
    } else {
        Invoke-TransferProbe paused
        if ($IncludeReader) {
            & "$PSScriptRoot/test-preview-upgrade.ps1" -Serial $Serial -Phase verify -FromCode $FromCode -ToCode $ToCode
            Invoke-TransferProbe paused
        }
    }
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
    Find-FolioControl 'Paused · Manage transfers' -Tap
    Find-FolioControl 'Polar archive'
    Find-FolioControl '2.0 MB saved · 50.0 MB total'
    Find-FolioControl 'Wait for an unmetered connection'
    if ($code -eq $FromCode) {
        Invoke-TransferProbe paused
    } else {
        Find-FolioControl 'Resume' -Tap
        Find-FolioControl 'Waiting for a connection'
        Invoke-TransferProbe resumed
        adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
        Find-FolioControl 'Waiting for a connection · Manage transfers' -Tap
        Find-FolioControl 'Unmetered only'
        Find-FolioControl '2.0 MB saved · 50.0 MB total'
        Find-FolioControl 'Cancel' -Tap
        Find-FolioControl 'Cancel transfer' -Tap
        Find-FolioControl 'Queue empty'
        Invoke-TransferProbe cancelled
    }
}
