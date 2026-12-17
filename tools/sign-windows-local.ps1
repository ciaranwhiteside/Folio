# Sign only a separate local test copy. Do not modify machine trust or public releases.
using namespace System.Security.Cryptography
param([Parameter(Mandatory)][string]$Package,
      [Parameter(Mandatory)][string]$ExpectedSHA256,
      [Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
if ((Get-FileHash -LiteralPath $Package).Hash -ne $ExpectedSHA256) { throw 'Unexpected package digest' }
New-Item -ItemType Directory -Path $Destination | Out-Null
$dest = (Resolve-Path $Destination).Path
[IO.Compression.ZipFile]::ExtractToDirectory((Resolve-Path $Package).Path,$dest)
$exe = "$dest/Folio/Folio.exe"
if ((Get-AuthenticodeSignature $exe).Status -ne 'NotSigned') { throw 'Expected unsigned launcher' }
$subject = 'CN=Folio Local Test Only'
$matchesFound = @(Get-ChildItem Cert:\CurrentUser\My -CodeSigningCert | Where-Object {
    $_.Subject -eq $subject -and $_.HasPrivateKey -and $_.NotAfter -gt (Get-Date)
})
if ($matchesFound.Count -gt 1) { throw 'Ambiguous local test identity' }
$cert = $matchesFound[0]
if (!$cert) {
    $cert = New-SelfSignedCertificate -Type CodeSigningCert -Subject $subject -CertStoreLocation Cert:\CurrentUser\My -KeyExportPolicy NonExportable -KeyAlgorithm RSA -KeyLength 3072 -HashAlgorithm SHA256 -NotAfter (Get-Date).AddYears(1)
}
Set-AuthenticodeSignature -FilePath $exe -Certificate $cert -HashAlgorithm SHA256 | Out-Null
$result = Get-AuthenticodeSignature $exe
if ($result.SignerCertificate.Thumbprint -ne $cert.Thumbprint -or $result.Status -in 'NotSigned','HashMismatch') {
    throw "Signing failed: $($result.StatusMessage)"
}
# Check the PKCS#7 signature and the signed PE32+ digest independently of OS trust.
$bytes = [IO.File]::ReadAllBytes($exe)
$optional = [BitConverter]::ToInt32($bytes,60) + 24
if ([BitConverter]::ToUInt16($bytes,$optional) -ne 0x20b) { throw 'Expected PE32+' }
$directory = $optional + 144
$offset = [BitConverter]::ToInt32($bytes,$directory)
$size = [BitConverter]::ToInt32($bytes,$directory+4)
if ($offset + $size -ne $bytes.Length -or $size -lt 8) { throw 'Invalid certificate table' }
$cms = [Pkcs.SignedCms]::new()
$cms.Decode([byte[]]$bytes[($offset+8)..($bytes.Length-1)])
$cms.CheckSignature($true)
if ($cms.SignerInfos.Count -ne 1 -or $cms.SignerInfos[0].Certificate.Thumbprint -ne $cert.Thumbprint) { throw 'Unexpected signer' }
$digest = [IncrementalHash]::CreateHash([HashAlgorithmName]::SHA256)
$digest.AppendData($bytes,0,$optional+64)
$digest.AppendData($bytes,$optional+68,$directory-$optional-68)
$digest.AppendData($bytes,$directory+8,$offset-$directory-8)
$hash = [Convert]::ToHexString($digest.GetHashAndReset())
$digest.Dispose()
if (![Convert]::ToHexString($cms.ContentInfo.Content).EndsWith("0420$hash")) { throw 'PE digest mismatch' }
Write-Host 'Launcher digest and signature verified independently of publisher trust.'
$result | Select-Object Status,StatusMessage,@{n='Thumbprint';e={$_.SignerCertificate.Thumbprint}}
$zip = "$dest/Folio-local-test.zip"
tar.exe -a -cf $zip -C $dest Folio
if ($LASTEXITCODE) { throw 'Packaging failed' }
Get-FileHash $zip
