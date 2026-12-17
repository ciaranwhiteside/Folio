# Opt-in real download. Use only on an offline, disposable debug emulator.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-controls.ps1"
function Assert-OfflineFolio {
    if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
        (adb -s $Serial shell cmd connectivity airplane-mode) -ne 'enabled' -or
        !((adb -s $Serial shell dumpsys connectivity) -match '^\s*Active default network:\s*none\s*$')) {
        throw 'Requires an offline FolioQA emulator in airplane mode'
    }
}
function Test-ReconnectPhase([string]$Phase) {
    Assert-OfflineFolio
    $result = adb -s $Serial shell am instrument -w -e liveReconnect $Phase -e class 'io.folio.reader.TransferRestartTest#liveReconnect' io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    if ($LASTEXITCODE -or $result -notcontains 'OK (1 test)') { throw "Failed $Phase $result" }
    "Verified $Phase"
}
Assert-OfflineFolio
$fixture = "$PSScriptRoot/../build/climate.zim"
if ((Get-FileHash $fixture).Hash -ne 'DBCC313B4DD30CF7ABBB1E6481C493D82937262158EA97624CA879A0BCF98B67') {
    throw 'Expected the pinned October 2026 climate archive'
}
$prefix = New-TemporaryFile
try {
    $stream = [IO.File]::OpenRead((Resolve-Path $fixture))
    try {
        $reader = [IO.BinaryReader]::new($stream)
        [IO.File]::WriteAllBytes($prefix.FullName, $reader.ReadBytes(2000000))
    } finally { $stream.Dispose() }
    adb -s $Serial push $prefix.FullName /data/local/tmp/folio-climate-prefix
    if ($LASTEXITCODE) { throw 'Fixture push failed' }
} finally { Remove-Item -LiteralPath $prefix.FullName }
adb -s $Serial shell 'cat /data/local/tmp/folio-climate-prefix | run-as io.folio.reader sh -c "cat > cache/climate-prefix"'
if ($LASTEXITCODE) { throw 'Fixture staging failed' }
Test-ReconnectPhase seed
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Waiting for a connection · Manage transfers' -Tap
Find-FolioControl '2.0 MB saved · 12.1 MB total'
try {
    adb -s $Serial shell svc wifi enable
    $deadline = (Get-Date).AddMinutes(2)
    do {
        Start-Sleep 3
        $files = adb -s $Serial shell run-as io.folio.reader ls files/archives
        if ((Get-Date) -gt $deadline) { throw 'Download did not complete within two minutes' }
    } until ($files -match '\.zim$')
} finally {
    adb -s $Serial shell svc wifi disable
    Start-Sleep 4
}
Test-ReconnectPhase verify
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Search your library' -Tap
Enter-FolioText 'greenhouse'
Find-FolioControl '43 matches'
Find-FolioControl 'Greenhouse Effect' -Tap
Find-FolioControl 'Jump to position'
