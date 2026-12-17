# Use a fresh emulator. Refuse to replace any existing installation.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [ValidateRange(1,2100000000)][int]$FromCode = 22,
    [ValidateRange(1,2100000000)][int]$ToCode = 23
)
$ErrorActionPreference = 'Stop'
if ($ToCode -le $FromCode) { throw 'Target version must be newer' }
function Assert-TestDevice {
    $name = adb -s $Serial emu avd name | Select-Object -First 1
    if (!$name -or $name -notmatch '^FolioQA\d+$' -or
        (adb -s $Serial shell getprop sys.boot_completed) -ne '1') {
        throw 'Requires a booted FolioQA emulator'
    }
}
function Get-Preview([int]$Code) {
    $folder = Join-Path $PSScriptRoot "../Previews/Android-0.$Code"
    $apk = Join-Path $folder 'Folio.apk'
    $hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash
    if ((Get-Content -LiteralPath "$folder/SHA256SUMS.txt") -notcontains "$hash  Folio.apk") {
        throw "Checksum mismatch for $apk"
    }
    return $apk
}
$old = Get-Preview $FromCode
$new = Get-Preview $ToCode
Assert-TestDevice
$packages = adb -s $Serial shell pm list packages -u
if ($LASTEXITCODE -or !$packages -or $packages -contains 'package:io.folio.reader') {
    throw 'Use a fresh device without Folio data'
}
foreach ($phase in 'seed','verify') {
    Assert-TestDevice
    $result = if ($phase -eq 'seed') {
        adb -s $Serial install $old
    } else {
        adb -s $Serial install -r $new
    }
    if ($LASTEXITCODE -or $result -notcontains 'Success') { throw "Install failed ($phase) $result" }
    & "$PSScriptRoot/test-preview-upgrade.ps1" -Serial $Serial -Phase $phase -FromCode $FromCode -ToCode $ToCode
}
Write-Output "Verified upgrade $FromCode to $ToCode"
