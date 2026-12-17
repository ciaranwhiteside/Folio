# OpenZIM test data stays in the ignored build folder.
param([switch]$Fetch)
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '../build'
[void][IO.Directory]::CreateDirectory($root)
$source = 'https://raw.githubusercontent.com/openzim/zim-testing-suite/2edf72096208e60c82b6ebbe313baa552cc6af52/data/withns'
$fixtures = @{
    'small' = '64E67613388B0FC7D86C289D55F8D2F3A378D7E8AC107297325D1370CEBFB478'
    'wikibooks_be_all_nopic_2017-02' = '99465E14EFFC7F951E9C017B4B3CEE91967EB49C556D9F4F0D674ADBE80D78C2'
    'wikipedia_en_climate_change_mini_2024-06' = '72DB7AE7708D3A4CFF918495078901EC027B14B427433A2328286EC130D1C43B'
}
foreach ($name in $fixtures.Keys) {
    $path = Join-Path $root "legacy-$name.zim"
    if (!(Test-Path -LiteralPath $path)) {
        if (!$Fetch) { throw "Missing $path. Run tools/test-archives.ps1 -Fetch" }
        $temp = Join-Path $root ([IO.Path]::GetRandomFileName())
        Invoke-WebRequest -UseBasicParsing "$source/$name.zim" -OutFile $temp
        if ((Get-FileHash -LiteralPath $temp).Hash -ne $fixtures[$name]) { throw "Unexpected download for $name" }
        [IO.File]::Move($temp, $path)
    }
    if ((Get-FileHash -LiteralPath $path).Hash -ne $fixtures[$name]) { throw "Unexpected file at $path" }
    Write-Output "Verified $name"
}
