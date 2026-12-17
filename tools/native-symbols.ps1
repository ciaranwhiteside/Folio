# Inspect ELF metadata only. Never load application binaries on the build host.
function Read-AndroidSymbols([string]$ElfTool, [string]$Library) {
    $lines = & $ElfTool --dyn-syms --wide $Library
    if ($LASTEXITCODE) { throw "Cannot inspect dynamic symbols in $Library" }
    ConvertFrom-AndroidSymbols ($lines -join "`n") $Library
}

function ConvertFrom-AndroidSymbols([string]$Text, [string]$Library) {
    $exports = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $imports = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $weak = 0
    $pattern = '(?m)^\s*\d+:\s+\S+\s+\S+\s+\S+\s+(GLOBAL|WEAK)\s+(?:DEFAULT|PROTECTED)\s+(\S+)\s+(\S+)'
    $matchesFound = [regex]::Matches($Text, $pattern)
    if ($matchesFound.Count -ne [regex]::Matches($Text, '(?m)^\s*\d+:\s+\S+\s+\S+\s+\S+\s+(GLOBAL|WEAK)\s+').Count) {
        throw "Unrecognized dynamic symbol in $Library"
    }
    foreach ($match in $matchesFound) {
        $name = $match.Groups[3].Value
        if ($match.Groups[2].Value -eq 'UND') {
            if ($match.Groups[1].Value -eq 'WEAK') { $weak++ }
            else { $null = $imports.Add($name) }
        } elseif ($name.Contains('@@')) {
            # Default versions also satisfy unversioned references.
            $null = $exports.Add($name.Replace('@@','@'))
            $null = $exports.Add($name.Split('@')[0])
        } else {
            $null = $exports.Add($name)
        }
    }
    if (!$exports.Count) { throw "No dynamic exports in $Library" }
    [pscustomobject]@{ Imports=$imports; Exports=$exports; Weak=$weak }
}

function Test-AndroidImports($Symbols, $Dependencies, [string]$Key) {
    $missing = [Collections.Generic.HashSet[string]]::new($Symbols[$Key].Imports, [StringComparer]::Ordinal)
    $visited = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $queue = [Collections.Generic.Queue[string]]::new()
    $queue.Enqueue($Key)
    while ($queue.Count) {
        $provider = $queue.Dequeue()
        if (!$visited.Add($provider)) { continue }
        if (!$Symbols.ContainsKey($provider)) { throw "Missing provider $provider for $Key" }
        $missing.ExceptWith($Symbols[$provider].Exports)
        foreach ($dependency in $Dependencies[$provider]) { $queue.Enqueue($dependency) }
    }
    if ($missing.Count) {
        $sample = ($missing | Sort-Object | Select-Object -First 5) -join ', '
        throw "Unresolved imports in $Key ($($missing.Count)): $sample"
    }
}
