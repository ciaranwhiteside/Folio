#requires -Version 7.5
# Run interactively. No password is passed as an argument or written to disk.
using namespace System.Security.Cryptography
using namespace System.Security.Cryptography.X509Certificates
$ErrorActionPreference = 'Stop'
$folder = "$env:LOCALAPPDATA/FolioSigning"
$backup = "$folder/Folio-Android-backup.p12"
if (Test-Path $backup) { throw 'A backup already exists. Move it to your password manager first.' }
$pin = '2AF4952F573060F870AF5393D70E7EFB4563C23338AB0614D25FF210BF99FDF8'
$flags = [X509KeyStorageFlags]::EphemeralKeySet
try {
    $secret = [ProtectedData]::Unprotect([IO.File]::ReadAllBytes("$folder/password.dpapi"),$null,'CurrentUser')
    $cert = [X509CertificateLoader]::LoadPkcs12FromFile("$folder/release.p12",[Convert]::ToHexString($secret),($flags -bor [X509KeyStorageFlags]::Exportable))
    if ($cert.GetCertHashString('SHA256') -ne $pin) { throw 'Unexpected signing key' }
    Write-Host 'Save a new random password (24+ characters) in your password manager. Paste it below. Input is hidden.'
    $password = Read-Host 'New backup password' -MaskInput
    if ($password.Length -lt 24 -or $password -cne (Read-Host 'Repeat password' -MaskInput)) { throw 'Passwords too short or different' }
    $pbe = [PbeParameters]::new([PbeEncryptionAlgorithm]::Aes256Cbc,[HashAlgorithmName]::SHA256,600000)
    $data = $cert.ExportPkcs12($pbe,$password)
    $file = [IO.File]::Open($backup,'CreateNew','Write','None')
    try { $file.Write($data,0,$data.Length) } finally { $file.Dispose() }
    $limits = [Pkcs12LoaderLimits]::new()
    $limits.MacIterationLimit = 1000000
    $limits.TotalKdfIterationLimit = 3000000
    $limits.IndividualKdfIterationLimit = 1000000
    $restored = [X509CertificateLoader]::LoadPkcs12FromFile($backup,$password,$flags,$limits)
    $private = [RSACertificateExtensions]::GetRSAPrivateKey($restored)
    $public = [RSACertificateExtensions]::GetRSAPublicKey($cert)
    $challenge = [RandomNumberGenerator]::GetBytes(32)
    $signature = $private.SignData($challenge,'SHA256',[RSASignaturePadding]::Pkcs1)
    if (!$public.VerifyData($challenge,$signature,'SHA256',[RSASignaturePadding]::Pkcs1)) { throw 'Recovery test failed' }
    Write-Host "Recovery verified. Attach this file to your password manager entry: $backup"
} finally {
    $password = $null
    if ($secret) { [Array]::Clear($secret) }
    foreach ($item in $private,$public,$cert,$restored) { if ($item) { $item.Dispose() } }
}
