# Synthetic bundle and one-use test certificate. Never touches a Folio keystore.
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot "../build/verifier-$([guid]::NewGuid())"
New-Item -ItemType Directory "$root/base/manifest" | Out-Null
Push-Location $root
try {
    'fixture' | Set-Content base/manifest/AndroidManifest.xml
    'fixture' | Set-Content BundleConfig.pb
    jar cf fixture.aab base BundleConfig.pb
    if ($LASTEXITCODE) { throw 'Fixture creation failed' }
    $pwdTest = [guid]::NewGuid().ToString()
    keytool -genkeypair -keyalg EC -alias fixture -dname 'CN=Test Fixture' -validity 1 -keystore fixture.p12 -storepass $pwdTest
    if ($LASTEXITCODE) { throw 'Fixture key generation failed' }
    keytool -exportcert -alias fixture -keystore fixture.p12 -storepass $pwdTest -file fixture.cer
    $pin = (Get-FileHash fixture.cer).Hash
    function Test-FolioFixture([string]$fingerprint,[bool]$valid) {
        $message = & java "$PSScriptRoot/VerifyBundle.java" fixture.aab $fingerprint 2>&1
        if (($LASTEXITCODE -eq 0) -ne $valid) { throw "Unexpected verification result $message" }
    }
    Test-FolioFixture $pin $false
    jarsigner -keystore fixture.p12 -storepass $pwdTest fixture.aab fixture
    if ($LASTEXITCODE) { throw 'Fixture signing failed' }
    Test-FolioFixture $pin $true
    Test-FolioFixture ('F' * 64) $false
    'tampered' | Set-Content BundleConfig.pb
    jar uf fixture.aab BundleConfig.pb
    if ($LASTEXITCODE) { throw 'Fixture tamper failed' }
    Test-FolioFixture $pin $false
    'Passed unsigned, signed, wrong certificate and tampered payload checks'
} finally {
    Pop-Location
    $dir = (Resolve-Path -LiteralPath $root).Path
    if ((Split-Path $dir -Parent) -eq (Resolve-Path "$PSScriptRoot/../build").Path -and (Split-Path $dir -Leaf) -like 'verifier-*') {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
