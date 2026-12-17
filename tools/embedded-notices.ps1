$noticePattern = '^(?:(LICENSE|NOTICE|COPYING|COPYRIGHT|AUTHORS|THIRD[-_]?PARTY(?:NOTICES)?)(\.(txt|md|LGPLv2\.1|zentus))?|.+\.LICENSE)$'

$nativePattern = '^(node|.+\.(exe|dll|jnilib|dylib|so(\.\d+)*))$'

function Confirm-JarNotices($Component, $Rows, $Binaries) {
    $stream = $Component.Open()
    try {
        $archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Read)
        try {
            $sources = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
            $paths = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
            foreach ($entry in $archive.Entries) {
                if ($entry.Name -match $nativePattern) {
                    $records = @($Binaries | Where-Object { $_.Entry -ceq $entry.FullName })
                    if (!$paths.Add($entry.FullName) -or $records.Count -ne 1 -or
                        $records[0].Bytes -cne [string]$entry.Length) {
                        throw "Invalid native inventory in $($Component.Name) for $($entry.FullName)"
                    }
                    $binary = $entry.Open()
                    try {
                        if ((Get-FileHash -InputStream $binary -Algorithm SHA256).Hash -ne $records[0].SHA256) {
                            throw "Native digest mismatch in $($Component.Name) for $($entry.FullName)"
                        }
                    } finally { $binary.Dispose() }
                }
                if ($entry.Name -notmatch $noticePattern) { continue }
                $matchesInTable = @($Rows | Where-Object { $_.Source -ceq $entry.FullName })
                if ($entry.Length -gt 2000000 -or !$sources.Add($entry.FullName) -or $matchesInTable.Count -ne 1) {
                    throw "Invalid embedded notice inventory in $($Component.Name) for $($entry.FullName)"
                }
                $text = $entry.Open()
                try {
                    if ((Get-FileHash -InputStream $text -Algorithm SHA256).Hash -ne $matchesInTable[0].SHA256) {
                        throw "Embedded notice mismatch in $($Component.Name) for $($entry.FullName)"
                    }
                } finally { $text.Dispose() }
            }
            if ($sources.Count -ne $Rows.Count) { throw "Unexpected notice source in $($Component.Name)" }
            if ($paths.Count -ne $Binaries.Count) { throw "Unexpected native record in $($Component.Name)" }
        } finally { $archive.Dispose() }
    } finally { $stream.Dispose() }
}
