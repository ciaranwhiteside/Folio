# Package the tested Windows app image with component hashes and available notices.
param([string]$Version='0.50.0', [string]$OutputFolder = "$PSScriptRoot/../Previews")
$ErrorActionPreference='Stop'
if($Version -notmatch '^\d+\.\d+(\.\d+)?$'){throw 'Invalid version'}
$root=Split-Path $PSScriptRoot -Parent
$image=Join-Path $root 'desktop/build/compose/binaries/main/app/Folio'
if(!(Test-Path -LiteralPath "$image/Folio.exe")){throw 'Run :desktop:createDistributable first'}
. "$PSScriptRoot/windows-preview-version.ps1"
Assert-FolioWindowsVersion $image $Version
& "$PSScriptRoot/desktop-notices.ps1" -Image $image
& "$PSScriptRoot/desktop-notices.ps1" -Image $image -Verify
$target=Join-Path $OutputFolder "Folio-Windows-$Version-x64.zip"
if ((Test-Path -LiteralPath $target) -or (Test-Path -LiteralPath "$target.sha256")) { throw "Package already exists: $target" }
New-Item -ItemType Directory -Force $OutputFolder|Out-Null
tar.exe -a -cf $target -C (Split-Path $image -Parent) Folio
if($LASTEXITCODE){throw 'Packaging failed'}
$check=[IO.Compression.ZipFile]::OpenRead($target)
try{
 foreach($name in @('Folio/Folio.exe','Folio/Notices/Components.csv','Folio/Notices/Notices.csv','Folio/Notices/Sources.csv','Folio/Notices/NativeEntries.csv','Folio/Notices/WindowsLibraries.csv','Folio/Notices/Graphics.csv','Folio/runtime/bin/server/jvm.dll')){
 if(!$check.GetEntry($name)){throw "Missing $name"}
 }
}finally{$check.Dispose()}
$hash=(Get-FileHash -LiteralPath $target).Hash
"$hash  $(Split-Path $target -Leaf)" | Set-Content "$target.sha256"
$hash
