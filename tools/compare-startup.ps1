# Measure two previously installed apps after their onboarding is complete.
param([Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
$adb=Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$apps = @("io.folio.reader/.MainActivity","org.kiwix.kiwixmobile.standalone/org.kiwix.kiwixmobile.main.KiwixMainActivity")
$samples = foreach ($pair in 0..7) {
    foreach ($index in 0..1) {
        $activity = $apps[($pair+$index)%2]
        $package = $activity.Split('/')[0]
        & $adb -s $Serial shell am force-stop $package
        $launch = & $adb -s $Serial shell am start -W -n $activity
        if (($launch -join ' ') -notmatch 'LaunchState: COLD') {throw "Expected cold launch for $package"}
        if (($launch -join ' ') -notmatch 'TotalTime: (\d+)') {throw "No timing for $package"}
        $ms = [int]$Matches[1]
        Start-Sleep -Milliseconds 1800
        $mem = & $adb -s $Serial shell dumpsys meminfo $package | Select-String 'TOTAL PSS'
        if ($mem -notmatch 'TOTAL PSS:\s+(\d+)') {throw "No PSS for $package"}
        [pscustomobject]@{pair=$pair;app=$package;ms=$ms;pssKiB=[int]$Matches[1]}
    }
}
$samples | Export-Csv -NoTypeInformation -Path (Join-Path $PSScriptRoot '../build/startup.csv')
$samples | Format-Table
