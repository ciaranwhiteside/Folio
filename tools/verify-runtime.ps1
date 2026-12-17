# Test the native dependencies inside a Windows app image using a disposable home directory.
param([string]$Image = "$PSScriptRoot/../desktop/build/compose/binaries/main/app/Folio")
$ErrorActionPreference='Stop'
$exe=(Resolve-Path -LiteralPath (Join-Path $Image 'Folio.exe')).Path
$work=Join-Path $PSScriptRoot "../build/runtime-$([guid]::NewGuid())"
$folder=New-Item -ItemType Directory -Path $work
$prior=$env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_TOOL_OPTIONS='-Duser.home="'+$folder.FullName+'"'
    $process=Start-Process -FilePath $exe -ArgumentList '--verify-runtime' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$work/results.txt" -RedirectStandardError "$work/errors.txt"
    if(!$process.WaitForExit(90000)){
        $process.Kill()
        throw 'Runtime verification timed out'
    }
    $checks=Get-Content -LiteralPath "$work/results.txt"
    $checks
    if($process.ExitCode -ne 0){throw "Runtime check failed. Inspect $work/errors.txt"}
    foreach($engine in 'SQLite FTS5','FFmpeg','Zstandard','Windows narration','PDFBox rendering, text and search','Interactive runtime'){
        if($checks -notcontains "$engine OK"){throw "Missing runtime check for $engine"}
    }
} finally {
    $env:JAVA_TOOL_OPTIONS=$prior
}
