# Compose's MacJarSignFileCopyingProcessor rewrites ZIP containers when signing.
# Pin the input file and check the full entry set, ignoring ZIP compression and dates.
function Confirm-FolioMacJar($Packaged, [string]$Original, [string]$Expected) {
    if ((Get-FileHash -LiteralPath $Original).Hash -ne $Expected) { throw "Original JAR changed: $Original" }
    $source = [IO.Compression.ZipFile]::OpenRead($Original)
    $entries = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    try {
        foreach ($entry in $source.Entries) {
            if ($entry.Name) { $entries.Add($entry.FullName,$entry) }
        }
        foreach ($entry in $Packaged.Entries) {
            if (!$entry.Name) { continue }
            $key = $entry.FullName
            if (!$entries.ContainsKey($key)) { throw "Unexpected JAR entry: $key in $Original" }
            $input = $entries[$key].Open()
            $output = $entry.Open()
            try {
                $before = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($input))
                $after = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($output))
            } finally { $input.Dispose(); $output.Dispose() }
            if ($before -ne $after) {
                if ($key -notmatch '\.(dylib|jnilib)$') { throw "JAR payload changed: $key in $Original" }
                $temp = [IO.Path]::GetTempFileName()
                try {
                    [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$temp,$true)
                    codesign --verify --strict $temp
                    if ($LASTEXITCODE) { throw "Invalid native signature: $key" }
                    Write-Host "Signed native entry $key ($before -> $after)"
                } finally { Remove-Item -LiteralPath $temp }
            }
            [void]$entries.Remove($key)
        }
        if ($entries.Count) { throw "Missing JAR entries in $Original : $($entries.Keys | Select-Object -First 3)" }
    } finally { $source.Dispose() }
}
