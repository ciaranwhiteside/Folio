# Check every PT_LOAD in the 64-bit Android shared libraries in an APK or bundle.
param([Parameter(Mandatory)][string]$Package)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    $libraries=$zip.Entries|Where-Object {$_.FullName -match '(^|/)lib/(arm64-v8a|x86_64)/[^/]+\.so$'}
    if(!$libraries){throw 'No 64-bit libraries'}
    foreach ($lib in $libraries) {
        $stream=$lib.Open()
        try {
            $reader=[IO.BinaryReader]::new($stream)
            $header=$reader.ReadBytes(64)
            if([BitConverter]::ToUInt32($header,0) -ne 0x464c457f -or $header[4] -ne 2 -or $header[5] -ne 1){throw "Expected little-endian ELF64 in $lib"}
            $offset=[BitConverter]::ToUInt64($header,32)
            $step=[BitConverter]::ToUInt16($header,54)
            $count=[BitConverter]::ToUInt16($header,56)
            if($offset -lt 64 -or $offset -gt 1048576 -or $step -lt 56){throw "Unexpected header in $lib"}
            $null=$reader.ReadBytes([int]$offset-64)
            $alignment=for($i=0;$i -lt $count;$i++){
                $segment=$reader.ReadBytes($step)
                if([BitConverter]::ToUInt32($segment,0) -eq 1){
                    $address=[BitConverter]::ToUInt64($segment,16)
                    $pos=[BitConverter]::ToUInt64($segment,8)
                    if(($address%16384) -ne ($pos%16384)){throw "Misaligned segment in $lib"}
                    [BitConverter]::ToUInt64($segment,48)
                }
            }
            $min=($alignment|Measure-Object -Minimum).Minimum
            if($min -lt 16384){throw "Insufficient load alignment in $lib ($min)"}
            [pscustomobject]@{Library=$lib.FullName;MinimumLoadAlignment=$min}
        } finally {$stream.Dispose()}
    }
} finally {$zip.Dispose()}
