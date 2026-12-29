$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $required = @(
        'services/document-service/document-service/target/document-service-0.0.1-SNAPSHOT.jar',
        'platform/continuity-service/target/continuity-service-0.0.1-SNAPSHOT.jar',
        'platform/incident-detector/target/incident-detector-0.0.1-SNAPSHOT.jar',
        'frontend/employee-portal/node_modules/@playwright/test/package.json'
    )
    foreach ($file in $required) {
        if (!(Test-Path -LiteralPath $file -PathType Leaf)) {
            throw "Missing $file. Follow the outage lab build steps in README.md."
        }
    }
    $endpoint = docker context inspect --format '{{.Endpoints.docker.Host}}'
    if ($LASTEXITCODE -ne 0 -or $env:DOCKER_HOST -or $endpoint -notlike 'npipe:////./pipe/*') {
        throw 'The lab requires a local Windows Docker Desktop context without a DOCKER_HOST override.'
    }
    $engine = docker info --format '{{.OSType}}'
    if ($LASTEXITCODE -ne 0 -or $engine -ne 'linux') {
        throw 'Start Docker Desktop with Linux containers.'
    }
    node frontend/employee-portal/tests/database-outage.mjs
    if ($LASTEXITCODE) { throw 'Database outage verification failed' }
} finally { Pop-Location }
