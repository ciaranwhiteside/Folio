param([Parameter(Mandatory)][ValidatePattern('^emulator-\d+$')][string]$Serial)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$apk = 'app/build/outputs/apk/preview/app-preview.apk'
$tools = "$env:ANDROID_HOME/build-tools/37.0.0"
$windowsHost = $env:OS -eq 'Windows_NT'
$signer = if ($windowsHost) { 'apksigner.bat' } else { 'apksigner' }
$align = if ($windowsHost) { 'zipalign.exe' } else { 'zipalign' }
& "$tools/$signer" verify --verbose $apk
if ($LASTEXITCODE) { throw 'APK signature verification failed' }
& "$tools/$align" -c -P 16 4 $apk
if ($LASTEXITCODE) { throw 'APK alignment verification failed' }

function Invoke-PreviewAdb {
    $output = & adb -s $Serial @args
    if ($LASTEXITCODE) { throw "adb failed ($args) $output" }
    $output
}
$name = Invoke-PreviewAdb emu avd name | Select-Object -First 1
if ($name -notmatch '^FolioQA\d+$' -or (Invoke-PreviewAdb shell getprop sys.boot_completed) -ne '1') {
    throw 'Requires a booted disposable FolioQA emulator'
}
$report = 'build/android-ui'
New-Item -ItemType Directory -Force -Path $report | Out-Null
Invoke-PreviewAdb shell input keyevent 82
Invoke-PreviewAdb shell svc data disable
if ((Invoke-PreviewAdb shell getprop ro.build.version.sdk) -eq '26') {
    # On the API 26 x86 image svc wifi can exit 137 with Wi-Fi still connected.
    Invoke-PreviewAdb shell am start -W -a android.settings.WIFI_SETTINGS | Out-Null
    $file = '/data/local/tmp/folio-wifi.xml'
    Invoke-PreviewAdb shell uiautomator dump $file | Out-Null
    $xml = [xml](Invoke-PreviewAdb exec-out cat $file)
    $toggle = $xml.SelectSingleNode("//node[@resource-id='com.android.settings:id/switch_bar' and @checkable='true']")
    if (!$toggle) { throw 'Missing Wi-Fi switch' }
    if ($toggle.checked -eq 'true') {
        if ($toggle.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') { throw 'Invalid switch bounds' }
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Invoke-PreviewAdb shell input tap $x $y
    }
} else {
    Invoke-PreviewAdb shell svc wifi disable
}
for ($i = 0; $i -lt 15; $i++) {
    $offline = (Invoke-PreviewAdb shell dumpsys connectivity) -match '^\s*Active default network:\s*none\s*$'
    if ($offline) { break }
    Start-Sleep -Milliseconds 500
}
if (!$offline) { throw 'Unable to confirm an offline emulator' }
Invoke-PreviewAdb shell settings put system font_scale 1.0
$installed = Invoke-PreviewAdb install -r $apk
if ($installed -notcontains 'Success') { throw "Preview install failed ($installed)" }
$path = Invoke-PreviewAdb shell pm path io.folio.reader
if ($path -notmatch '^package:(/data/app/[^\s]+/base\.apk)$') { throw 'Unexpected installed APK path' }
$remote = Invoke-PreviewAdb shell sha256sum $Matches[1]
$digest = (Get-FileHash $apk -Algorithm SHA256).Hash
if ($remote -notmatch "^$digest\s") { throw 'Installed bytes differ from the preview' }
$launch = Invoke-PreviewAdb shell am start -S -W -n io.folio.reader/.MainActivity
$launch | Set-Content "$report/preview-launch.txt"
if ($launch -notcontains 'Status: ok') { throw 'Preview launch failed' }
for ($attempt = 0; $attempt -lt 8; $attempt++) {
    $file = '/data/local/tmp/folio-preview.xml'
    $dump = Invoke-PreviewAdb shell uiautomator dump $file
    if ($dump -notmatch 'dumped to') { continue }
    $xml = [xml](Invoke-PreviewAdb exec-out cat $file)
    $library = $xml.SelectSingleNode("//node[@package='io.folio.reader' and (@text='Search your library' or @content-desc='Search your library')]")
    if ($library) {
        "$digest  app-preview.apk" | Set-Content "$report/SHA256SUMS.txt" -Encoding ascii
        Write-Output "Verified optimized preview $digest"
        return
    }
}
throw 'Optimized preview did not display the library'
