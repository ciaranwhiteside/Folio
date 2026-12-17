[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
if ((& $adb -s $Serial get-state) -ne 'device') { throw 'Start the chosen test emulator first.' }
& .\gradlew.bat :shared:jvmTest :desktop:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintRelease :app:assemblePreview :app:nativeInventory
if ($LASTEXITCODE) { throw 'Build or verification failed' }
foreach ($apk in 'debug/app-debug.apk','androidTest/debug/app-debug-androidTest.apk') {
    & $adb -s $Serial install -r "app/build/outputs/apk/$apk"
    if ($LASTEXITCODE) { throw "Install failed for $apk" }
}
$test = & $adb -s $Serial shell am instrument -w io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
$test | Set-Content build/instrumentation.txt
if (-not ($test -match 'OK \([1-9][0-9]* tests?\)')) { throw 'Instrumentation failed. See build/instrumentation.txt' }
& .\tools\check-native.ps1 -Package 'app/build/outputs/bundle/release/app-release.aab'
$apk = 'app/build/outputs/apk/preview/app-preview.apk'
$tools = Join-Path $env:ANDROID_HOME 'build-tools/37.0.0'
& "$tools/apksigner.bat" verify $apk
if ($LASTEXITCODE) {throw 'Preview signature check failed'}
& "$tools/zipalign.exe" -c -P 16 4 $apk
if ($LASTEXITCODE) {throw '16 KB ZIP alignment failed'}
& $adb -s $Serial install -r $apk
if ($LASTEXITCODE) {throw 'Optimized preview installation failed'}
& $adb -s $Serial shell am start -W -n io.folio.reader/.MainActivity
$times = foreach($sample in 1..5) {
    & $adb -s $Serial shell am force-stop io.folio.reader
    $launch = & $adb -s $Serial shell am start -W -n io.folio.reader/.MainActivity
    if (($launch -join ' ') -notmatch 'TotalTime: (\d+)') {throw 'Startup timing unavailable'}
    [int]$Matches[1]
    Start-Sleep -Milliseconds 750
}
$times | Set-Content build/launch-ms.txt
& $adb -s $Serial shell dumpsys meminfo io.folio.reader | Set-Content build/memory.txt
Write-Output "Median cold startup $(@($times | Sort-Object)[2]) ms"
