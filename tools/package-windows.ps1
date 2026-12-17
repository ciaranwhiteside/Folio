# Package the tested Windows app image with component hashes and available notices.
param([string]$Version='0.29')
$ErrorActionPreference='Stop'
if($Version -notmatch '^\d+\.\d+(\.\d+)?$'){throw 'Invalid version'}
$root=Split-Path $PSScriptRoot -Parent
$image=Join-Path $root 'desktop/build/compose/binaries/main/app/Folio'
if(!(Test-Path -LiteralPath "$image/Folio.exe")){throw 'Run :desktop:createDistributable first'}
$notices=Join-Path $image 'Notices'
New-Item -ItemType Directory -Force $notices|Out-Null
Copy-Item "$root/app/src/main/assets/notices/Apache-2.0.txt","$root/app/src/main/assets/notices/jsoup.txt","$root/app/src/main/assets/notices/zstd-jni.txt","$root/app/src/main/assets/notices/xz.txt" $notices
Add-Type -AssemblyName System.IO.Compression.FileSystem
$inventory=foreach($jar in Get-ChildItem -LiteralPath "$image/app" -Filter '*.jar' -File){
 $zip=[IO.Compression.ZipFile]::OpenRead($jar.FullName)
 try{
 $n=0
 foreach($entry in $zip.Entries){
 if($entry.FullName -notmatch '^(META-INF/|driver/[^/]+/|org/bytedeco/ffmpeg/[^/]+/)?(LICENSE|NOTICE|COPYING)(\.txt|\.md|\.LGPLv2\.1)?$' -or $entry.Length -gt 2000000){continue}
 $n++
 $out=Join-Path $notices "$($jar.BaseName)-$n.txt"
 [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$out,$true)
 }
 [pscustomobject]@{Component=$jar.Name;SHA256=(Get-FileHash -LiteralPath $jar.FullName).Hash;EmbeddedNotices=$n}
 }finally{$zip.Dispose()}
}
$inventory|Export-Csv "$notices/Components.csv"
$target=Join-Path $root "Previews/Folio-Windows-$Version-x64.zip"
New-Item -ItemType Directory -Force "$root/Previews"|Out-Null
tar.exe -a -cf $target -C (Split-Path $image -Parent) Folio
if($LASTEXITCODE){throw 'Packaging failed'}
$check=[IO.Compression.ZipFile]::OpenRead($target)
try{
 foreach($name in @('Folio/Folio.exe','Folio/Notices/Components.csv','Folio/runtime/bin/server/jvm.dll')){
 if(!$check.GetEntry($name)){throw "Missing $name"}
 }
}finally{$check.Dispose()}
$hash=(Get-FileHash -LiteralPath $target).Hash
"$hash  $(Split-Path $target -Leaf)" | Set-Content "$target.sha256"
$hash
