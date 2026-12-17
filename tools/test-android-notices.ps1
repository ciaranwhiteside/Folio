# Build notice-only fixtures. Never open a signed package for writing.
param([Parameter(Mandatory)][string]$Package)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$source = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
$cases = [ordered]@{
    duplicate = 'Duplicate packaged notice: jsoup.txt'
    unknown = 'Unexpected packaged notice: unknown.txt'
    header = 'Unexpected Android library versions header'
    altered = 'Notice content changed in package: jsoup.txt'
    missing = 'Missing or incomplete notice: xz.txt'
    version = 'Unexpected or duplicate Android dependency:*'
    omitted = 'Missing Android dependencies:*'
}
$extension = [IO.Path]::GetExtension($Package)
$prefix = if ($extension -eq '.aab') { 'base/assets/notices/' } else { 'assets/notices/' }
try {
    foreach ($case in $cases.Keys) {
        $path = Join-Path ([IO.Path]::GetTempPath()) "folio-$([Guid]::NewGuid())$extension"
        $zip = [IO.Compression.ZipFile]::Open($path, 'Create')
        try {
            try {
                if ($case -eq 'unknown') { $null = $zip.CreateEntry("${prefix}unknown.txt") }
                if ($case -eq 'duplicate') { $null = $zip.CreateEntry("${prefix}jsoup.txt") }
                foreach ($item in $source.Entries) {
                    if (!$item.FullName.StartsWith($prefix)) { continue }
                    if ($case -eq 'missing' -and $item.Name -eq 'xz.txt') { continue }
                    $inputStream = $item.Open()
                    $out = $zip.CreateEntry($item.FullName).Open()
                    try {
                        if (($case -eq 'altered' -and $item.Name -eq 'jsoup.txt') -or
                            ($case -eq 'header' -and $item.Name -eq 'runtime.txt')) {
                            $out.WriteByte($inputStream.ReadByte() -bxor 1)
                        }
                        if ($item.Name -eq 'runtime.txt' -and $case -in 'version','omitted') {
                            $reader = [IO.StreamReader]::new($inputStream)
                            try { $text = $reader.ReadToEnd() } finally { $reader.Dispose() }
                            $line = [regex]'(?m)^  \S+ \S+'
                            $replacement = if ($case -eq 'version') { '  unknown 0.0' } else { '' }
                            $data = [Text.Encoding]::UTF8.GetBytes($line.Replace($text, $replacement, 1))
                            $out.Write($data, 0, $data.Length)
                        } else { $inputStream.CopyTo($out) }
                    } finally { $inputStream.Dispose(); $out.Dispose() }
                }
            } finally { $zip.Dispose() }
            try {
                & "$PSScriptRoot/verify-android-notices.ps1" -Package $path
                throw "Accepted invalid fixture: $case"
            } catch {
                if ($_.Exception.Message -notlike $cases[$case]) { throw }
                "Rejected $case notice fixture"
            }
        } finally { [IO.File]::Delete($path) }
    }
} finally { $source.Dispose() }
