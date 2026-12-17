function Assert-FolioWindowsVersion([string]$Image, [string]$Version) {
    # jpackage requires a positive major version. Folio 0.N.0 ships as 1.0.N.
    if ($Version -notmatch '^0\.([1-9][0-9]*)\.0$') { throw "Unexpected preview version $Version" }
    $expected = "java-options=-Djpackage.app-version=1.0.$($Matches[1])"
    $lines = @(Get-Content -LiteralPath (Join-Path $Image 'app/Folio.cfg') -ErrorAction Stop |
        Where-Object { $_ -clike 'java-options=-Djpackage.app-version=*' })
    if ($lines.Count -ne 1 -or $lines[0] -cne $expected) {
        throw "Windows launcher does not match preview $Version"
    }
}
