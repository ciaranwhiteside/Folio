# Run only on a disposable Folio QA emulator with the debug and instrumentation APKs installed.
param([Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
$name = adb -s $Serial emu avd name | Select-Object -First 1
if ($name -notmatch '^FolioQA[0-9]+$') { throw 'Expected a disposable FolioQA emulator' }
function Invoke-TransferPhase([string]$Phase) {
    $result = adb -s $Serial shell am instrument -w -e class io.folio.reader.LargeTransferTest -e largeTransfer $Phase io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    $code = $LASTEXITCODE
    $result
    if ($code -ne 0 -or $result -notcontains 'OK (1 test)') { throw "Failed transfer phase $Phase" }
}
Invoke-TransferPhase interrupt
adb -s $Serial shell am force-stop io.folio.reader
if ($LASTEXITCODE) { throw 'Failed to stop Folio' }
$part = adb -s $Serial shell run-as io.folio.reader ls -l no_backup/test-large-transfer.part
if ($LASTEXITCODE -or $part -notmatch '\s2149580923\s') { throw "Unexpected checkpoint $part" }
$part
Invoke-TransferPhase resume
