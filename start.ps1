$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
function New-RelayLocalSecret {
    $bytes = [byte[]]::new(32)
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
if (-not (Test-Path -LiteralPath '.env')) {
    foreach ($name in 'RELAY_DB_PASSWORD','RELAY_CONTENT_KEY','RELAY_RABBITMQ_PASSWORD') {
        Add-Content -LiteralPath '.env' -Encoding Ascii -Value ($name + '=' + (New-RelayLocalSecret))
    }
}
foreach ($name in 'RELAY_DB_PASSWORD','RELAY_CONTENT_KEY') {
    if (-not (Select-String -Quiet -LiteralPath '.env' -Pattern "^$name=.+")) {
        throw "Missing $name. Recover your original .env before starting."
    }
}
if (-not (Select-String -Quiet -LiteralPath '.env' -Pattern '^RELAY_RABBITMQ_PASSWORD=')) {
    Add-Content -LiteralPath '.env' -Encoding Ascii -Value ("`nRELAY_RABBITMQ_PASSWORD=" + (New-RelayLocalSecret))
}
docker compose --profile app up -d --build --wait
if ($LASTEXITCODE -ne 0) { throw 'Relay services did not start' }
Write-Host 'Open http://127.0.0.1:4310 · Local inbox http://127.0.0.1:4314'
