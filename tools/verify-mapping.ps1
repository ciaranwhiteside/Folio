param(
    [Parameter(Mandatory)][string]$Package,
    [Parameter(Mandatory)][string]$Mapping
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    if ($Package.EndsWith('.aab')) {
        $entry = $zip.GetEntry('BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map')
        if (!$entry) { throw 'Missing bundle mapping' }
        $stream = $entry.Open()
        try { $expected = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
        finally { $stream.Dispose() }
        if ((Get-FileHash -LiteralPath $Mapping).Hash -ne $expected) { throw "Wrong release mapping for $Package" }
    } else {
        $header = Get-Content -LiteralPath $Mapping -TotalCount 16
        $ids = @($header -match '^# pg_map_id: [0-9a-f]{64}$')
        if ($ids.Count -ne 1) { throw 'Missing or ambiguous R8 mapping ID' }
        $id = $ids[0].Split(' ')[-1]
        # R8 hashes the bytes following the pg_map_hash line, including original line endings.
        $hashLines = @($header -match '^# pg_map_hash: SHA-256 [0-9a-f]{64}$')
        if ($hashLines.Count -ne 1) { throw 'Missing or ambiguous R8 mapping hash' }
        $map = [IO.File]::OpenRead((Resolve-Path -LiteralPath $Mapping).Path)
        try {
            foreach ($line in $header) {
                do { $byte = $map.ReadByte() } while ($byte -ge 0 -and $byte -ne 10)
                if ($line -eq $hashLines[0]) { break }
            }
            if ((Get-FileHash -InputStream $map -Algorithm SHA256).Hash -ne $hashLines[0].Split(' ')[-1]) {
                throw 'Damaged preview mapping'
            }
        } finally { $map.Dispose() }
        $dex = $zip.GetEntry('classes.dex')
        if (!$dex -or $dex.Length -gt 64MB) { throw 'Missing or oversized primary DEX' }
        $reader = [IO.BinaryReader]::new($dex.Open())
        try { $data = [Text.Encoding]::ASCII.GetString($reader.ReadBytes([int]$dex.Length)) }
        finally { $reader.Dispose() }
        if ($data -cnotmatch ('~~R8\{[^\x00]{0,2048}"pg-map-id":"' + $id + '"')) {
            throw "Wrong preview mapping for $Package"
        }
    }
} finally { $zip.Dispose() }
