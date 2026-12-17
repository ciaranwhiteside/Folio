# Compare thin 64-bit Mach-O binaries before and after jpackage signing.
# Keep every load command and payload byte except the embedded signature,
# its size fields and alignment padding immediately before the signature.
function Get-FolioMachPayload([string]$Path) {
    $data = [IO.File]::ReadAllBytes($Path)
    if ([BitConverter]::ToUInt32($data,0) -ne 0xfeedfacfu) { throw 'Expected thin Mach-O 64' }
    $end = 32 + [BitConverter]::ToUInt32($data,20)
    $link = $signature = 0
    for ($pos=32; $pos -lt $end; $pos+=$size) {
        $cmd = [BitConverter]::ToUInt32($data,$pos)
        $size = [BitConverter]::ToUInt32($data,$pos+4)
        if ($size -lt 8 -or $pos+$size -gt $end) { throw 'Invalid Mach-O load command' }
        if ($cmd -eq 25 -and [Text.Encoding]::ASCII.GetString($data,$pos+8,16).TrimEnd([char]0) -eq '__LINKEDIT') {
            $link = $pos
        }
        if ($cmd -eq 29 -and $size -eq 16) { $signature = $pos }
    }
    if (!$link -or !$signature) { throw 'Missing signing metadata' }
    $offset = [BitConverter]::ToUInt32($data,$signature+8)
    $length = [BitConverter]::ToUInt32($data,$signature+12)
    $start = [BitConverter]::ToUInt64($data,$link+40)
    if ($start -lt $end -or $offset -le $start -or $offset+$length -ne $data.Length) { throw 'Invalid signature bounds' }
    [Array]::Clear($data,$link+32,8)
    [Array]::Clear($data,$link+48,8)
    [Array]::Clear($data,$signature+8,8)
    while ($offset -gt $start -and $data[$offset-1] -eq 0) { $offset-- }
    $sha = [Security.Cryptography.SHA256]::Create()
    try { [Convert]::ToHexString($sha.ComputeHash($data,0,$offset)) } finally { $sha.Dispose() }
}
