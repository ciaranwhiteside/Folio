param(
    [string]$Image,
    [string]$Destination,
    [switch]$Verify
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$bundle = if ($IsMacOS) { 'Folio.app' } else { 'Folio' }
if (!$Image) { $Image = "$root/desktop/build/compose/binaries/main/app/$bundle" }
$imageRoot = (Resolve-Path -LiteralPath $Image).Path
$jars = if ($IsMacOS) { 'Contents/app' } elseif ($env:OS -eq 'Windows_NT') { 'app' } else { 'lib/app' }
# Keep additional files outside signed macOS bundles.
if (!$Destination) {
    $Destination = if ($IsMacOS) { Join-Path (Split-Path $imageRoot -Parent) 'Notices' } else { "$imageRoot/Notices" }
}
if (!$Verify) { New-Item -ItemType Directory -Force -Path $Destination | Out-Null }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$sha = [Security.Cryptography.SHA256]::Create()
$records = [Collections.Generic.List[object]]::new()
function Add-Notice([string]$Component, [string]$Source, [string]$Name, [IO.Stream]$Stream) {
    try {
        $path = Join-Path $Destination $Name
        if (!$Verify) {
            $out = [IO.File]::Create($path)
            try { $Stream.CopyTo($out) } finally { $out.Dispose() }
        } else {
            $expected = [BitConverter]::ToString($sha.ComputeHash($Stream)).Replace('-', '')
        }
        $digest = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
        if ($Verify -and $expected -ne $digest) { throw "Notice content mismatch for $Component $Source" }
        $records.Add([pscustomobject]@{Component=$Component;Source=$Source;File=$Name;SHA256=$digest})
    } finally { $Stream.Dispose() }
}
foreach ($name in 'Apache-2.0.txt','jsoup.txt','zstd-jni.txt','xz.txt') {
    Add-Notice 'Folio' "app/src/main/assets/notices/$name" $name ([IO.File]::OpenRead("$root/app/src/main/assets/notices/$name"))
}
$inventory = @(foreach ($jar in Get-ChildItem -LiteralPath "$imageRoot/$jars" -Filter '*.jar' -File | Sort-Object Name) {
    $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        $n = 0
        foreach ($entry in $zip.Entries) {
            if ($entry.Name -notmatch '^(?:(LICENSE|NOTICE|COPYING|COPYRIGHT|AUTHORS|THIRD[-_]?PARTY(?:NOTICES)?)(\.(txt|md|LGPLv2\.1|zentus))?|.+\.LICENSE)$') { continue }
            if ($entry.Length -gt 2000000) { throw "Oversize notice in $($jar.Name)" }
            $n++
            # Never use an archive-controlled path as an output filename.
            Add-Notice $jar.Name $entry.FullName "$($jar.BaseName)-$n.txt" $entry.Open()
        }
        [pscustomobject]@{Component=$jar.Name;SHA256=(Get-FileHash -LiteralPath $jar.FullName).Hash;EmbeddedNotices=$n}
    } finally { $zip.Dispose() }
})
$sha.Dispose()
if (!$inventory.Count -or $records.Count -le 4) { throw 'No packaged JAR notices found' }
function Confirm-Table($Rows, $Name) {
    $path = Join-Path $Destination $Name
    $csvOptions = if ($PSVersionTable.PSVersion.Major -lt 6) { @{NoTypeInformation=$true} } else { @{} }
    if (!$Verify) { $Rows | Export-Csv -LiteralPath $path @csvOptions -Encoding UTF8; return }
    $actual = Import-Csv -LiteralPath $path
    if (Compare-Object ($Rows | ConvertTo-Csv @csvOptions) ($actual | ConvertTo-Csv @csvOptions)) {
        throw "Inventory mismatch in $Name"
    }
}
Confirm-Table $inventory 'Components.csv'
Confirm-Table $records 'Notices.csv'
$missing = @($inventory | Where-Object { !$_.EmbeddedNotices })
Write-Output "$($inventory.Count) JARs, $($records.Count) notices, $($missing.Count) JARs without recognized embedded notices"
