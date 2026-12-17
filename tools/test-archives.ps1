# Run the desktop fixture suite with pinned archives. Use -Fetch to populate missing inputs.
param([switch]$Fetch)
$ErrorActionPreference='Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $archives=@(
        @('climate','climate-change_mini_2026-10','DBCC313B4DD30CF7ABBB1E6481C493D82937262158EA97624CA879A0BCF98B67'),
        @('nopic15','climate-change_nopic_2026-10','2a3f2aa5a4c6011f9f73e5b119546763fff099f2c3bb8a1787e750236f555ae5'),
        @('gutenberg17','gutenberg_et_all_2026-01','D7DF6BE6DA500EA4F3BB3156D52FB8BE7EDD6860973C12D3C5A2B177C1884BD5'),
        @('map18','maps_en_bhutan_2026-06','333132E762742DEF37BB71930B2F8B7B6A3A159DB18E94605A15D156FF16F909'),
        @('top','top_mini_2026-09','9e75b5f03b4ff61864772d811bd9715c9cdc27a429229abb779aaa3cc3aa8e05')
    )
    New-Item -ItemType Directory -Force build | Out-Null
    foreach($archive in $archives){
        $key,$edition,$expected=$archive
        $path="build/$key.zim"
        if($Fetch -and !(Test-Path -LiteralPath $path)){
            $part="build/$key-$([guid]::NewGuid()).part"
            $relative=if($key -eq 'map18'){"maps/$edition.zim"}elseif($key -eq 'gutenberg17'){"gutenberg/$edition.zim"}else{"wikipedia/wikipedia_en_$edition.zim"}
            curl.exe -fsSL --retry 2 "https://lb.download.kiwix.org/zim/$relative" -o $part
            if($LASTEXITCODE -or (Get-FileHash -LiteralPath $part).Hash -ne $expected){throw "Download or validation failed for $edition"}
            Rename-Item -LiteralPath $part -NewName "$key.zim"
        }
        if(!(Test-Path -LiteralPath $path) -or (Get-FileHash -LiteralPath $path).Hash -ne $expected){throw "Missing or changed fixture $path"}
    }
    if($Fetch -and !(Test-Path build/catalog15.xml)){
        curl.exe -fsSL 'https://library.kiwix.org/catalog/v2/entries?count=12&lang=eng&q=climate' -o build/catalog15.xml
        if($LASTEXITCODE){throw 'Catalog fetch failed'}
    }
    & "$PSScriptRoot/fetch-legacy-fixtures.ps1" -Fetch:$Fetch
    & "$PSScriptRoot/catalog-fixture.ps1" -Destination build/catalog-replay20 -Fetch:$Fetch
    & ./gradlew.bat :desktop:test -PrequireArchives=true --rerun-tasks
    if($LASTEXITCODE){throw 'Desktop tests failed'}
    $suites=Get-ChildItem desktop/build/test-results/test/TEST-*.xml | ForEach-Object { ([xml](Get-Content $_.FullName -Raw)).testsuite }
    if(!$suites -or ($suites|Where-Object{[int]$_.skipped -or [int]$_.errors -or [int]$_.failures})){throw 'Skipped or failed desktop checks'}
    $suites | Select-Object name,tests,skipped,errors,failures
} finally {Pop-Location}
