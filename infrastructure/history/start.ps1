$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $endpoint = docker context inspect --format '{{.Endpoints.docker.Host}}'
    if ($LASTEXITCODE -or $env:DOCKER_HOST -or $endpoint -notlike 'npipe:////./pipe/*') {
        throw 'Use a local Docker Desktop context for history.'
    }
    if (!(Test-Path secrets)) { New-Item -ItemType Directory secrets | Out-Null }
    foreach ($name in 'bootstrap','investigator') {
        if (!(Test-Path "secrets/$name")) {
            Set-Content -LiteralPath "secrets/$name" -Value ([guid]::NewGuid().ToString('N')) -NoNewline -Encoding ASCII
        }
    }
    docker compose -f compose.yaml up -d --wait
    if ($LASTEXITCODE) { throw 'History database startup failed.' }
} finally { Pop-Location }
