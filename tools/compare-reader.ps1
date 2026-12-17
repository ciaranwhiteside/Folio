# Run after installing the optimized preview and Kiwix standalone on an isolated emulator.
# Both apps need the same Best of Wikipedia archive, Kiwix open on Reader, Folio on Library.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial,
    [ValidatePattern('^[A-Za-z]+(,[A-Za-z]+)+$')][string]$Words='Vienna,Berlin,Tokyo,Dublin,Madrid,Sydney,Toronto,Chicago,Moscow,Beijing,Lisbon,Bangkok,Montreal'
)
$ErrorActionPreference='Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$adb=Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$report=Join-Path $PWD 'build/reader-timing'
New-Item -ItemType Directory -Path $report -Force |Out-Null
foreach($file in @("debug/benchmark-debug.apk","androidTest/debug/benchmark-debug-androidTest.apk")){
    & $adb -s $Serial install -r "benchmark/build/outputs/apk/$file"
    if($LASTEXITCODE){throw 'Build the benchmark debug and debugAndroidTest APKs first'}
}
$test=& $adb -s $Serial shell am instrument -w -e words $Words io.folio.bench.test/androidx.test.runner.AndroidJUnitRunner
$test |Tee-Object -FilePath "$report/driver.txt"
if(!($test -match 'OK \(1 test\)')){throw "Driver failed. Inspect $report/driver.txt"}
$expected=$Words.Split(',')
$raw=& $adb -s $Serial logcat -d -s FolioTiming:I
$rows=foreach($line in $raw){
    if($line -match 'FolioTiming:\s+(\d+),(Folio|Kiwix),(\w+),(\d+|MISS),(\d+|MISS),(\d+)'){
        [pscustomobject]@{Pair=[int]$Matches[1]; App=$Matches[2]; Query=$Matches[3]; ResultMs=$Matches[4]; ViewportMs=$Matches[5]; Samples=[int]$Matches[6]}
    }
}
$rows=@($rows | Select-Object -Last ($expected.Count*2))
if($rows.Count -ne $expected.Count*2){throw 'Incomplete log'}
foreach($i in 0..($expected.Count-1)){
    $pair=@($rows|Where-Object {$_.Pair -eq $i -and $_.Query -eq $expected[$i]})
    if($pair.Count -ne 2 -or $pair[0].App -eq $pair[1].App){throw "Missing pair $i"}
}
$rows|Export-Csv -NoTypeInformation "$report/reader.csv"
$rows|Format-Table
foreach($p in 'io.folio.reader','org.kiwix.kiwixmobile.standalone'){
    & $adb -s $Serial shell dumpsys gfxinfo $p framestats |Set-Content "$report/$p-frames.txt"
    & $adb -s $Serial shell dumpsys meminfo $p |Set-Content "$report/$p-memory.txt"
}
# Restrict the export to this run. Read the binary pipe directly and verify the tar.
$items=foreach($r in $rows){
    $name=if($r.ResultMs -eq 'MISS'){'MISS'}else{$r.Query}
    "files/$($r.App)-$($r.Pair)-$name.png"
}
$proc=[Diagnostics.Process]::new()
$proc.StartInfo.FileName=$adb
$proc.StartInfo.Arguments="-s $Serial exec-out run-as io.folio.bench tar cf - "+($items -join ' ')
$proc.StartInfo.UseShellExecute=$false
$proc.StartInfo.RedirectStandardOutput=$true
$proc.StartInfo.CreateNoWindow=$true
$out=[IO.File]::Create("$report/screens.tar")
try {
    $null=$proc.Start()
    $proc.StandardOutput.BaseStream.CopyTo($out)
    $proc.WaitForExit()
    if($proc.ExitCode){throw 'Could not export review frames'}
} finally {$out.Dispose();$proc.Dispose()}
$listing=tar tf "$report/screens.tar"
if($LASTEXITCODE -or $listing.Count -ne $rows.Count){throw 'Incomplete frame export'}
Write-Host "Review the same-index screenshots before including paired timings. Pair 0 warms up both apps."
