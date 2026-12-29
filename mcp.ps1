param(
    [ValidateSet(18086,18087)][int]$Port = 18086,
    [switch]$Check,
    [switch]$Test
)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot 'ai/mcp-server')
try {
    & uv sync --locked --no-python-downloads --quiet
    if ($LASTEXITCODE) { throw 'MCP dependency setup failed.' }
    if ($Test) {
        & .\.venv\Scripts\python.exe -m unittest -v
    } elseif ($Check) {
        & .\.venv\Scripts\python.exe check.py --port $Port
    } else {
        & .\.venv\Scripts\python.exe server.py --port $Port
    }
    if ($LASTEXITCODE) { throw 'MCP command failed.' }
} finally { Pop-Location }
