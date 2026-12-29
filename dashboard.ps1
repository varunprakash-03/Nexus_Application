param([switch]$Build)
$ErrorActionPreference='Stop'
Push-Location "$PSScriptRoot/frontend/chaosmind-dashboard"
try {
    if ($Build -or !(Test-Path dist/index.html)) {
        npm.cmd ci --no-audit --no-fund
        if ($LASTEXITCODE) {throw 'Dashboard dependencies failed'}
        npm.cmd run build
        if ($LASTEXITCODE) {throw 'Dashboard build failed'}
    }
    Set-Location "$PSScriptRoot/ai/investigator"
    uv sync --locked --no-python-downloads --quiet
    if ($LASTEXITCODE) {throw 'Check Python 3.12 and uv'}
    & .\.venv\Scripts\python.exe -m uvicorn dashboard:app --host 127.0.0.1 --port 18088 --no-proxy-headers --no-access-log
    if ($LASTEXITCODE) {throw 'Dashboard server failed'}
} finally { Pop-Location }
