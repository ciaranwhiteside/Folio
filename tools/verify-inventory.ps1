param(
    [string]$Package = "$PSScriptRoot/../app/build/outputs/bundle/release/app-release.aab",
    [switch]$Arm64Only
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$build = "$PSScriptRoot/../app/build"
$baseline = Get-Content -LiteralPath "$PSScriptRoot/../gradle/android-runtime.tsv"
$actual = Get-Content -LiteralPath "$build/reports/release-inventory.tsv"
$changes = Compare-Object -CaseSensitive $baseline $actual
if ($changes) {
    $changes | Format-Table -AutoSize | Out-String | Write-Warning
    throw 'Android runtime dependencies changed. Review release-inventory.tsv against gradle/android-runtime.tsv before packaging.'
}
& "$PSScriptRoot/verify-android-notices.ps1" -Package $Package
$merged = "$build/intermediates/merged_native_libs/release/mergeReleaseNativeLibs/out/lib"
$stripped = "$build/intermediates/stripped_native_libs/release/stripReleaseDebugSymbols/out/lib"
$expected = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
foreach ($row in (Import-Csv "$build/reports/native-inventory.tsv" -Delimiter "`t")) {
    if ($row.path -cnotmatch '^base/lib/([a-z0-9_-]+/[a-zA-Z0-9_.+-]+\.so)$') { throw "Invalid inventory path $($row.path)" }
    $key = $Matches[1]
    if ($Arm64Only -and !$key.StartsWith('arm64-v8a/')) { continue }
    if ((Get-FileHash -LiteralPath "$merged/$key").Hash -ne $row.aarEntrySha256) { throw "AAR mismatch at merge for $key" }
    if ((Get-FileHash -LiteralPath "$stripped/$key").Hash -ne $row.bundleEntrySha256) { throw "Bundle mismatch after stripping $key" }
    $expected.Add($key, $row.bundleEntrySha256)
}
$count = $expected.Count
if (!$count) { throw 'Empty inventory' }
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    foreach ($entry in $zip.Entries) {
        if (!$entry.FullName.EndsWith('.so')) { continue }
        $key = $entry.FullName -creplace '^(base/)?lib/', ''
        if (!$expected.ContainsKey($key)) { throw "Unexpected library $key" }
        $stream = $entry.Open()
        try {
            if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -ne $expected[$key]) { throw "Package mismatch for $key" }
        } finally { $stream.Dispose() }
        $null = $expected.Remove($key)
    }
    if ($expected.Count) { throw "Missing libraries $($expected.Keys)" }
    "Verified $count native libraries in $Package"
} finally { $zip.Dispose() }
& "$PSScriptRoot/native-linkage.ps1" -Build $build -Arm64Only:$Arm64Only
