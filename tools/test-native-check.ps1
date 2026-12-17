# Exercise failure cases on tiny copies of the headers. Never modify the APK.
param([Parameter(Mandatory)][string]$Package)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$source=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
$folder=Join-Path $PSScriptRoot "../build/native-check/$([Guid]::NewGuid())"
[void][IO.Directory]::CreateDirectory($folder)
try {
    $cases=[ordered]@{
        'missing-abi'='Missing native library x86/'
        'missing-lib'='Missing native library arm64-v8a/libzim.so'
        'wrong-machine'='Wrong ELF target'
        'duplicate'='Duplicate library'
        'no-load'='No load segments'
    }
    foreach($case in $cases.Keys) {
        $path=Join-Path $folder "$case.apk"
        $file=[IO.File]::Open($path,[IO.FileMode]::CreateNew)
        try {
            $zip=[IO.Compression.ZipArchive]::new($file,[IO.Compression.ZipArchiveMode]::Create)
            try {
                foreach($entry in $source.Entries) {
                    $name=$entry.FullName
                    if($name -notmatch '^lib/[^/]+/[^/]+\.so$'){continue}
                    if($case -eq 'missing-abi' -and $name.StartsWith('lib/x86/')){continue}
                    $target=$name -eq 'lib/arm64-v8a/libzim.so'
                    if($target -and $case -eq 'missing-lib'){continue}
                    $inputStream=$entry.Open()
                    try { $bytes=([IO.BinaryReader]::new($inputStream)).ReadBytes(8192) }
                    finally { $inputStream.Dispose() }
                    if($target -and $case -eq 'wrong-machine'){$bytes[18]=62}
                    if($target -and $case -eq 'no-load'){$bytes[56]=0;$bytes[57]=0}
                    if($target -and $case -eq 'duplicate'){$null=$zip.CreateEntry($name)}
                    $outputStream=$zip.CreateEntry($name).Open()
                    try { $outputStream.Write($bytes,0,$bytes.Length) }
                    finally { $outputStream.Dispose() }
                }
            } finally { $zip.Dispose() }
        } finally { $file.Dispose() }
        $failure=$null
        try { & "$PSScriptRoot/check-native.ps1" -Package $path | Out-Null }
        catch { $failure=$_.Exception.Message }
        if(!$failure -or !$failure.Contains($cases[$case])) { throw "Unexpected result for $case ($failure)" }
        Write-Output "Rejected $case"
    }
} finally { $source.Dispose() }
