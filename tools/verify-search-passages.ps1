# Use a fresh offline FolioQA emulator with the debug app and instrumentation APKs.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
$name = adb -s $Serial emu avd name | Select-Object -First 1
if (!$name -or $name -notmatch '^FolioQA\d+$') { throw 'Expected a disposable FolioQA emulator' }
$fixture = 'files/archives/noindex91.zim'
node tools/make-index-fixture.cjs
if ($LASTEXITCODE) { throw 'Fixture verification failed' }
adb -s $Serial push build/noindex91.zim /data/local/tmp/noindex91.zim
if ($LASTEXITCODE) { throw 'Fixture transfer failed' }
adb -s $Serial shell run-as io.folio.reader mkdir -p files/archives
if ($LASTEXITCODE) { throw 'Archive directory unavailable' }
adb -s $Serial shell run-as io.folio.reader cp -n /data/local/tmp/noindex91.zim $fixture
if ($LASTEXITCODE) { throw 'Fixture installation failed' }
$hash = (Get-FileHash build/noindex91.zim).Hash
$installed = adb -s $Serial shell run-as io.folio.reader sha256sum $fixture
if ($LASTEXITCODE -or $installed -notmatch "^$hash ") { throw 'Unexpected archive on emulator' }
foreach ($phase in 'lead','expanded','title','indexed','brief','comparison','restore') {
    $key = 'previewTap'
    $value = $phase
    $method = 'openLoadedPreview'
    if ($phase -in 'indexed','brief','comparison') {
        $key = 'indexPassage'
        $value = 'yes'
        $method = 'openIndexedPassage'
    }
    if ($phase -eq 'restore') {
        adb -s $Serial shell am force-stop io.folio.reader
        if ($LASTEXITCODE) { throw 'Force stop failed' }
        $method = 'restoreComparison'
    }
    $test = "io.folio.reader.ArticleIndexTest#$method"
    $comparison = if ($phase -eq 'comparison') { 'yes' } elseif ($phase -eq 'brief') { 'brief' } else { 'no' }
    $result = adb -s $Serial shell am instrument -w -e comparison $comparison -e $key $value -e class $test io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    if ($LASTEXITCODE -or !($result -match '^OK \(1 test\)')) {
        Write-Output $result
        throw "Search passage check failed for $phase"
    }
    Write-Output "Passed $phase"
}
