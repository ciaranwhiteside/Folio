param([Parameter(Mandatory)][string]$Package)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = "$PSScriptRoot/.."
$prefix = if ($Package.EndsWith('.aab')) { 'base/assets/notices/' } else { 'assets/notices/' }
$expected = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
foreach ($row in (Import-Csv "$root/gradle/android-runtime.tsv" -Delimiter "`t")) {
    $null = $expected.Add($row.component)
}
$count = $expected.Count
if (!$count) { throw 'Missing Android runtime baseline' }
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    $entries = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName.StartsWith($prefix, [StringComparison]::Ordinal)) {
            $name = $entry.FullName.Substring($prefix.Length)
            if (!$entry.Name) { continue }
            if ($entries.ContainsKey($name)) { throw "Duplicate packaged notice: $name" }
            $entries.Add($name, $entry)
        }
    }
    $required = 'Apache-2.0.txt','GPL-3.0.txt','dmsans.txt','fraunces.txt','jsoup.txt','xz.txt','zstd-jni.txt'
    $files = @(Get-ChildItem -LiteralPath "$root/app/src/main/assets/notices" -File -Filter '*.txt' | ForEach-Object Name)
    foreach ($name in $required) {
        if ($name -cnotin $files) { throw "Missing source notice: $name" }
    }
    foreach ($name in $entries.Keys) {
        if ($name -cne 'runtime.txt' -and $name -cnotin $files) { throw "Unexpected packaged notice: $name" }
    }
    foreach ($name in $files) {
        $source = Get-Item -LiteralPath "$root/app/src/main/assets/notices/$name"
        if (!$entries.ContainsKey($name) -or !$source.Length -or $entries[$name].Length -ne $source.Length) {
            throw "Missing or incomplete notice: $name"
        }
        $stream = $entries[$name].Open()
        try {
            if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $source.FullName).Hash) {
                throw "Notice content changed in package: $name"
            }
        } finally { $stream.Dispose() }
    }
    if (!$entries.ContainsKey('runtime.txt')) { throw 'Missing Android library versions' }
    $reader = [IO.StreamReader]::new($entries['runtime.txt'].Open())
    try {
        $group = ''
        if ($reader.ReadLine() -cne 'External Android dependencies before code shrinking. Each group lists the module and version.') {
            throw 'Unexpected Android library versions header'
        }
        while ($null -ne ($line = $reader.ReadLine())) {
            if (!$line) { continue }
            if ($line -cmatch '^[\w.-]+$') { $group = $line; continue }
            if ($line -cnotmatch '^  (\S+) (\S+)$') { throw "Invalid version line: $line" }
            $id = "${group}:$($Matches[1]):$($Matches[2])"
            if (!$expected.Remove($id)) { throw "Unexpected or duplicate Android dependency: $id" }
        }
    } finally { $reader.Dispose() }
    if ($expected.Count) { throw "Missing Android dependencies: $($expected -join ', ')" }
    "Verified $($files.Count) notice files and $count Android dependency versions in $Package"
} finally { $zip.Dispose() }
