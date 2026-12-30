param(
    [ValidateSet('Database','Storage','Monitoring','Recovery','Portfolio')][string]$Scenario = 'Database',
    [switch]$Build,
    [ValidateRange(1,8)][int]$Clients = 1,
    [switch]$Telemetry,
    [switch]$Investigate
)
$ErrorActionPreference = 'Stop'
if ($Clients -ne 1 -and $Scenario -ne 'Portfolio') { throw 'Use -Clients with -Scenario Portfolio.' }
Push-Location $PSScriptRoot
try {
    $required = @('frontend/employee-portal/node_modules/@playwright/test/package.json')
    $applicationLab = $Scenario -in 'Recovery','Portfolio'
    if (!$applicationLab) {
        $required += 'platform/continuity-service/target/continuity-service-0.0.1-SNAPSHOT.jar'
    }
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
    if ($applicationLab) {
        if ($Telemetry -or $Investigate) { throw "$Scenario uses no telemetry or investigator." }
        if ($Build -or !(Test-Path infrastructure/lab/target/document-service.jar) -or
                !(Test-Path infrastructure/lab/target/continuity-service.jar)) {
            & .\infrastructure\lab\build.ps1 -Recovery
        }
    } elseif ($Build -or !(Test-Path infrastructure/lab/target/document-service.jar) -or
            !(Test-Path infrastructure/lab/target/incident-detector.jar)) {
        & .\infrastructure\lab\build.ps1
    }
    if ($Telemetry) {
        if ($Scenario -ne 'Storage') { throw 'Telemetry verification requires -Scenario Storage' }
        & .\infrastructure\lab\agent.ps1
    }
    if ($Investigate -and (!$Telemetry -or !(Test-Path ai/investigator/.venv/Scripts/python.exe))) {
        throw 'Use -Scenario Storage -Telemetry -Investigate after uv sync --locked --project ai/investigator'
    }
    node frontend/employee-portal/tests/database-outage.mjs $Scenario $Telemetry.IsPresent $Investigate.IsPresent $Clients
    if ($LASTEXITCODE) { throw "$Scenario outage verification failed" }
} finally { Pop-Location }
