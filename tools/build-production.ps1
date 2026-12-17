# JDK 21. Obtain the expected upload fingerprint independently of the local keystore.
$ErrorActionPreference = 'Stop'
$required = 'FOLIO_KEYSTORE','FOLIO_STORE_PASSWORD','FOLIO_KEY_ALIAS','FOLIO_KEY_PASSWORD','FOLIO_UPLOAD_SHA256'
$missing = @($required | Where-Object { [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_)) })
if ($missing.Count) { throw "Missing release settings: $($missing -join ', ')" }
if (($env:FOLIO_UPLOAD_SHA256 -replace ':','') -notmatch '^[0-9A-Fa-f]{64}$') { throw 'Invalid upload certificate SHA-256' }
if (![IO.Path]::IsPathFullyQualified($env:FOLIO_KEYSTORE) -or !(Test-Path -LiteralPath $env:FOLIO_KEYSTORE -PathType Leaf)) {
    throw 'Set FOLIO_KEYSTORE to the absolute path of the upload keystore'
}
Push-Location "$PSScriptRoot/.."
try {
    & ./gradlew.bat --no-configuration-cache --no-daemon :shared:jvmTest :desktop:test :app:testDebugUnitTest :app:lintRelease :app:releaseInventory :app:bundleRelease
    if ($LASTEXITCODE) { throw 'Build or checks failed' }
    $bundle = 'app/build/outputs/bundle/release/app-release.aab'
    & "$env:JAVA_HOME/bin/java.exe" tools/VerifyBundle.java $bundle $env:FOLIO_UPLOAD_SHA256
    if ($LASTEXITCODE) { throw 'Release signature rejected' }
    & ./tools/check-native.ps1 -Package $bundle
    Get-FileHash -Algorithm SHA256 $bundle
} finally { Pop-Location }
