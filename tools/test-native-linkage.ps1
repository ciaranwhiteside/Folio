# Use a real wrapper with a deliberately incomplete dependency set.
$ErrorActionPreference = 'Stop'
$build = "$PSScriptRoot/../app/build"
$row = Import-Csv "$build/reports/native-inventory.tsv" -Delimiter "`t" |
    Where-Object path -CEQ 'base/lib/arm64-v8a/libzim_wrapper.so'
if (!$row) { throw 'Missing ARM64 wrapper fixture' }
$temp = Join-Path ([IO.Path]::GetTempPath()) "folio-linkage-$([Guid]::NewGuid())"
$dir = 'intermediates/stripped_native_libs/release/stripReleaseDebugSymbols/out/lib/arm64-v8a'
$file = "$temp/$dir/libzim_wrapper.so"
$inventory = "$temp/reports/native-inventory.tsv"
try {
    $null = [IO.Directory]::CreateDirectory("$temp/reports")
    $null = [IO.Directory]::CreateDirectory("$temp/$dir")
    [IO.File]::Copy("$build/$dir/libzim_wrapper.so", $file)
    foreach ($case in 'Unresolved dependency','Changed binary') {
        if ($case -eq 'Changed binary') { $row.bundleEntrySha256 = '0' * 64 }
        $row | Export-Csv $inventory -Delimiter "`t"
        try {
            & "$PSScriptRoot/native-linkage.ps1" -Build $temp
            throw "Invalid linkage fixture accepted for $case"
        } catch {
            if (!$_.Exception.Message.StartsWith($case)) { throw }
            "Rejected fixture: $case"
        }
    }
} finally {
    [IO.File]::Delete($file)
    [IO.File]::Delete($inventory)
    if (Test-Path -LiteralPath $temp) {
        Get-ChildItem -LiteralPath $temp -Directory -Recurse | Sort-Object FullName -Descending |
            ForEach-Object { [IO.Directory]::Delete($_.FullName) }
        [IO.Directory]::Delete($temp)
    }
}
