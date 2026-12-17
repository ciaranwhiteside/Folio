# Run only with the disposable offline test emulator and debug APKs.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial, [switch]$TestNotifications)
$ErrorActionPreference = 'Stop'
$phases = @('backoff','restoreBackoff','empty','seed')
if ($TestNotifications) { $phases += 'alerts' }
$phases += 'explore','resume','cancel','empty','seed','explore','resume','blocked','retry','empty'
foreach ($phase in $phases) {
    $name = adb -s $Serial emu avd name | Select-Object -First 1
    if (!$name -or $name -notmatch '^FolioQA\d+$' -or
        (adb -s $Serial shell getprop sys.boot_completed) -ne '1') {
        throw 'Requires a booted FolioQA test emulator'
    }
    adb -s $Serial shell am force-stop io.folio.reader
    if ($LASTEXITCODE) { throw "Force-stop failed before $phase" }
    $result = adb -s $Serial shell am instrument -w -e restartPhase $phase -e class io.folio.reader.TransferRestartTest io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    if ($LASTEXITCODE -or $result -notcontains 'OK (1 test)' -or
        ($result -match 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed')) {
        $result
        throw "Failed transfer phase $phase"
    }
    Write-Output "Passed transfer phase $phase"
}
