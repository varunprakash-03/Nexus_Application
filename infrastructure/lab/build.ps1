# Build from a fresh source copy so a running Windows JVM never locks the lab build.
$ErrorActionPreference = 'Stop'
$stage = Join-Path $PSScriptRoot ('target/' + [guid]::NewGuid())
Push-Location (Join-Path $PSScriptRoot '../..')
try {
    $module = 'services/document-service/document-service'
    $wrapper = Join-Path $PWD "$module/mvnw.cmd"
    foreach ($source in $module,'platform/incident-detector') {
        $name = Split-Path $source -Leaf
        $copy = New-Item -ItemType Directory -Path (Join-Path $stage $name) -Force
        Copy-Item "$source/src","$source/pom.xml" -Destination $copy.FullName -Recurse
        & $wrapper -B -ntp -f "$($copy.FullName)/pom.xml" verify
        if ($LASTEXITCODE) { throw "Lab build failed for $name" }
        Copy-Item "$($copy.FullName)/target/$name-0.0.1-SNAPSHOT.jar" "$PSScriptRoot/target/$name.jar"
    }
} finally { Pop-Location }
