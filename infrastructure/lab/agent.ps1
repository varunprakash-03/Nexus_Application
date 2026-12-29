$ErrorActionPreference = 'Stop'
$jar = Join-Path $PSScriptRoot 'target/opentelemetry-javaagent-2.34.0.jar'
$expected = 'da44154cea128257779c8a782b9651fd7c0c6aa177cd3810f9a867ac8509555d'
if (!(Test-Path -LiteralPath $jar)) {
    Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v2.34.0/opentelemetry-javaagent.jar' -OutFile $jar
}
if ((Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $expected) {
    throw 'OpenTelemetry agent checksum mismatch. Refusing to start.'
}
