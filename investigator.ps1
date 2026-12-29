param([switch]$Test)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot 'ai/investigator')
try {
    & uv sync --locked --no-python-downloads
    if ($LASTEXITCODE) { throw 'Install Python 3.12 and check the project lockfile.' }
    if ($Test) {
        & .\.venv\Scripts\python.exe -m unittest -v
    } else {
        & .\.venv\Scripts\python.exe -m uvicorn investigator:app --host 127.0.0.1 --port 18086 --no-proxy-headers
    }
    if ($LASTEXITCODE) { throw 'Investigator command failed.' }
} finally { Pop-Location }
