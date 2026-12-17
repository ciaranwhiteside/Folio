# Only extracted JavaCPP libraries in Folio's isolated Windows runtime test homes.
param([Parameter(Mandatory)][string]$Run)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../build'))
if ($Run -notmatch '^runtime-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$') { throw 'Invalid test run' }
$path = $root
foreach ($segment in '',$Run,'.javacpp','cache') {
    if ($segment) { $path = Join-Path $path $segment }
    if (!(Test-Path -LiteralPath $path -PathType Container)) { return }
    if ((Get-Item -LiteralPath $path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'Refusing linked cache directory'
    }
}
$results = Join-Path (Join-Path $root $Run) 'results.txt'
if (!(Test-Path -LiteralPath $results) -or (Get-Content -LiteralPath $results) -notcontains 'Interactive runtime OK') { return }
$items = Get-ChildItem -LiteralPath $path -Recurse -Force
if ($items | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }) { throw 'Linked cache entry' }
foreach ($file in $items) {
    if ($file.PSIsContainer -or $file.Extension -ne '.dll') { continue }
    if (!$file.FullName.StartsWith($path + [IO.Path]::DirectorySeparatorChar) -or
        $file.Directory.Name -ne 'windows-x86_64') { continue }
    Remove-Item -LiteralPath $file.FullName -Force
}
