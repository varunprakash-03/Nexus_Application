# Build from a fresh source copy so a running Windows JVM never locks the lab build.
param([switch]$Recovery)
$ErrorActionPreference = 'Stop'
$stage = Join-Path $PSScriptRoot ('target/' + [guid]::NewGuid())
$testDatabase = $null
$original = @{}
Push-Location (Join-Path $PSScriptRoot '../..')
try {
    $module = 'services/document-service/document-service'
    $wrapper = Join-Path $PWD "$module/mvnw.cmd"
    $sources = @($module,'platform/incident-detector')
    if ($Recovery) {
        $sources = @($module,'platform/continuity-service')
        $original['JAVA_TOOL_OPTIONS'] = $env:JAVA_TOOL_OPTIONS
        $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS -Duser.timezone=UTC".Trim()
    }
    foreach ($source in $sources) {
        if ($source -eq 'platform/continuity-service') {
            foreach ($name in 'CM_EMPLOYEE_PASSWORD','CM_MANAGER_PASSWORD','CM_BACKUP_PASSWORD','CM_DB_PASSWORD','CM_S3_SECRET','POSTGRES_PASSWORD','CM_TEST_DB_PORT') {
                $original[$name] = [Environment]::GetEnvironmentVariable($name)
                Set-Item "Env:$name" ([guid]::NewGuid().ToString('N'))
            }
            $env:POSTGRES_PASSWORD = $env:CM_BACKUP_PASSWORD
            $container = docker run --rm -d -p 127.0.0.1::5432 -e POSTGRES_PASSWORD -e POSTGRES_USER=continuity postgres:17
            if ($LASTEXITCODE -or $container -notmatch '^[0-9a-f]{64}$') { throw 'Cannot start temporary test database' }
            $testDatabase = $container
            $binding = docker port $testDatabase 5432/tcp
            if ($LASTEXITCODE -or $binding -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Invalid test database port' }
            $env:CM_TEST_DB_PORT = $Matches[1]
        }
        $name = Split-Path $source -Leaf
        $copy = New-Item -ItemType Directory -Path (Join-Path $stage $name) -Force
        Copy-Item "$source/src","$source/pom.xml" -Destination $copy.FullName -Recurse
        & $wrapper -B -ntp -f "$($copy.FullName)/pom.xml" verify
        if ($LASTEXITCODE) { throw "Lab build failed for $name" }
        Copy-Item "$($copy.FullName)/target/$name-0.0.1-SNAPSHOT.jar" "$PSScriptRoot/target/$name.jar"
    }
} finally {
    Pop-Location
    foreach ($name in $original.Keys) { [Environment]::SetEnvironmentVariable($name,$original[$name]) }
    if ($testDatabase) { docker stop -t 5 $testDatabase | Out-Null }
}
