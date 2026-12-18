# Run both phases on the same fresh FolioQA emulator. No production credentials needed.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
      [Parameter(Mandatory)][ValidateSet('seed','verify')][string]$Phase,
      [string]$Previous = "$PSScriptRoot/../Previews/v0.2.0-beta.1/Folio-0.2.0-beta.1-android-universal.apk",
      [string]$Candidate = "$PSScriptRoot/../Previews/beta50-signed/Folio.apk")
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-artifacts.ps1"
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
    (adb -s $Serial shell getprop sys.boot_completed) -ne '1') { throw 'Requires a booted FolioQA emulator' }
if ((Get-FileHash $Previous).Hash -ne 'fcd698a2df88a4415adbb039abe02ac529c00d052160dee6dcfe11d5b56be5ba') {
    throw 'Expected the public universal Android preview'
}
$install = @('install')
$apk = $Previous
if ($Phase -eq 'verify') {
    Assert-FolioInstalled $Serial $Previous
    $install += '-r'
    $apk = $Candidate
} else {
    $apps = adb -s $Serial shell pm list packages -u
    if ($LASTEXITCODE -or !$apps -or $apps -contains 'package:io.folio.reader') { throw 'Requires a clean emulator' }
}
$result = adb -s $Serial @install $apk
if ($LASTEXITCODE -or $result -notcontains 'Success') { throw "Install failed: $result" }
Assert-FolioInstalled $Serial $apk
& "$PSScriptRoot/test-preview-upgrade.ps1" -Serial $Serial -Phase $Phase -FromCode 49 -ToCode 50
