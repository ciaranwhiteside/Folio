function Find-FolioControl([string]$Label, [switch]$Tap, [string]$Package = 'io.folio.reader', [switch]$Checked, [switch]$IfVisible) {
    for ($attempt = 0; $attempt -lt 5; $attempt++) {
        Start-Sleep -Milliseconds 350
        $dump = adb -s $Serial shell uiautomator dump /data/local/tmp/folio-upgrade.xml
        if ($dump -notmatch 'dumped to') { continue }
        $xml = [xml](adb -s $Serial exec-out cat /data/local/tmp/folio-upgrade.xml)
        foreach ($node in $xml.SelectNodes('//node[@package]')) {
            if ($node.package -ne $Package) { continue }
            if ($node.text -ne $Label -and $node.'content-desc' -ne $Label) { continue }
            if ($Checked -and !$node.SelectSingleNode("ancestor-or-self::node[@checked='true']")) { continue }
            if ($Tap) {
                if ($node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') { throw 'Invalid bounds' }
                $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
                $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
                adb -s $Serial shell input tap $x $y
            }
            Write-Output "Found $Label"
            return
        }
        if ($IfVisible) { return }
    }
    throw "Missing $Label"
}
function Enter-FolioText([string]$Value) {
    # Wait for the IME and avoid dropping key events during Compose recomposition.
    Start-Sleep -Milliseconds 800
    foreach ($ch in $Value.ToCharArray()) {
        $key = if ($ch -eq ' ') { '%s' } elseif ($ch -eq '#') { "'#'" } else { "$ch" }
        adb -s $Serial shell input text $key
        if ($LASTEXITCODE) { throw 'Text input failed' }
    }
}
