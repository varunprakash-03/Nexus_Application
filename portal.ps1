param([switch]$Build, [switch]$Recovery)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    . .\local.ps1
    docker compose up -d --wait
    if ($LASTEXITCODE) { throw 'Cannot start local stores' }
    $jar = 'services/document-service/document-service/target/document-service-0.0.1-SNAPSHOT.jar'
    if ($Build -or !(Test-Path $jar)) {
        Push-Location frontend/employee-portal
        try {
            npm.cmd ci --no-fund --no-audit
            if ($LASTEXITCODE) { throw 'Portal dependencies failed' }
            npm.cmd run build
            if ($LASTEXITCODE) { throw 'Portal build failed' }
        } finally { Pop-Location }

        Push-Location services/document-service/document-service
        try {
            .\mvnw.cmd -B -ntp verify
            if ($LASTEXITCODE) { throw 'Service verification failed' }
        } finally { Pop-Location }
    }
    Write-Host 'Nexus will be available at http://127.0.0.1:18082'
    $options = @()
    if ($Recovery) { $options += & .\recovery-key.ps1 }
    $runtime = 'services/document-service/document-service/target/portal-running.jar'
    Copy-Item -LiteralPath $jar -Destination $runtime
    java -jar $runtime --server.port=18082 '--spring.datasource.url=jdbc:postgresql://127.0.0.1:15432/nexus?currentSchema=nexus_portal' --spring.flyway.default-schema=nexus_portal --spring.flyway.schemas=nexus_portal @options
    if ($LASTEXITCODE) { throw 'Nexus exited with an error' }
} finally { Pop-Location }
