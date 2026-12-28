param([Parameter(Mandatory)][string]$Inventory)
$ErrorActionPreference = "Stop"
if (-not (Test-Path -LiteralPath $Inventory -PathType Leaf)) { throw "Missing inventory: $Inventory" }
if (-not $env:RUNNER_TEMP) { throw "RUNNER_TEMP must point to a CI scratch directory" }

$scanner = Join-Path $env:RUNNER_TEMP "osv-scanner.exe"
$hash = "cb04e79dd9698a7bc821bbfdddec916a416d1409fda79c927c509d37d00c9716"
Invoke-WebRequest "https://github.com/google/osv-scanner/releases/download/v2.3.8/osv-scanner_windows_amd64.exe" -OutFile $scanner
if ((Get-FileHash -LiteralPath $scanner -Algorithm SHA256).Hash -ne $hash) {
  throw "OSV-Scanner checksum mismatch"
}
$env:OSV_SCANNER_LOCAL_DB_CACHE_DIRECTORY = Join-Path $env:RUNNER_TEMP "osv-db"
& $scanner scan source --offline --download-offline-databases -L $Inventory
exit $LASTEXITCODE
