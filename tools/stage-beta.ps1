#requires -Version 7.4
# Run locally after package-android.ps1 has staged both verified variants.
param([string]$BuildTools = "$env:ANDROID_HOME/build-tools/37.0.0", [switch]$ResumeSigned)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$source = "$root/Previews/Android-0.50"
$signed = "$root/Previews/beta50-signed"
$dir = "$root/Previews/v0.2.0-beta.2"
$windows = "$root/Previews/Folio-Windows-0.50.0-x64.zip"
if ((Test-Path $dir) -or ((Test-Path $signed) -and !$ResumeSigned)) { throw 'Beta already staged' }
. "$PSScriptRoot/preview-artifacts.ps1"
$hashes = Get-Content "$source/SHA256SUMS.txt"
$names = @('Folio.apk','Folio-arm64.apk')
if (@(Get-ChildItem $source -File -Filter '*.apk').Count -ne 2) { throw 'Unexpected APK count' }
foreach ($name in $names) {
    $apk = "$source/$name"
    if ($hashes -notcontains "$((Get-FileHash $apk).Hash)  $name") { throw "Digest mismatch for $name" }
    $meta = & "$BuildTools/aapt2.exe" dump badging $apk
    if ($LASTEXITCODE -or !($meta -like "package: name='io.folio.reader' versionCode='50' versionName='0.2.0-beta.2'*") -or
        ($meta -match 'application-debuggable|application-testOnly')) { throw "Unexpected metadata for $name" }
    & "$PSScriptRoot/check-native.ps1" -Package $apk -Arm64Only:($name -eq 'Folio-arm64.apk')
    & "$PSScriptRoot/verify-inventory.ps1" -Package $apk -Arm64Only:($name -eq 'Folio-arm64.apk')
}
Assert-FolioArmPayload "$source/Folio.apk" "$source/Folio-arm64.apk"
$report = Get-Content "$root/build/windows-0.50.0-media.json" -Raw | ConvertFrom-Json
if ($report.packageSHA256 -ne (Get-FileHash $windows).Hash) { throw 'Unverified Windows build' }
if (!$ResumeSigned) {
    & "$PSScriptRoot/sign-android.ps1" -InputDirectory $source -OutputDirectory $signed -BuildTools $BuildTools
}
foreach ($name in $names) {
    $result = & "$BuildTools/apksigner.bat" verify --print-certs "$signed/$name"
    $signers = @($result -match 'certificate SHA-256 digest:')
    if ($LASTEXITCODE -or $signers.Count -ne 1 -or $signers[0] -notmatch 'digest: 2af4952f573060f870af5393d70e7efb4563c23338ab0614d25ff210bf99fdf8$') {
        throw "Public preview signing identity changed for $name"
    }
    $meta = & "$BuildTools/aapt2.exe" dump badging "$signed/$name"
    if ($LASTEXITCODE -or !($meta -like "package: name='io.folio.reader' versionCode='50' versionName='0.2.0-beta.2'*")) { throw 'Wrong signed build' }
    Assert-FolioArmPayload "$source/$name" "$signed/$name" -ReleaseSigned
}
New-Item -ItemType Directory $dir | Out-Null
Copy-Item "$signed/Folio.apk" "$dir/Folio-0.2.0-beta.2-android-universal.apk"
Copy-Item "$signed/Folio-arm64.apk" "$dir/Folio-0.2.0-beta.2-android-arm64.apk"
Copy-Item $windows "$dir/Folio-0.2.0-beta.2-windows-x64.zip"
Get-ChildItem $dir -File | Sort-Object Name | ForEach-Object {
    "$((Get-FileHash $_.FullName).Hash.ToLowerInvariant())  $($_.Name)"
} | Set-Content "$dir/SHA256SUMS.txt" -Encoding ascii
