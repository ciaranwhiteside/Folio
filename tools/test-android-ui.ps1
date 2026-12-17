# Use a fresh FolioQA emulator only. No personal device or existing app data.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$report = 'build/android-ui'
New-Item -ItemType Directory -Force -Path $report | Out-Null
function Invoke-TestAdb {
    $output = & adb -s $Serial @args
    if ($LASTEXITCODE) { throw "adb failed ($args) $output" }
    $output
}
$name = Invoke-TestAdb emu avd name | Select-Object -First 1
if ($name -notmatch '^FolioQA\d+$' -or (Invoke-TestAdb shell getprop sys.boot_completed) -ne '1') {
    throw 'Requires a booted FolioQA emulator'
}
if ((Invoke-TestAdb shell getprop ro.build.version.sdk) -ne '36') { throw 'Expected API 36' }
if (Invoke-TestAdb shell pm list packages io.folio.reader) { throw 'Requires a fresh emulator' }
Invoke-TestAdb shell svc wifi disable
Invoke-TestAdb shell svc data disable
Invoke-TestAdb shell input keyevent 82
foreach ($apk in 'debug/app-debug.apk','androidTest/debug/app-debug-androidTest.apk') {
    $installed = Invoke-TestAdb install "app/build/outputs/apk/$apk"
    if ($installed -notcontains 'Success') { throw "Install failed for $apk ($installed)" }
}
foreach ($test in 'NativeRuntimeTest#compressionAndGraphics','StoragePlanningTest#recoverCombinedFilters','DocumentReaderTest#formattedEpubMatch','DocumentReaderTest#pdfPaging','PositionPrivacyTest#privateReadingAndClear','SearchNavigationTest#returnToDeepResult','OfflinePlayerTest#pausedSpeedAndSeek','OfflinePlayerTest#playbackRecovery#save','OfflinePlayerTest#playbackRecovery#restore','NotebookFlowTest#exportSelectedCitations') {
    $class, $method, $phase = $test.Split('#')
    $scale = switch ($class) {
        'StoragePlanningTest' { '2.0' }
        'SearchNavigationTest' { '2.0' }
        'NotebookFlowTest' { '1.0' }
        default { '1.6' }
    }
    Invoke-TestAdb shell settings put system font_scale $scale
    Start-Sleep -Seconds 2
    if ((Invoke-TestAdb shell settings get system font_scale) -ne $scale) { throw 'Text scale unavailable' }
    Write-Output "Running $test at $scale"
    $options = if ($method -eq 'exportSelectedCitations') { @('-e', 'exportCsl', 'yes') } else { @() }
    $reportName = $method
    if ($method -eq 'playbackRecovery') {
        $options = @('-e', 'recoveryPhase', $phase)
        $reportName = "$method-$phase"
        $test = "$class#$method"
    }
    $result = Invoke-TestAdb shell am instrument -w -r @options -e class "io.folio.reader.$test" io.folio.reader.test/androidx.test.runner.AndroidJUnitRunner
    $result | Set-Content "$report/$reportName.txt"
    $codes = @($result -match '^INSTRUMENTATION_STATUS_CODE:')
    if ($result -notcontains "INSTRUMENTATION_STATUS: test=$method" -or
        $codes -notcontains 'INSTRUMENTATION_STATUS_CODE: 1' -or
        $codes -notcontains 'INSTRUMENTATION_STATUS_CODE: 0' -or
        ($codes -match ': -') -or $result -notcontains 'INSTRUMENTATION_CODE: -1') {
        $result | Select-Object -Last 30
        Invoke-TestAdb shell uiautomator dump /sdcard/folio-failure.xml | Out-Null
        Invoke-TestAdb pull /sdcard/folio-failure.xml "$report/$reportName.xml" | Out-Null
        throw "Failed or skipped $test"
    }
}
