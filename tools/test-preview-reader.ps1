# Requires the indexed climate fixture imported via Copy into Folio.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial, [switch]$Trail)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-controls.ps1"
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$') {
    throw 'Requires a disposable FolioQA emulator'
}
function Open-ClimateArticle {
    if (!((adb -s $Serial shell dumpsys connectivity) -match '^\s*Active default network:\s*none\s*$')) {
        throw 'Expected an offline emulator'
    }
    adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
    Find-FolioControl 'Search your library' -Tap
    Enter-FolioText 'greenhouse'
    Find-FolioControl '43 matches'
    Find-FolioControl 'Greenhouse Effect' -Tap
    Find-FolioControl 'Jump to position'
}
function Get-ReaderPercent {
    # Wait for the page to render. The initial Compose placeholder can be zero.
    Start-Sleep -Seconds 2
    $file = '/data/local/tmp/folio-progress.xml'
    if (!((adb -s $Serial shell uiautomator dump $file) -match 'dumped to')) { throw 'Reader unavailable' }
    $xml = [xml](adb -s $Serial exec-out cat $file)
    $labels = $xml.SelectNodes("//node[@package='io.folio.reader' and @text!='']")
    $percent = @($labels | ForEach-Object { $_.text } | Where-Object { $_ -match '^\d+%$' })
    if ($percent.Count -ne 1) { throw 'Missing or ambiguous progress' }
    [int]$percent[0].TrimEnd('%')
}
Open-ClimateArticle
if ($Trail) {
    Find-FolioControl 'Jump to position' -Tap
    Find-FolioControl 'Start' -Tap
    Find-FolioControl 'Jump' -Tap
    Find-FolioControl 'Jump to position' -Tap
    Find-FolioControl 'Reading position' -Tap
    Find-FolioControl 'Jump' -Tap
    $middle = Get-ReaderPercent
    if ($middle -lt 45 -or $middle -gt 55) { throw "Expected midpoint, saw $middle%" }
    Find-FolioControl 'Jump to position' -Tap
    Find-FolioControl 'End' -Tap
    Find-FolioControl 'Jump' -Tap
    if ((Get-ReaderPercent) -lt 98) { throw 'Jump to end failed' }
    Find-FolioControl 'Return to previous position' -Tap
    if ([Math]::Abs((Get-ReaderPercent) - $middle) -gt 1) { throw 'Lost midpoint' }
    Find-FolioControl 'Return to previous position' -Tap
    if ((Get-ReaderPercent) -gt 1) { throw 'Lost start' }
    "Offline reader returned from end to $middle% and start"
    return
}
Find-FolioControl 'Jump to position' -Tap
Find-FolioControl 'Start' -Tap
Find-FolioControl 'Jump' -Tap
if ((Get-ReaderPercent) -ne 0) { throw 'Jump to start failed' }
Open-ClimateArticle
if ((Get-ReaderPercent) -ne 0) { throw 'Article opened with incorrect initial progress' }
if ((adb -s $Serial shell wm size | Select-Object -Last 1) -notmatch '(\d+)x(\d+)') { throw 'No screen size' }
$x = [int]([int]$Matches[1] / 2)
$height = [int]$Matches[2]
adb -s $Serial shell input swipe $x ([int]($height * 0.72)) $x ([int]($height * 0.26)) 500
$before = Get-ReaderPercent
if ($before -le 0 -or $before -ge 100) { throw "Expected partial progress, saw $before%" }
Open-ClimateArticle
$after = Get-ReaderPercent
if ([Math]::Abs($before - $after) -gt 1) { throw "Lost reading position: $before% to $after%" }
"Offline reader restored 0% and $before% after process restarts"
