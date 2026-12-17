# Capture a complete paginated feed for offline edition checks.
param([Parameter(Mandatory)][string]$Destination, [switch]$Fetch)
$ErrorActionPreference = 'Stop'
$target = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination)
$folder = $target
if (!(Test-Path -LiteralPath $target)) {
    if (!$Fetch) { throw "Missing catalog snapshot. Run tools/test-archives.ps1 -Fetch" }
    $folder = "$target-$([guid]::NewGuid()).part"
    New-Item -ItemType Directory -Path $folder | Out-Null
}
$offset = 0
do {
    $page = Join-Path $folder "$offset.xml"
    if ($folder -ne $target) {
        curl.exe -fsSL --proto '=https' --retry 2 --max-time 90 --max-filesize 8388608 "https://library.kiwix.org/catalog/v2/entries?count=250&start=$offset" -o $page
        if ($LASTEXITCODE) { throw "Catalog download failed at $offset" }
    }
    $xml = New-Object System.Xml.XmlDocument
    $xml.XmlResolver = $null
    $xml.Load($page)
    $feed = $xml.DocumentElement
    $count = @($feed.entry).Count
    if (!$offset) { $total = [int]$feed.totalResults }
    if ($total -lt 1 -or $total -gt 50000 -or [int]$feed.totalResults -ne $total -or
        [string]$feed.startIndex -ne "$offset" -or !$feed.entry -or $count -gt 500 -or
        $offset + $count -gt $total) { throw "Inconsistent catalog at $page" }
    $offset += $count
} while ($offset -lt $total)
if ($folder -ne $target) { [IO.Directory]::Move($folder, $target) }
Write-Output "Catalog replay ready ($offset entries)"
