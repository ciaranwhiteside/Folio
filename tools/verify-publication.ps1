#requires -Version 7.4
# Read-only. The release runner supplies -Tag. Pages uses the checked-out site as its baseline.
param(
    [string]$Tag,
    [ValidateRange(0,1800)][int]$WaitSeconds = 600
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$base = 'https://github.com/ciaranwhiteside/Folio/releases'
$site = 'https://ciaranwhiteside.github.io/Folio/'
if (!$Tag) {
    $source = Get-Content "$PSScriptRoot/../site/index.html" -Raw
    $tags = @([regex]::Matches($source, [regex]::Escape("$base/tag/") + '([^"]+)"') |
        ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
    if ($tags.Count -ne 1) { throw 'Expected one release tag in site/index.html' }
    $Tag = $tags[0]
}
if ($Tag -cnotmatch '^v[0-9]+\.[0-9]+\.[0-9]+(?:-[a-zA-Z0-9.-]+)?$') { throw "Invalid release tag: $Tag" }
$version = $Tag.Substring(1)
$expected = @("$base/tag/$Tag")
foreach ($suffix in 'android-arm64.apk','android-universal.apk','windows-x64.zip') {
    $expected += "$base/download/$Tag/Folio-$version-$suffix"
}
$deadline = [DateTime]::UtcNow.AddSeconds($WaitSeconds)
do {
    try {
        $page = Invoke-WebRequest $site -Headers @{'Cache-Control'='no-cache'} -TimeoutSec 25
        $links = @($page.Links | Where-Object { $_.PSObject.Properties['href'] } |
            ForEach-Object { $_.href } |
            Where-Object { $_ -like "$base/download/*" -or $_ -like "$base/tag/*" })
        foreach ($url in $expected) {
            if ($links -cnotcontains $url) { throw "Missing live link: $url" }
        }
        foreach ($url in $links) {
            if ($url -cnotlike "$base/download/$Tag/*" -and $url -cne "$base/tag/$Tag") {
                throw "Stale release link: $url"
            }
        }
        foreach ($url in ($expected + "$base/download/$Tag/SHA256SUMS.txt")) {
            $response = Invoke-WebRequest $url -Method Head -TimeoutSec 25
            if ($response.StatusCode -ne 200) { throw "HTTP $($response.StatusCode) for $url" }
            Write-Output "HTTP 200 $url"
        }
        Write-Output "Verified $Tag on GitHub and $site"
        return
    } catch {
        $remaining = ($deadline - [DateTime]::UtcNow).TotalSeconds
        if ($remaining -le 0) { throw }
        Write-Warning "Waiting for $Tag. $($_.Exception.Message)"
        Start-Sleep -Seconds ([Math]::Min(20, $remaining))
    }
} while ($true)
