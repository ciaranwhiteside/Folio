param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
$name = adb -s $Serial emu avd name | Select-Object -First 1
if (!$name -or $name -notmatch '^FolioQA\d+$') { throw 'Requires a disposable FolioQA emulator' }
$remote = '/sdcard/Download/Folio-guide.epub'
adb -s $Serial shell test -e $remote
if ($LASTEXITCODE -ne 1) { throw 'Use a fresh emulator without a previous guide' }
$result = adb -s $Serial shell am instrument -w -e exportGuide yes -e class io.folio.reader.NotebookFlowTest#exportEpubGuide io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
if ($LASTEXITCODE -or !($result -match '^OK \(1 test\)')) {
    Write-Output $result
    throw 'Android guide export failed'
}
adb -s $Serial pull $remote build/android-guide.epub
if ($LASTEXITCODE) { throw 'Could not retrieve Android guide' }
& ./gradlew.bat :desktop:validateAndroidGuide
if ($LASTEXITCODE) { throw 'Android guide verification failed' }
