# Supply the app image itself (Folio.app on macOS).
param([string]$Image, [string]$MediaReport, [string]$Package)
$ErrorActionPreference='Stop'
$windows = $env:OS -eq 'Windows_NT'
$bundle = if ($IsMacOS) { 'Folio.app' } else { 'Folio' }
if (!$Image) { $Image = "$PSScriptRoot/../desktop/build/compose/binaries/main/app/$bundle" }
$launcher = if ($windows) { 'Folio.exe' } elseif ($IsMacOS) { 'Contents/MacOS/Folio' } else { 'bin/Folio' }
$exe=(Resolve-Path -LiteralPath (Join-Path $Image $launcher)).Path
$work=Join-Path $PSScriptRoot "../build/runtime-$([guid]::NewGuid())"
$folder=New-Item -ItemType Directory -Path $work
$prior=$env:JAVA_TOOL_OPTIONS
try {
    Copy-Item -LiteralPath "$PSScriptRoot/../desktop/src/test/resources/fixture.webm" -Destination $folder.FullName
    $env:JAVA_TOOL_OPTIONS='-Duser.home="'+$folder.FullName+'" -Dfolio.verifyMedia="'+$folder.FullName+'"'
    $options = @{}
    if ($windows) { $options.WindowStyle = 'Hidden' }
    $process=Start-Process @options -FilePath $exe -ArgumentList '--verify-runtime' -PassThru -RedirectStandardOutput "$work/results.txt" -RedirectStandardError "$work/errors.txt"
    if(!$process.WaitForExit(90000)){
        $process.Kill()
        throw 'Runtime verification timed out'
    }
    $process.WaitForExit()
    $checks=Get-Content -LiteralPath "$work/results.txt"
    $checks
    if($process.ExitCode -ne 0){
        Get-Content -LiteralPath "$work/errors.txt" -Tail 30
        throw "Runtime check failed. Inspect $work/errors.txt"
    }
    $voice = if ($windows) { 'Windows narration' } else { 'System narration' }
    foreach($engine in 'SQLite FTS5','FFmpeg','WebM audio and video','Zstandard','XZ',$voice,'PDFBox rendering, text and search','Interactive runtime'){
        if($checks -notcontains "$engine OK"){throw "Missing runtime check for $engine"}
    }
    $media = Get-Content -Raw -LiteralPath "$work/media.json" | ConvertFrom-Json
    foreach ($lib in 'avcodec','avformat','avutil') {
        if (!$media.$lib.license -or !$media.$lib.configuration) { throw "Missing $lib metadata" }
    }
    if (!$media.decoders.Count -or $media.decodedWebM.Count -ne 2) { throw 'Missing codec inventory' }
    if ($media.decodedWebM[0] -ne 'opus' -or $media.decodedWebM[1] -ne 'vp8') {
        throw "Unexpected WebM streams $($media.decodedWebM)"
    }
    $media | Add-Member -NotePropertyName fixtureSHA256 -NotePropertyValue (Get-FileHash -LiteralPath "$work/fixture.webm").Hash
    if ($Package) {
        $media | Add-Member -NotePropertyName packageSHA256 -NotePropertyValue (Get-FileHash -LiteralPath $Package).Hash
    }
    if ($MediaReport) { $media | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $MediaReport -Encoding utf8 }
    Write-Output "FFmpeg $($media.version) with $($media.decoders.Count) decoders. Report in $work/media.json"
} finally {
    $env:JAVA_TOOL_OPTIONS=$prior
    if ($windows -and $process -and $process.HasExited) {
        & "$PSScriptRoot/clear-runtime-cache.ps1" -Run $folder.Name
    }
}
