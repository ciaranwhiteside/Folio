# Run once after the universal build, then again after the ARM64 preview build.
param(
    [Parameter(Mandatory)][ValidateSet('universal','arm64')][string]$Phase,
    [ValidateRange(2,2100000000)][int]$Code = 50,
    [string]$BuildTools = "$env:ANDROID_HOME/build-tools/37.0.0"
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$dest = "$root/Previews/Android-0.$Code"
. "$PSScriptRoot/preview-artifacts.ps1"
$previous = Get-FolioPreview ($Code - 1)
$output = "$root/app/build/outputs"
$apk = "$output/apk/preview/app-preview.apk"
function Get-PreviewCertificate([string]$Path) {
    $result = & "$BuildTools/apksigner.bat" verify --verbose --print-certs $Path
    if ($LASTEXITCODE -or !($result -match 'Verified using v2 scheme .*true')) { throw "Invalid signature $Path" }
    $digest = @($result -match '^(?:V2 Signer:|Signer #\d+) certificate SHA-256 digest: [a-fA-F0-9]{64}$')
    if ($digest.Count -ne 1) { throw "Expected one signer for $Path" }
    return ($digest[0] -split ' ')[-1]
}
function Confirm-Preview([string]$Path, [bool]$ArmOnly) {
    $meta = & "$BuildTools/aapt2.exe" dump badging $Path
    $versionName = if ($Code -eq 50) { '0.2.0-beta.2' } elseif ($Code -eq 49) { '0.2.0-beta.1' } elseif ($Code -eq 48) { '0.1.0-preview' } else { "0.$Code.0" }
    $expected = "package: name='io.folio.reader' versionCode='$Code' versionName='$versionName'"
    if ($LASTEXITCODE -or !($meta -like "$expected*")) { throw "Unexpected package or version in $Path" }
    $abis = $meta -match '^native-code:'
    if (!$abis -or !($abis -match 'arm64-v8a') -or
        ($ArmOnly -and ($abis -match 'x86')) -or (!$ArmOnly -and !($abis -match 'x86_64'))) {
        throw "Unexpected ABIs $abis"
    }
    if ((Get-PreviewCertificate $Path) -ne $certificate) { throw "Signer changed for $Path" }
    & "$BuildTools/zipalign.exe" -c -P 16 4 $Path
    if ($LASTEXITCODE) { throw "ZIP alignment failure in $Path" }
    & "$PSScriptRoot/verify-inventory.ps1" -Package $Path -Arm64Only:$ArmOnly | Out-Null
    & "$PSScriptRoot/check-native.ps1" -Package $Path -Arm64Only:$ArmOnly | Out-Null
    Write-Output "$Path verified $abis"
}
$certificate = Get-PreviewCertificate $previous
Confirm-Preview $apk ($Phase -eq 'arm64')
& "$PSScriptRoot/verify-mapping.ps1" $apk "$output/mapping/preview/mapping.txt"
if ($Phase -eq 'universal') {
    $bundle = "$output/bundle/release/app-release.aab"
    & "$PSScriptRoot/verify-inventory.ps1" -Package $bundle | Out-Null
    & "$PSScriptRoot/check-native.ps1" -Package $bundle | Out-Null
    & "$PSScriptRoot/verify-mapping.ps1" $bundle "$output/mapping/release/mapping.txt"
    $entries = jar tf $bundle
    if ($LASTEXITCODE -or ($entries -match '^META-INF/.*\.(RSA|DSA|EC)$')) { throw 'Expected unsigned bundle' }
    New-Item -ItemType Directory -Path $dest | Out-Null
    Copy-Item $apk "$dest/Folio.apk"
    Copy-Item $bundle "$dest/Folio-unsigned.aab"
    foreach ($variant in 'release','preview') {
        Copy-Item "$output/mapping/$variant/mapping.txt" "$dest/$variant-mapping.txt"
    }
} else {
    Confirm-Preview "$dest/Folio.apk" $false
    & "$PSScriptRoot/verify-mapping.ps1" "$dest/Folio.apk" "$dest/preview-mapping.txt"
    & "$PSScriptRoot/verify-mapping.ps1" "$dest/Folio-unsigned.aab" "$dest/release-mapping.txt"
    if ((Get-FileHash "$dest/preview-mapping.txt").Hash -ne (Get-FileHash "$output/mapping/preview/mapping.txt").Hash) {
        throw 'ARM64 and universal builds require different maps. Rebuild both from the same sources.'
    }
    if (Test-Path "$dest/Folio-arm64.apk") { throw 'ARM64 preview already staged' }
    Assert-FolioArmPayload "$dest/Folio.apk" $apk
    [IO.File]::Copy($apk, "$dest/Folio-arm64.apk")
    $hashes = foreach ($name in 'Folio-arm64.apk','Folio-unsigned.aab','Folio.apk') {
        "$((Get-FileHash -LiteralPath "$dest/$name" -Algorithm SHA256).Hash)  $name"
    }
    $hashes | Set-Content -LiteralPath "$dest/SHA256SUMS.txt" -Encoding ascii
    $hashes
}
