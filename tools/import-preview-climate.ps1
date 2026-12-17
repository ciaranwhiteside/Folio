# English API 26 DocumentsUI, on a fresh test emulator with the previous preview installed.
param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/preview-controls.ps1"
if ((adb -s $Serial emu avd name | Select-Object -First 1) -notmatch '^FolioQA\d+$' -or
    (adb -s $Serial shell getprop ro.build.version.sdk) -ne '26') {
    throw 'Requires a disposable API 26 FolioQA emulator'
}
$source = "$PSScriptRoot/../build/climate.zim"
$hash = 'DBCC313B4DD30CF7ABBB1E6481C493D82937262158EA97624CA879A0BCF98B67'
if ((Get-FileHash -LiteralPath $source).Hash -ne $hash) { throw 'Unexpected climate fixture' }
$target = '/sdcard/Download/FolioClimate.zim'
adb -s $Serial shell test -e $target
if ($LASTEXITCODE -eq 1) {
    adb -s $Serial push $source $target
    if ($LASTEXITCODE) { throw 'Fixture copy failed' }
}
if ((adb -s $Serial shell sha256sum $target) -notmatch "^$hash\s") { throw 'Fixture checksum mismatch' }
adb -s $Serial shell am start -S -W -n io.folio.reader/.MainActivity | Out-Null
Find-FolioControl 'Add ZIM, PDF or EPUB' -Tap
$picker = 'com.android.documentsui'
Find-FolioControl 'Show roots' -Package $picker -Tap
Find-FolioControl 'Downloads' -Package $picker -Tap
Find-FolioControl 'FolioClimate.zim' -Package $picker -Tap
Find-FolioControl 'Copy into Folio' -Tap
Find-FolioControl 'Climate change by Wikipedia'
