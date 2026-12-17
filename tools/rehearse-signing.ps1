# Exercise the actual Android release signing path without reading a production credential.
# Run with pwsh in a fresh process. No production-ready outputs are exported.
$ErrorActionPreference = 'Stop'
$names = 'FOLIO_KEYSTORE','FOLIO_STORE_PASSWORD','FOLIO_KEY_PASSWORD','FOLIO_KEY_ALIAS','FOLIO_UPLOAD_SHA256'
foreach ($name in $names) {
    if (Test-Path "Env:$name") { throw "Refusing to replace existing $name. Use an isolated test environment." }
}
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/..").Path
$work = Join-Path $root "build/signing-test-$([guid]::NewGuid())"
$store = Join-Path $work 'temporary.p12'
$cert = Join-Path $work 'certificate.der'
$release = Join-Path $root 'app/build/outputs/bundle/release/app-release.aab'
if (Test-Path -LiteralPath $release) { throw 'A bundle already exists. Use a clean build directory for this rehearsal.' }
New-Item -ItemType Directory -Path $work | Out-Null
try {
    $env:FOLIO_KEYSTORE = $store
    $env:FOLIO_KEY_ALIAS = 'folio-rehearsal'
    $env:FOLIO_STORE_PASSWORD = [guid]::NewGuid().ToString('N')
    $env:FOLIO_KEY_PASSWORD = $env:FOLIO_STORE_PASSWORD
    $tool = Join-Path $env:JAVA_HOME 'bin/keytool.exe'
    & $tool -genkeypair -keystore $store -storetype PKCS12 -alias $env:FOLIO_KEY_ALIAS -dname 'CN=Folio ephemeral test only' -validity 2 -keyalg RSA -keysize 3072 -storepass:env FOLIO_STORE_PASSWORD
    if ($LASTEXITCODE) {throw 'Temporary key generation failed'}
    & $tool -exportcert -keystore $store -alias $env:FOLIO_KEY_ALIAS -file $cert -storepass:env FOLIO_STORE_PASSWORD
    if ($LASTEXITCODE) {throw 'Certificate export failed'}
    $env:FOLIO_UPLOAD_SHA256 = (Get-FileHash -LiteralPath $cert -Algorithm SHA256).Hash
    & "$PSScriptRoot/build-production.ps1"
    if ($LASTEXITCODE) {throw 'Signing rehearsal failed'}
    Write-Output 'Rehearsal passed using an ephemeral identity. Discarding test bundle.'
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $null, 'Process') }
    foreach ($file in $store,$cert,$release) {
        if (Test-Path -LiteralPath $file -PathType Leaf) {Remove-Item -LiteralPath $file -Force}
    }
    if ((Get-ChildItem -LiteralPath $work -Force | Measure-Object).Count -eq 0) { Remove-Item -LiteralPath $work }
}
