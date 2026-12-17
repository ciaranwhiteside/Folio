# Use a real wrapper with a deliberately incomplete dependency set.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/native-symbols.ps1"
$tables = @{
    app = ConvertFrom-AndroidSymbols @'
  1: 00000000  0 FUNC GLOBAL DEFAULT UND read@LIBC
  2: 00000000  0 FUNC GLOBAL DEFAULT UND read
  3: 00000000  0 FUNC WEAK   DEFAULT UND optional
  4: 00001234  8 FUNC GLOBAL DEFAULT 12  entry
'@ 'app'
    libc = ConvertFrom-AndroidSymbols '1: 00001234 8 FUNC GLOBAL DEFAULT 12 read@@LIBC' 'libc'
    unrelated = ConvertFrom-AndroidSymbols '1: 00001234 8 FUNC GLOBAL DEFAULT 12 unrelated' 'unrelated'
}
if ($tables.app.Weak -ne 1 -or $tables.app.Imports.Count -ne 2) { throw 'Import count mismatch' }
$edges = @{ app='unrelated'; unrelated='libc' }
Test-AndroidImports $tables $edges 'app'
foreach ($invalid in 'read@LIBC_NEW','Read','unreachable') {
    if ($invalid -eq 'unreachable') { $edges.Remove('unrelated') }
    else { $null = $tables.app.Imports.Add($invalid) }
    try {
        Test-AndroidImports $tables $edges 'app'
        throw "Accepted invalid symbol fixture: $invalid"
    } catch {
        if (!$_.Exception.Message.StartsWith('Unresolved imports in app')) { throw }
        "Rejected symbol fixture: $invalid"
    }
    $null = $tables.app.Imports.Remove($invalid)
}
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
