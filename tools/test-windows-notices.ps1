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
    foreach ($case in 'valid','altered','missing','duplicate','checksum','badpin','embedded','omitted','wrongtext','wrongpath','orphan',
        'native','unlisted','phantom','badbytes','badhash','wrongcoordinate','duplicatebinary','unknownbinary') {
        $zip = [IO.Compression.ZipFile]::Open($pkg, 'Create')
        try {
            $recorded = $case -in 'embedded','wrongtext','wrongpath'
            $buffer = [IO.MemoryStream]::new()
            $inner = [IO.Compression.ZipArchive]::new($buffer,'Create')
            if ($recorded -or $case -eq 'omitted') {
                $entry = $inner.CreateEntry('META-INF/LICENSE').Open()
                $entry.Write($license,0,$license.Length)
                $entry.Dispose()
            }
            $inventory = "Coordinate,Component,Entry,Bytes,SHA256"
            if ($case -in 'native','unlisted','phantom','badbytes','badhash','wrongcoordinate','duplicatebinary','unknownbinary') {
                if ($case -ne 'phantom') {
                    $entry = $inner.CreateEntry('bin/test.dll').Open()
                    $entry.Write($license,0,$license.Length)
                    $entry.Dispose()
                }
                $record = "`nlocal:test:1,fixture.jar,bin/test.dll,$($license.Length),$digest"
                if ($case -eq 'badbytes') { $record = $record.Replace(",$($license.Length),",",1,") }
                if ($case -eq 'badhash') { $record = $record.Replace($digest,'wrong') }
                if ($case -eq 'wrongcoordinate') { $record = $record.Replace('local:test:1','other') }
                if ($case -eq 'unknownbinary') { $record = $record.Replace('fixture.jar','other.jar') }
                if ($case -ne 'unlisted') { $inventory += $record }
                if ($case -eq 'duplicatebinary') { $inventory += $record }
            }
            Add-FixtureEntry 'Notices/NativeEntries.csv' ([Text.Encoding]::UTF8.GetBytes($inventory))
            $inner.Dispose()
            $jar = $buffer.ToArray()
            $hash = [BitConverter]::ToString($sha.ComputeHash($jar)).Replace('-','')
            $table = "Component,SHA256,EmbeddedNotices,Coordinate,Artifact,LicenseMetadata`nfixture.jar,$hash,0,local:test:1,fixture.jar,Declared: Apache-2.0 https://www.apache.org/licenses/LICENSE-2.0.txt"
            $rows = "Component,File,SHA256,Source`nFolio,Apache-2.0.txt,$digest,local"
            if ($recorded) {
                $table = $table.Replace(',0,local:',',1,local:')
                $source = if ($case -eq 'wrongpath') { 'META-INF/NOTICE' } else { 'META-INF/LICENSE' }
                $bytes = if ($case -eq 'wrongtext') { [byte[]](1,2,3) } else { $license }
                $textHash = [BitConverter]::ToString($sha.ComputeHash([byte[]]$bytes)).Replace('-','')
                Add-FixtureEntry 'Notices/fixture.txt' $bytes
                $rows += "`nfixture.jar,fixture.txt,$textHash,$source"
            }
            if ($case -eq 'orphan') { $rows += "`nabsent.jar,Apache-2.0.txt,$digest,local" }
            Add-FixtureEntry 'Notices/Components.csv' ([Text.Encoding]::UTF8.GetBytes($table))
            Add-FixtureEntry 'Notices/Notices.csv' ([Text.Encoding]::UTF8.GetBytes($rows))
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
        $expected += @{omitted='Invalid embedded';wrongtext='Embedded notice mismatch';wrongpath='Invalid embedded';orphan='Unknown notice component'}
        $expected += @{unlisted='Invalid native';phantom='Unexpected native';badbytes='Invalid native';badhash='Native digest mismatch'
            wrongcoordinate='Native coordinate';duplicatebinary='Invalid native';unknownbinary='Unknown native'}
        if ($case -eq 'native') {
            $result = Import-Csv $report
            if ($failure -or $result.NativeEntries -ne '1' -or [long]$result.NativeBytes -ne $license.Length) {
                throw "Native fixture failed $failure"
            }
        } elseif ($case -eq 'embedded') {
            if ($failure -or (Import-Csv $report).Evidence -ne 'Embedded notices') { throw "Embedded fixture failed $failure" }
        } elseif ($case -eq 'valid') {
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
