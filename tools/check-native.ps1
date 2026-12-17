# Verify the native dependency set, ELF targets and 64-bit PT_LOAD alignment.
param([Parameter(Mandatory)][string]$Package, [switch]$Arm64Only)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Package).Path)
try {
    $prefix = if ($Package.EndsWith('.aab')) { 'base/lib/' } else { 'lib/' }
    $machines = @{'arm64-v8a'=183; 'x86_64'=62; 'armeabi-v7a'=40; 'x86'=3}
    $abis = if ($Arm64Only) { @('arm64-v8a') } else { $machines.Keys }
    $required = @('libandroidx.graphics.path.so','libc++_shared.so','libkiwix.so',
        'libkiwix_wrapper.so','libzim.so','libzim_wrapper.so','libzstd-jni-1.6.0-2.so')
    $libraries = @($zip.Entries | Where-Object { $_.FullName -match '(^|/)lib/[^/]+/[^/]+\.so$' })
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($lib in $libraries) {
        if (!$seen.Add($lib.FullName)) { throw "Duplicate library $lib" }
        $abi = $lib.FullName.Split('/')[-2]
        if ($abi -cnotin $abis -or !$lib.FullName.StartsWith($prefix,[StringComparison]::Ordinal)) {
            throw "Unexpected native path $lib"
        }
    }
    foreach ($abi in $abis) {
        foreach ($name in $required) {
            if (!$seen.Contains("$prefix$abi/$name")) { throw "Missing native library $abi/$name" }
        }
    }
    foreach ($lib in $libraries) {
        $stream=$lib.Open()
        try {
            $reader=[IO.BinaryReader]::new($stream)
            $header=$reader.ReadBytes(64)
            $abi=$lib.FullName.Split('/')[-2]
            $class=if($abi -in 'arm64-v8a','x86_64'){2}else{1}
            if($header.Length -ne 64 -or [BitConverter]::ToUInt32($header,0) -ne 0x464c457f -or
                $header[4] -ne $class -or $header[5] -ne 1 -or [BitConverter]::ToUInt16($header,18) -ne $machines[$abi]){
                throw "Wrong ELF target in $lib"
            }
            if($class -eq 1){continue}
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
            if($null -eq $alignment){throw "No load segments in $lib"}
            $min=($alignment|Measure-Object -Minimum).Minimum
            if($min -lt 16384){throw "Insufficient load alignment in $lib ($min)"}
            [pscustomobject]@{Library=$lib.FullName;MinimumLoadAlignment=$min}
        } finally {$stream.Dispose()}
    }
} finally {$zip.Dispose()}
