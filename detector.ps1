param([switch]$Build)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $jar = 'platform/incident-detector/target/incident-detector-0.0.1-SNAPSHOT.jar'
    if ($Build -or !(Test-Path $jar)) {
        Push-Location services/document-service/document-service
        try {
            .\mvnw.cmd -B -ntp -f ../../../platform/incident-detector/pom.xml verify
            if ($LASTEXITCODE) { throw 'Incident detector verification failed' }
        } finally { Pop-Location }
    }
    $runtime = 'platform/incident-detector/target/detector-running.jar'
    Copy-Item -LiteralPath $jar -Destination $runtime
    java -jar $runtime
    if ($LASTEXITCODE) { throw 'Incident detector exited with an error' }
} finally { Pop-Location }
