# Compare the locally packaged preview to the app image before starting its test mode.
param([string]$Version = '0.48.0')
$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT' -or $Version -notmatch '^\d+\.\d+(\.\d+)?$') { throw 'Expected a Windows preview version' }
$root = Split-Path $PSScriptRoot -Parent
$image = Join-Path $root 'desktop/build/compose/binaries/main/app/Folio'
$package = Join-Path $root "Previews/Folio-Windows-$Version-x64.zip"
$hash = (Get-FileHash -LiteralPath $package).Hash
if ((Get-Content -LiteralPath "$package.sha256" -Raw).Trim() -ne "$hash  $(Split-Path $package -Leaf)") {
    throw 'Preview checksum mismatch'
}
$build = (Get-Item -LiteralPath "$root/build").FullName
$work = Join-Path $build "verify-windows-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $work | Out-Null
try {
    [IO.Compression.ZipFile]::ExtractToDirectory($package, $work)
    $copy = Join-Path $work 'Folio'
    . "$PSScriptRoot/windows-preview-version.ps1"
    Assert-FolioWindowsVersion $copy $Version
    $files = @(Get-ChildItem -LiteralPath $image -Recurse -File -Force)
    if (!$files.Count -or @(Get-ChildItem -LiteralPath $work -Recurse -File -Force).Count -ne $files.Count) {
        throw 'Preview file count mismatch'
    }
    foreach ($file in $files) {
        $relative = $file.FullName.Substring($image.Length + 1)
        $actual = Get-FileHash -LiteralPath (Join-Path $copy $relative)
        if ($actual.Hash -ne (Get-FileHash -LiteralPath $file.FullName).Hash) {
            throw "Unexpected packaged file $relative"
        }
    }
    Write-Output "Verified $($files.Count) packaged files"
    & "$PSScriptRoot/windows-notice-report.ps1" -Package $package -Report "$build/windows-$Version-notices.csv"
    & "$PSScriptRoot/desktop-notices.ps1" -Image $copy -Verify
    & "$PSScriptRoot/verify-runtime.ps1" -Image $copy -Package $package -MediaReport "$build/windows-$Version-media.json"
} finally {
    $dir = Get-Item -LiteralPath $work -Force
    if ($dir.Parent.FullName -ne $build -or $dir.FullName -ne $work -or
        ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        (Get-ChildItem -LiteralPath $work -Force -Recurse | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint })) {
        throw 'Unexpected verification directory'
    }
    Remove-Item -LiteralPath $dir.FullName -Recurse -Force
}
