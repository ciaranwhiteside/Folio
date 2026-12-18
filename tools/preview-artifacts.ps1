# Resolve the precise standalone revision readers received before full staging resumed.
function Get-FolioPreview {
    param(
        [Parameter(Mandatory)][ValidateRange(1,2100000000)][int]$Code,
        [string]$Directory = "$PSScriptRoot/../Previews"
    )
    $folder = Join-Path $Directory "Android-0.$Code"
    if (Test-Path -LiteralPath $folder) {
        $path = Join-Path $folder 'Folio.apk'
        $lines = @(Get-Content -LiteralPath "$folder/SHA256SUMS.txt" -ErrorAction Stop |
            Where-Object { $_ -match '  Folio\.apk$' })
        if ($lines.Count -ne 1 -or $lines[0] -notmatch '^([a-f0-9]{64})  Folio\.apk$') {
            throw "Expected one universal APK digest for $folder"
        }
        $expected = $Matches[1]
    } else {
        $revision, $expected = switch ($Code) {
            38 { '0.38-r2'; 'D6D28FA3B56432D0422B3B55622E6203BF3D087C8DAB9EFCD3D3A4AEEE4DB243' }
            39 { '0.39'; '910EE52EA614FDA0DEA14320C1C97A267E25C3B4E9C7DEE630C002035AD3A9B8' }
            40 { '0.40-r2'; '5B67336152266FCDA72C1C633DD218A4FB460D0257B434A24F46E6F10456E83A' }
            default { throw "Missing staged preview for version code $Code" }
        }
        $path = Join-Path $Directory "Folio-$revision-universal.apk"
    }
    $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256 -ErrorAction Stop).Hash
    if ($actual -ne $expected) { throw "Checksum mismatch for $path" }
    return $path
}

function Assert-FolioInstalled {
    param([string]$Serial, [string]$Apk)
    $hash = (Get-FileHash -LiteralPath $Apk -Algorithm SHA256 -ErrorAction Stop).Hash
    $path = adb -s $Serial shell pm path io.folio.reader
    if ($LASTEXITCODE -or @($path).Count -ne 1 -or $path -notmatch '^package:(/data/app/[^\s]+/base\.apk)$') {
        throw 'Expected one installed Folio APK'
    }
    $installed = adb -s $Serial shell sha256sum $Matches[1]
    if ($LASTEXITCODE -or $installed -notmatch "^$hash\s") { throw 'Installed bytes differ' }
}

function Assert-FolioArmPayload([string]$Universal, [string]$Arm64, [switch]$ReleaseSigned) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    function Get-PayloadHashes([string]$Path, [bool]$Filter) {
        $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Path).Path)
        try {
            foreach ($entry in $zip.Entries) {
                # The verified v1 signature covers the complete ABI-specific entry list.
                if ($ReleaseSigned -and $entry.FullName -cmatch '^META-INF/(FOLIO\.(SF|RSA)|MANIFEST\.MF)$') { continue }
                if ($Filter -and $entry.FullName -cmatch '^lib/(?!arm64-v8a/)') { continue }
                $stream = $entry.Open()
                try {
                    (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash + ' ' + $entry.FullName
                } finally { $stream.Dispose() }
            }
        } finally { $zip.Dispose() }
    }
    $expected = @(Get-PayloadHashes $Universal (!$ReleaseSigned))
    $actual = @(Get-PayloadHashes $Arm64 $false)
    if (!$expected.Count -or !$actual.Count -or (Compare-Object $expected $actual -CaseSensitive)) {
        throw "APK payloads differ: $Universal and $Arm64"
    }
}
