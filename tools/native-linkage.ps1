# Run after verify-inventory has matched the stripped files to the package.
param(
    [string]$Build = "$PSScriptRoot/../app/build",
    [string]$Sdk = $env:ANDROID_HOME,
    [switch]$Arm64Only
)
$ErrorActionPreference = 'Stop'
$config = Get-Content "$PSScriptRoot/../app/build.gradle.kts" -Raw
if ($config -notmatch 'ndkVersion\s*=\s*"([\d.]+)"') { throw 'Missing NDK version' }
$ndk = $Matches[1]
if ($config -notmatch 'minSdk\s*=\s*(\d+)') { throw 'Missing minimum API' }
$minSdk = [int]$Matches[1]
$exe = if ($env:OS -eq 'Windows_NT') { 'llvm-readelf.exe' } else { 'llvm-readelf' }
$tools = @(Get-Item "$Sdk/ndk/$ndk/toolchains/llvm/prebuilt/*/bin/$exe")
if ($tools.Count -ne 1) { throw "Expected one $exe in Android NDK $ndk" }
$elf = $tools[0].FullName
. "$PSScriptRoot/native-symbols.ps1"
$sysroot = Join-Path (Split-Path (Split-Path $elf)) 'sysroot/usr/lib'
$triples = @{
    'arm64-v8a'='aarch64-linux-android'; 'armeabi-v7a'='arm-linux-androideabi'
    'x86'='i686-linux-android'; 'x86_64'='x86_64-linux-android'
}
$symbols = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
$dependencies = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
$folder = "$Build/intermediates/stripped_native_libs/release/stripReleaseDebugSymbols/out/lib"
$system = 'libc.so','libdl.so','liblog.so','libm.so'
$files = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
$rows = Import-Csv "$Build/reports/native-inventory.tsv" -Delimiter "`t" | Where-Object {
    !$Arm64Only -or $_.path.StartsWith('base/lib/arm64-v8a/')
}
foreach ($row in $rows) {
    if ($row.path -cnotmatch '^base/lib/([a-z0-9_-]+/[\w.+-]+\.so)$') { throw "Bad path $($row.path)" }
    $files.Add($Matches[1], $row.component)
}
if (!$files.Count) { throw 'Empty native library set' }
$report = foreach ($row in $rows) {
    $key = $row.path.Substring('base/lib/'.Length)
    $abi,$name = $key.Split('/')
    $path = Join-Path $folder $key
    if ((Get-FileHash -LiteralPath $path).Hash -ne $row.bundleEntrySha256) { throw "Changed binary: $key" }
    # Dump the raw section because some x86 objects use two-byte note alignment.
    $lines = & $elf -d -x .note.android.ident $path
    if ($LASTEXITCODE) { throw "Cannot inspect $key" }
    $soname = ''
    $needed = @()
    $hex = ''
    foreach ($line in $lines) {
        if ($line -match '\(SONAME\).*\[([^\]]+)\]') { $soname = $Matches[1] }
        if ($line -match '\(NEEDED\)') {
            if ($line -notmatch '\[([^\]]+)\]') { throw "Unreadable dependency in $key" }
            $dep = $Matches[1]
            if ($dep -cnotin $system -and !$files.ContainsKey("$abi/$dep")) {
                throw "Unresolved dependency $dep in $key"
            }
            $needed += $dep
        }
        if ($line -match '^\s*0x[\da-f]+\s+((?:[\da-f]{8}\s+){1,4})') {
            $hex += $Matches[1] -replace '\s',''
        }
    }
    if ($soname -cne $name) { throw "SONAME mismatch for $key ($soname)" }
    if (!$needed.Count) { throw "No dependency information in $key" }
    if ($hex.Length -lt 304 -or !$hex.StartsWith('080000008400000001000000416e64726f696400')) {
        throw "Unexpected Android build note in $key"
    }
    [byte[]]$note = for ($i = 40; $i -lt 304; $i += 2) { [Convert]::ToByte($hex.Substring($i,2),16) }
    $api = [BitConverter]::ToUInt32($note,0)
    if (!$api -or $api -gt $minSdk) { throw "Native API $api exceeds supported range for $key" }
    $revision = [Text.Encoding]::ASCII.GetString($note,4,64).Split([char]0)[0]
    $buildId = [Text.Encoding]::ASCII.GetString($note,68,64).Split([char]0)[0]
    if ($revision -notmatch '^[\w.-]+$' -or $buildId -notmatch '^[\w.-]+$') { throw "Invalid NDK note in $key" }
    $symbols[$key] = Read-AndroidSymbols $elf $path
    $dependencies[$key] = foreach ($dep in $needed) {
        $provider = "$abi/$dep"
        if ($dep -cin $system -and !$symbols.ContainsKey($provider)) {
            $symbols[$provider] = Read-AndroidSymbols $elf "$sysroot/$($triples[$abi])/$minSdk/$dep"
        }
        $provider
    }
    @($key,$row.component,$row.bundleEntrySha256,$api,$revision,$buildId,($needed -join ','),
        $symbols[$key].Imports.Count,$symbols[$key].Weak) -join "`t"
}
foreach ($key in $files.Keys) { Test-AndroidImports $symbols $dependencies $key }
$suffix = if ($Arm64Only) { '-arm64' } else { '' }
$header = "library`tcomponent`tsha256`tapi`tndk`tndkBuild`tneeded`trequiredImports`tweakImports"
@($header) + $report | Set-Content "$Build/reports/linkage$suffix-inventory.tsv" -Encoding UTF8
"Verified Android linkage and build notes for $($files.Count) libraries"
