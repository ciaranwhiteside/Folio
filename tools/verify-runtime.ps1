# Supply the app image itself (Folio.app on macOS).
param([string]$Image)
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
    $env:JAVA_TOOL_OPTIONS='-Duser.home="'+$folder.FullName+'"'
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
    foreach($engine in 'SQLite FTS5','FFmpeg','Zstandard','XZ',$voice,'PDFBox rendering, text and search','Interactive runtime'){
        if($checks -notcontains "$engine OK"){throw "Missing runtime check for $engine"}
    }
} finally {
    $env:JAVA_TOOL_OPTIONS=$prior
}
