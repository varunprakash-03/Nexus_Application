param([switch]$Build, [switch]$Recovery)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    . .\local.ps1
    $env:CM_EMBEDDING_HOME = Join-Path $PSScriptRoot 'ai/embeddings'
    docker compose up -d --wait continuity-db
    if ($LASTEXITCODE) { throw 'Backup database unavailable' }
    $jar = 'platform/continuity-service/target/continuity-service-0.0.1-SNAPSHOT.jar'
    if ($Build -or !(Test-Path $jar)) {
        Push-Location services/document-service/document-service
        try {
            .\mvnw.cmd -B -ntp -f ../../../platform/continuity-service/pom.xml verify
            if ($LASTEXITCODE) { throw 'Continuity build failed' }
        } finally { Pop-Location }
    }
    # Keep the JVM's Windows file lock off Maven's package output.
    $runtime = 'platform/continuity-service/target/continuity-running.jar'
    Copy-Item -LiteralPath $jar -Destination $runtime
    $options = @()
    if ($Recovery) { $options += & .\recovery-key.ps1 }
    java -jar $runtime @options
    if ($LASTEXITCODE) { throw 'Continuity service exited with an error' }
} finally { Pop-Location }
