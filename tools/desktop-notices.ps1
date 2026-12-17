param(
    [string]$Image,
    [string]$Destination,
    [switch]$Verify
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/embedded-notices.ps1"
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
$metadata = "$root/desktop/build/reports/provenance"
$resolved = @{}
foreach ($row in Import-Csv "$metadata/dependencies.tsv" -Delimiter "`t" -Encoding UTF8) {
    if ($row.SHA256 -notmatch '^[0-9a-f]{64}$' -or $resolved.ContainsKey($row.SHA256)) {
        throw "Invalid or ambiguous dependency digest for $($row.Artifact)"
    }
    $resolved[$row.SHA256] = $row
}
$parents = @{}
if ($IsMacOS) {
    $originalPaths = @{}
    foreach ($item in Import-Csv "$metadata/originals.tsv" -Delimiter "`t" -Encoding UTF8) {
        $originalPaths[$item.SHA256] = $item.Path
    }
    . "$PSScriptRoot/mac-jar.ps1"
}
foreach ($parentRow in Import-Csv "$metadata/parents.tsv" -Delimiter "`t" -Encoding UTF8) {
    if ($parents.ContainsKey($parentRow.Coordinate)) { throw 'Ambiguous parent metadata' }
    $parents[$parentRow.Coordinate] = $parentRow
}
function Read-Declaration($Row, $Chain) {
    if (!$Row.Pom) {
        if ($Row.Coordinate -like 'project *') { return 'Project build' }
        return 'Missing POM'
    }
    if ($Row.Pom -notmatch '^[0-9a-f]{64}\.pom$') { throw 'Invalid metadata filename' }
    $path = Join-Path $metadata $Row.Pom
    if ((Get-FileHash -LiteralPath $path).Hash -ne $Row.Pom.Substring(0,64)) { throw 'POM hash mismatch' }
    $settings = [Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $reader = [Xml.XmlReader]::Create($path, $settings)
    $doc = [Xml.XmlDocument]::new()
    try { $doc.Load($reader) } finally { $reader.Dispose() }
    if ($Chain.Count) {
        $actual = "$($doc.project.groupId):$($doc.project.artifactId):$($doc.project.version)"
        if ($actual -cne $Row.Coordinate) { throw "Parent coordinate mismatch for $($Row.Coordinate)" }
    }
    $declared = foreach ($item in $doc.project.licenses.license) {
        if ($item.name) { "$($item.name) $($item.url)".Trim() }
    }
    if ($declared) {
        if ($Chain.Count) { return "Parent declaration: $($declared -join ' | ')" }
        return "Declared: $($declared -join ' | ')"
    }
    $parent = $doc.project.parent
    if ($parent.artifactId) {
        $coordinate = "$($parent.groupId):$($parent.artifactId):$($parent.version)"
        $next = $parents[$coordinate]
        if (!$next) { return "Check parent $coordinate" }
        if ($Chain.Count -ge $parents.Count) { throw 'Circular parent metadata' }
        $Chain.Add("$coordinate [$($next.Pom.Substring(0,64))]")
        return Read-Declaration $next $Chain
    }
    return 'No direct declaration'
}
$graphics = Import-Csv "$metadata/graphics.tsv" -Delimiter "`t"
$hasIcu = Test-Path -LiteralPath "$imageRoot/$jars/icudtl.dat"
$nativeRows = @(foreach ($item in $graphics) {
    if ($item.Entry -eq 'META-INF/MANIFEST.MF') { continue }
    if ($item.Entry -notmatch '^[a-zA-Z0-9_.-]+$') { throw 'Invalid graphics filename' }
    # Linux and macOS packages can omit the separate ICU data file. Windows requires it.
    if (($IsLinux -or $IsMacOS) -and !$hasIcu -and $item.Entry -eq 'icudtl.dat') { continue }
    $path = "$imageRoot/$jars/$($item.Entry)"
    $installed = Get-FileHash -LiteralPath $path
    if ($IsMacOS -and $item.Entry.EndsWith('.dylib') -and $installed.Hash -ne $item.SHA256) {
        # jpackage signs Mach-O files. Compare payloads without touching the bundle.
        $original = "$metadata/original.dylib"
        if ((Get-FileHash $original).Hash -ne $item.SHA256) { throw 'Original Skiko digest mismatch' }
        codesign --verify --strict $path
        if ($LASTEXITCODE) { throw 'Invalid bundled Skiko signature' }
        . "$PSScriptRoot/macho.ps1"
        if ((Get-FolioMachPayload $original) -ne (Get-FolioMachPayload $path)) { throw 'Skiko payload changed' }
        $item.SHA256 = $installed.Hash
    }
    if ($installed.Hash -ne $item.SHA256) { throw "Graphics content mismatch for $($item.Entry)" }
    $item
})
$expectedGraphics = if (($IsLinux -or $IsMacOS) -and !$hasIcu) { 2 } else { 3 }
if ($nativeRows.Count -ne $expectedGraphics) { throw 'Incomplete graphics inventory' }
$filtered = @(Import-Csv "$metadata/windows-native.tsv" -Delimiter "`t")
$binaries = [Collections.Generic.List[object]]::new()
$inventory = @(foreach ($jar in Get-ChildItem -LiteralPath "$imageRoot/$jars" -Filter '*.jar' -File | Sort-Object Name) {
    $zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        $n = 0
        foreach ($entry in $zip.Entries) {
            if ($entry.Name -notmatch $noticePattern) { continue }
            if ($entry.Length -gt 2000000) { throw "Oversize notice in $($jar.Name)" }
            $n++
            # Never use an archive-controlled path as an output filename.
            Add-Notice $jar.Name $entry.FullName "$($jar.BaseName)-$n.txt" $entry.Open()
        }
        $digest = (Get-FileHash -LiteralPath $jar.FullName).Hash
        $row = $resolved[$digest]
        if (!$row -and $jar.Name -like 'skiko-awt-runtime-all-*.jar') {
            $manifest = $zip.GetEntry('META-INF/MANIFEST.MF')
            if (!$manifest -or @($zip.Entries | Where-Object Name).Count -ne 1) { throw 'Unexpected Skiko contents' }
            $stream = $manifest.Open()
            try { $hash = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '') }
            finally { $stream.Dispose() }
            if ($hash -ne ($graphics | Where-Object Entry -eq 'META-INF/MANIFEST.MF').SHA256) { throw 'Skiko manifest mismatch' }
            $row = $resolved.Values | Where-Object Coordinate -like 'org.jetbrains.skiko:skiko-awt-runtime-all:*'
        }
        if (!$row -and $IsMacOS) {
            $artifact = $jar.Name -replace '-[a-f0-9]{16,32}\.jar$','.jar'
            # AndroidX and JetBrains both ship runtime-desktop at the same version.
            # Only a unique content match identifies a component.
            $verified = @()
            $errorsFound = @()
            foreach ($candidate in $resolved.Values | Where-Object Artifact -ceq $artifact) {
                try {
                    Confirm-FolioMacJar $zip $originalPaths[$candidate.SHA256] $candidate.SHA256
                    $verified += $candidate
                } catch { $errorsFound += $_.Exception.Message }
            }
            if ($verified.Count -ne 1) { throw "Expected one content match for $artifact. $errorsFound" }
            $row = $verified[0]
        }
        if (!$row) { throw "Unrecognized JAR $($jar.Name). Rebuild :desktop:createDistributable." }
        $origin = $row.SHA256
        $variant = @($filtered | Where-Object PackagedSHA256 -eq $digest)
        $native = @($zip.Entries | Where-Object Name -Match $nativePattern)
        if ($variant.Count) {
            if ($variant.Count -ne 1 -or $native.Count -ne 1 -or $native[0].FullName -cne $variant[0].NativeEntry -or
                $row.Coordinate -ne $variant[0].Coordinate) { throw "Unexpected native variant $($jar.Name)" }
            $origin = $variant[0].OriginalSHA256
        }
        foreach ($binary in $native) {
            $stream = $binary.Open()
            try { $binaryHash = [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '') }
            finally { $stream.Dispose() }
            if ($variant.Count -and $variant[0].NativeSHA256 -ne $binaryHash) {
                throw "Native digest mismatch for $($binary.FullName)"
            }
            $binaries.Add([pscustomobject]@{
                Coordinate=$row.Coordinate; Component=$jar.Name; Entry=$binary.FullName
                Bytes=$binary.Length; SHA256=$binaryHash
            })
        }
        $chain = [Collections.Generic.List[string]]::new()
        $declaration = Read-Declaration $row $chain
        [pscustomobject]@{
            Component=$jar.Name; SHA256=$digest; EmbeddedNotices=$n
            OriginalSHA256=$origin; Coordinate=$row.Coordinate; Artifact=$row.Artifact; PomSHA256=($row.Pom -replace '\.pom$','')
            LicenseMetadata=$declaration; ParentMetadata=($chain -join " -> ")
        }
    } finally { $zip.Dispose() }
})
$sha.Dispose()
$pins = Import-Csv -LiteralPath "$PSScriptRoot/desktop-license-sources.csv"
foreach ($pin in $pins) {
    if ($pin.Coordinate -notin $inventory.Coordinate) { throw "Stale notice pin for $($pin.Coordinate)" }
    $file = Join-Path "$root/desktop/src/main/resources/notices" $pin.File
    if ((Get-FileHash -LiteralPath $file).Hash -ne $pin.SHA256) { throw "Notice pin mismatch for $($pin.File)" }
}
$project = @($inventory | Where-Object Coordinate -eq 'project :desktop')
if ($project.Count -ne 1) { throw 'Missing desktop project JAR' }
$zip = [IO.Compression.ZipFile]::OpenRead((Join-Path "$imageRoot/$jars" $project[0].Component))
try {
    foreach ($pin in $pins | Sort-Object File -Unique) {
        $entry = $zip.GetEntry("notices/$($pin.File)")
        if (!$entry) { throw "Missing in-app notice $($pin.File)" }
        $stream = $entry.Open()
        try {
            if ((Get-FileHash -InputStream $stream -Algorithm SHA256).Hash -ne $pin.SHA256) {
                throw "In-app notice mismatch for $($pin.File)"
            }
        } finally { $stream.Dispose() }
        $target = Join-Path $Destination $pin.File
        if (!$Verify) { Copy-Item -LiteralPath "$root/desktop/src/main/resources/notices/$($pin.File)" -Destination $target }
        if ((Get-FileHash -LiteralPath $target).Hash -ne $pin.SHA256) { throw "Packaged notice mismatch for $($pin.File)" }
    }
} finally { $zip.Dispose() }
if ($inventory.Count -ne $resolved.Count -or
    @($inventory.OriginalSHA256 | Sort-Object -Unique).Count -ne $resolved.Count) {
    throw 'Packaged JARs do not match the complete runtime dependency set'
}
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
Confirm-Table $nativeRows 'Graphics.csv'
if (!$binaries.Count) { throw 'Native inventory is empty' }
Confirm-Table $binaries 'NativeEntries.csv'
if ($filtered.Count) {
    if ($filtered.Count -ne 2 -or @($filtered | Where-Object { $_.PackagedSHA256 -notin $inventory.SHA256 }).Count) {
        throw 'Incomplete Windows native filtering inventory'
    }
    Confirm-Table $filtered 'WindowsLibraries.csv'
}
Confirm-Table $inventory 'Components.csv'
Confirm-Table $records 'Notices.csv'
Confirm-Table $pins 'Sources.csv'
$unresolved = @($inventory | Where-Object {
    $_.LicenseMetadata -notmatch '^(Declared:|Parent declaration:|Project build$)'
})
foreach ($item in $unresolved) {
    Write-Warning "$($item.Coordinate) has incomplete metadata: $($item.LicenseMetadata)"
}
$missing = @($inventory | Where-Object { !$_.EmbeddedNotices })
Write-Output "$($inventory.Count) JARs, $($records.Count) notices, $($missing.Count) JARs without recognized embedded notices"
