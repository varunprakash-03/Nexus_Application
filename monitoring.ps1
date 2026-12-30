$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot 'infrastructure/monitoring')
try {
    if (!(Test-Path -LiteralPath secrets/grafana_admin)) {
        New-Item -ItemType Directory -Force -Path secrets | Out-Null
        Set-Content -LiteralPath secrets/grafana_admin -NoNewline -Encoding ASCII -Value ([guid]::NewGuid().ToString('N'))
    }
    docker compose up -d --wait
    if ($LASTEXITCODE) { throw 'Monitoring startup failed' }
    Write-Host 'Grafana at http://127.0.0.1:13000/d/chaosmind/overview'
    Write-Host 'Prometheus at http://127.0.0.1:19090/targets'
} finally { Pop-Location }
