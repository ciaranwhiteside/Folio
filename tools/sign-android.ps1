#requires -Version 7.4
param(
    [switch]$Initialize,
    [string]$Backup,
    [string]$InputDirectory,
    [string]$OutputDirectory,
    [string]$BuildTools = "$env:LOCALAPPDATA/Android/Sdk/build-tools/37.0.0"
)
$ErrorActionPreference = 'Stop'
$dir = "$env:LOCALAPPDATA/FolioSigning"
$store = "$dir/release.p12"
$secret = "$dir/password.dpapi"
$aliasName = 'folio'
function Confirm-Exit { if ($LASTEXITCODE) { throw "Signing command failed ($LASTEXITCODE)" } }
try {
    if ($Initialize) {
        New-Item -ItemType Directory -Path $dir | Out-Null
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
        icacls.exe $dir /inheritance:r /grant:r "*${sid}:(OI)(CI)F" | Out-Null
        Confirm-Exit
        $bytes = [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
        [IO.File]::WriteAllBytes($secret,[Security.Cryptography.ProtectedData]::Protect($bytes,$null,'CurrentUser'))
        $env:FOLIO_SIGN_PASS = [Convert]::ToHexString($bytes)
        keytool -genkeypair -alias $aliasName -keystore $store -storetype PKCS12 -storepass:env FOLIO_SIGN_PASS -keyalg RSA -keysize 4096 -validity 15000 -dname 'CN=Folio Android,O=Folio'
        Confirm-Exit
    }
    $env:FOLIO_SIGN_PASS = [Convert]::ToHexString([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($secret),$null,'CurrentUser'))
    if ($Backup) {
        if ((Test-Path $Backup) -or ![IO.Path]::IsPathFullyQualified($Backup)) { throw 'Choose a new absolute path on offline storage' }
        keytool -importkeystore -srckeystore $store -srcstorepass:env FOLIO_SIGN_PASS -destkeystore $Backup -deststoretype PKCS12
        Confirm-Exit
        keytool -list -keystore $Backup -alias $aliasName
        Confirm-Exit
        return
    }
    if (!$InputDirectory -or !$OutputDirectory) { throw 'Specify input and output directories' }
    $files = @(Get-ChildItem -LiteralPath $InputDirectory -Filter '*.apk' -File)
    if (!$files.Count) { throw 'No APKs' }
    New-Item -ItemType Directory -Path $OutputDirectory | Out-Null
    foreach ($file in $files) {
        $apk = Join-Path $OutputDirectory $file.Name
        & "$BuildTools/apksigner.bat" sign --ks $store --ks-key-alias $aliasName --ks-pass env:FOLIO_SIGN_PASS --v4-signing-enabled false --out $apk $file.FullName
        Confirm-Exit
        & "$BuildTools/apksigner.bat" verify --print-certs $apk
        Confirm-Exit
        & "$BuildTools/zipalign.exe" -c -P 16 4 $apk
        Confirm-Exit
    }
} finally {
    Remove-Item Env:FOLIO_SIGN_PASS -ErrorAction SilentlyContinue
}
