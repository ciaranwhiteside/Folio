# Evidence for review, not a determination of distribution rights.
param(
    [string]$Package = "$PSScriptRoot/../Previews/Folio-Windows-0.49.0-x64.zip",
    [string]$Report = "$PSScriptRoot/../build/windows-notice-review.csv"
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/embedded-notices.ps1"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$packageHash = (Get-FileHash -LiteralPath $Package).Hash
if ((Get-Content -LiteralPath "$Package.sha256" -Raw).Trim() -ne "$packageHash  $(Split-Path $Package -Leaf)") {
    throw 'Preview checksum mismatch'
}
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    $entries = @{}
    foreach ($entry in $zip.Entries) {
        if ($entries.ContainsKey($entry.FullName)) { throw "Duplicate ZIP entry $($entry.FullName)" }
        $entries[$entry.FullName] = $entry
    }
    function Read-NoticeTable([string]$Name) {
        $reader = [IO.StreamReader]::new($entries["Folio/Notices/$Name"].Open())
        try { $reader.ReadToEnd() | ConvertFrom-Csv } finally { $reader.Dispose() }
    }
    function Confirm-PackagedFile([string]$Name, [string]$Digest) {
        $stream = $entries[$Name].Open()
        try {
            if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -ne $Digest) {
                throw "Content mismatch in $Name"
            }
        } finally { $stream.Dispose() }
    }
    $components = @(Read-NoticeTable 'Components.csv')
    $notices = @(Read-NoticeTable 'Notices.csv')
    $binaries = @(Read-NoticeTable 'NativeEntries.csv')
    foreach ($binary in $binaries) {
        if ($binary.Component -cnotin $components.Component) { throw "Unknown native component $($binary.Component)" }
    }
    $pins = @()
    # Previews through 0.36 predate the release-tagged source inventory.
    if ($entries.ContainsKey('Folio/Notices/Sources.csv')) {
        $pins = @(Read-NoticeTable 'Sources.csv')
        $expected = Import-Csv -LiteralPath "$PSScriptRoot/desktop-license-sources.csv"
        if (Compare-Object $expected $pins -Property Coordinate,File,SHA256,Source) {
            throw 'Release notice source inventory mismatch'
        }
        foreach ($pin in $pins) {
            if ($pin.Coordinate -notin $components.Coordinate) { throw "Stale notice pin for $($pin.Coordinate)" }
            Confirm-PackagedFile "Folio/Notices/$($pin.File)" $pin.SHA256
        }
    }
    $jars = @($entries.Keys | Where-Object { $_ -match '^Folio/app/[^/]+\.jar$' })
    if (!$components.Count -or $jars.Count -ne $components.Count -or
        ($components.Component | Sort-Object -Unique).Count -ne $components.Count) {
        throw 'Incomplete or duplicate component inventory'
    }
    $texts = @{}
    foreach ($notice in $notices) {
        if ($notice.Component -cne 'Folio' -and $notice.Component -cnotin $components.Component) {
            throw "Unknown notice component $($notice.Component)"
        }
        Confirm-PackagedFile "Folio/Notices/$($notice.File)" $notice.SHA256
        if ($notice.Component -eq 'Folio') {
            $local = Join-Path "$PSScriptRoot/../app/src/main/assets/notices" $notice.File
            if ($notice.File -notmatch '^[a-zA-Z0-9.-]+\.txt$' -or
                (Get-FileHash -LiteralPath $local).Hash -ne $notice.SHA256) {
                throw "Unrecognized supplemental text $($notice.File)"
            }
            $texts[$notice.File] = $notice.SHA256
        }
    }
    $rows = foreach ($component in $components) {
        $jar = $component.Component
        if ("Folio/app/$jar" -notin $jars) { throw "Unknown JAR $jar" }
        Confirm-PackagedFile "Folio/app/$jar" $component.SHA256
        $embedded = @($notices | Where-Object Component -eq $jar)
        if ($embedded.Count -ne [int]$component.EmbeddedNotices) { throw "Notice count mismatch for $jar" }
        $native = @($binaries | Where-Object Component -CEQ $jar)
        foreach ($binary in $native) {
            if ($binary.Coordinate -cne $component.Coordinate) { throw "Native coordinate mismatch for $jar" }
        }
        Confirm-JarNotices $entries["Folio/app/$jar"] $embedded $native
        $metadata = $component.LicenseMetadata
        $text = ''
        $status = 'Review external declaration'
        if ($embedded.Count) { $status = 'Embedded notices' }
        elseif ($metadata -eq 'Project build') { $status = 'Project module' }
        elseif ($metadata.Contains(' | ')) { $status = 'Review multiple declarations' }
        elseif ($metadata -match '^(Declared:|Parent declaration:) ((The )?Apache (Software )?License, Version |Apache[- ])2\.0 https?://www\.apache\.org/licenses/LICENSE-2\.0(\.txt)?$') {
            $text = 'Apache-2.0.txt'
        } elseif ($component.Coordinate -eq 'org.tukaani:xz:1.13' -and $metadata -match '^Declared: 0BSD ') {
            $text = 'xz.txt'
        } elseif ($component.Coordinate -eq 'com.github.luben:zstd-jni:1.6.0-2' -and $metadata -match '^Declared: BSD 2-Clause License ') {
            $text = 'zstd-jni.txt'
        }
        if ($text) {
            if (!$texts.ContainsKey($text)) { throw "Missing packaged text $text" }
            $status = 'Supplemental text'
        }
        $matched = @($pins | Where-Object Coordinate -eq $component.Coordinate)
        if ($matched.Count) { $status = 'Release-tagged text' }
        [pscustomobject]@{
            Coordinate = $component.Coordinate
            Artifact = $component.Artifact
            Evidence = $status
            TextFiles = if ($text) { $text } else { (@($embedded) + $matched).File -join ' | ' }
            TextSHA256 = if ($text) { $texts[$text] } else { (@($embedded) + $matched).SHA256 -join ' | ' }
            ReleaseSources = $matched.Source -join ' | '
            Declaration = $metadata
            JarSHA256 = $component.SHA256
            NativeEntries = $native.Count
            NativeBytes = if ($native.Count) { ($native | Measure-Object Bytes -Sum).Sum } else { 0 }
            PackageSHA256 = $packageHash
        }
    }
    $csvOptions = if ($PSVersionTable.PSVersion.Major -lt 6) { @{NoTypeInformation=$true} } else { @{} }
    $rows | Export-Csv -LiteralPath $Report @csvOptions -Encoding UTF8
    $rows | Group-Object Evidence | Select-Object Count,Name
} finally { $zip.Dispose() }
