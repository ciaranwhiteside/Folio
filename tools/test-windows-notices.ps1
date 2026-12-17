$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$work = New-Item -ItemType Directory -Path "$PSScriptRoot/../build/notice-test-$([guid]::NewGuid())"
$pkg = Join-Path $work.FullName 'fixture.zip'
$report = Join-Path $work.FullName 'report.csv'
$license = [IO.File]::ReadAllBytes("$PSScriptRoot/../app/src/main/assets/notices/Apache-2.0.txt")
$digest = (Get-FileHash "$PSScriptRoot/../app/src/main/assets/notices/Apache-2.0.txt").Hash
$sha = [Security.Cryptography.SHA256]::Create()
function Add-FixtureEntry([string]$Name, [byte[]]$Bytes) {
    $output = $zip.CreateEntry("Folio/$Name").Open()
    try { $output.Write($Bytes,0,$Bytes.Length) } finally { $output.Dispose() }
}
try {
    foreach ($case in 'valid','altered','missing','duplicate','checksum','badpin') {
        $zip = [IO.Compression.ZipFile]::Open($pkg, 'Create')
        try {
            $jar = [Text.Encoding]::UTF8.GetBytes('test component')
            $hash = [BitConverter]::ToString($sha.ComputeHash($jar)).Replace('-','')
            $table = "Component,SHA256,EmbeddedNotices,Coordinate,Artifact,LicenseMetadata`nfixture.jar,$hash,0,local:test:1,fixture.jar,Declared: Apache-2.0 https://www.apache.org/licenses/LICENSE-2.0.txt"
            Add-FixtureEntry 'Notices/Components.csv' ([Text.Encoding]::UTF8.GetBytes($table))
            Add-FixtureEntry 'Notices/Notices.csv' ([Text.Encoding]::UTF8.GetBytes("Component,File,SHA256`nFolio,Apache-2.0.txt,$digest"))
            if ($case -eq 'badpin') {
                Add-FixtureEntry 'Notices/Sources.csv' ([Text.Encoding]::UTF8.GetBytes("Coordinate,File,SHA256,Source`nlocal:test:1,unexpected.txt,$digest,invalid"))
            }
            if ($case -eq 'altered') { Add-FixtureEntry 'Notices/Apache-2.0.txt' $jar }
            else { Add-FixtureEntry 'Notices/Apache-2.0.txt' $license }
            if ($case -ne 'missing') { Add-FixtureEntry 'app/fixture.jar' $jar }
            if ($case -eq 'duplicate') { Add-FixtureEntry 'app/fixture.jar' $jar }
        } finally { $zip.Dispose() }
        $actual = if ($case -eq 'checksum') { 'wrong' } else { (Get-FileHash $pkg).Hash }
        "$actual  fixture.zip" | Set-Content "$pkg.sha256"
        $failure = $null
        try { & "$PSScriptRoot/windows-notice-report.ps1" -Package $pkg -Report $report | Out-Null }
        catch { $failure = $_.Exception.Message }
        $expected = @{altered='Content mismatch';missing='Incomplete or duplicate';duplicate='Duplicate ZIP';checksum='Preview checksum';badpin='Release notice source inventory mismatch'}
        if ($case -eq 'valid') {
            if ($failure -or (Import-Csv $report).Evidence -ne 'Supplemental text') { throw "Valid fixture failed $failure" }
        } elseif ($failure -notlike "$($expected[$case])*") { throw "Unexpected outcome for $case $failure" }
        Remove-Item -LiteralPath $pkg
        Write-Output "$case passed"
    }
} finally {
    $sha.Dispose()
    foreach ($file in $pkg,"$pkg.sha256",$report) {
        if (Test-Path -LiteralPath $file -PathType Leaf) { Remove-Item -LiteralPath $file }
    }
    [IO.Directory]::Delete($work.FullName)
}
