# Compare redistributable components to the source companion for 0.1.
param([string]$Previous = "$PSScriptRoot/../Previews/signed-0.1/Folio-0.1-preview-android-universal.apk",
      [string]$Folder = "$PSScriptRoot/../Previews/v0.2.0-beta.2")
$ErrorActionPreference = 'Stop'
function Get-ArchiveInventory($Path, $Pattern) {
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $Path).Path)
    try {
        foreach ($entry in $zip.Entries) {
            if ($entry.Name -and $entry.FullName -cmatch $Pattern) {
                $stream = $entry.Open()
                try { "$((Get-FileHash -InputStream $stream).Hash) $($entry.FullName)" }
                finally { $stream.Dispose() }
            }
        }
    } finally { $zip.Dispose() }
}
if ((Get-FileHash $Previous).Hash -ne 'b2409dedd1ad8d82e0e5fa7e2dd87d03a3a83adc0ee4e9d90e12bdcc0c8355ac') { throw 'Wrong baseline' }
$pattern = '^(lib/|assets/notices/)'
$old = @(Get-ArchiveInventory $Previous $pattern)
$new = @(Get-ArchiveInventory "$Folder/Folio-0.2.0-beta.2-android-universal.apk" $pattern)
if (!$old.Count -or (Compare-Object $old $new -CaseSensitive)) { throw 'Review changed Android native code and notices' }
$components = @(Import-Csv "$PSScriptRoot/../docs/credits/Components.csv" | Where-Object Coordinate -NotLike 'project *')
$expected = @($components | ForEach-Object { "$($_.SHA256.ToUpperInvariant()) Folio/app/$($_.Component)" })
$files = @(Get-ArchiveInventory "$Folder/Folio-0.2.0-beta.2-windows-x64.zip" '^Folio/app/.*\.jar$')
$external = @($files | Where-Object { $_ -cnotmatch ' Folio/app/(desktop|shared-jvm)-[0-9a-f]+\.jar$' })
if ($files.Count -ne $external.Count+2 -or (Compare-Object $expected $external -CaseSensitive)) {
    throw 'Review changed Windows dependencies before redistribution'
}
$previousWindows = "$PSScriptRoot/../Previews/v0.1.0-preview/Folio-0.1-preview-windows-x64.zip"
if ((Get-FileHash $previousWindows).Hash -ne '7240cbbf5c575c38d7f8ac79f67e3fbbe4e493a053f9062c2ec2ebe881615704') { throw 'Wrong Windows baseline' }
$runtime = @(Get-ArchiveInventory $previousWindows '^Folio/runtime/')
$candidate = @(Get-ArchiveInventory "$Folder/Folio-0.2.0-beta.2-windows-x64.zip" '^Folio/runtime/')
if (!$runtime.Count -or (Compare-Object $runtime $candidate -CaseSensitive)) { throw 'Review changed Java runtime' }
"Matched $($new.Count) Android native and notice files, $($external.Count) external Windows JARs and $($runtime.Count) runtime files"
