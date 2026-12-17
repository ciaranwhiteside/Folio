# Use a fresh English FolioQA emulator. The test changes its Explore preferences.
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial,
    [Parameter(Mandatory)][ValidateSet('seed','verify')][string]$Phase,
    [int]$FromCode = 43,
    [int]$ToCode = 44
)
$ErrorActionPreference = 'Stop'
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
    (adb -s $Serial shell getprop sys.boot_completed) -ne '1') { throw 'Requires booted FolioQA emulator' }
. "$PSScriptRoot/preview-controls.ps1"
. "$PSScriptRoot/preview-artifacts.ps1"
$code = if ($Phase -eq 'seed') { $FromCode } else { $ToCode }
Assert-FolioInstalled $Serial (Get-FolioPreview $code)
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Explore' -Tap
if ($Phase -eq 'seed') {
    Find-FolioControl 'With images' -Tap
    Find-FolioControl 'Set as default' -Tap
    Find-FolioControl 'Forget defaults'
    return
}
Find-FolioControl 'Forget defaults'
Find-FolioControl 'Hide filters' -Tap
$dot = [char]0xb7
Find-FolioControl "English $dot Relevance $dot With images"
Find-FolioControl 'Show filters' -Tap
Find-FolioControl 'English' -Tap
Find-FolioControl 'Find language' -Tap
Enter-FolioText 'ga'
Find-FolioControl "Irish $dot gle"
Find-FolioControl 'Gaeilge' -Tap
Find-FolioControl 'Hide filters' -Tap
Find-FolioControl "Gaeilge $dot Relevance $dot With images"
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Explore' -Tap
Find-FolioControl 'Gaeilge'
Find-FolioControl 'Forget defaults'
