[CmdletBinding(DefaultParameterSetName='Serve')]
param(
    [Parameter(ParameterSetName='Tests')][switch]$Test,
    [Parameter(ParameterSetName='Serve')][switch]$Ollama,
    [Parameter(ParameterSetName='Replay',Mandatory)][string]$Replay,
    [Parameter(ParameterSetName='Replay')][ValidateSet('gemini','openai','ollama')][string]$Provider = 'gemini',
    [Parameter(ParameterSetName='Replay')][switch]$ConfirmFreeTier,
    [Parameter(ParameterSetName='Replay')][switch]$Preview,
    [Parameter(ParameterSetName='Replay')][switch]$AllowPaid
)
$ErrorActionPreference = 'Stop'
if ($Replay) { $reportPath = (Resolve-Path -LiteralPath $Replay).Path }
Push-Location (Join-Path $PSScriptRoot 'ai/investigator')
try {
    & uv sync --locked --no-python-downloads
    if ($LASTEXITCODE) { throw 'Install Python 3.12 and check the project lockfile.' }
    if ($Test) {
        & .\.venv\Scripts\python.exe -m unittest -v
    } elseif ($Replay) {
        $options = @('--provider', $Provider.ToLowerInvariant())
        if ($Preview) { $options += '--preview' }
        if ($ConfirmFreeTier) { $options += '--confirm-free-tier' }
        if ($AllowPaid) { $options += '--allow-paid' }
        & .\.venv\Scripts\python.exe replay.py $reportPath @options
    } elseif ($Ollama) {
        & .\.venv\Scripts\python.exe -m uvicorn investigator:local_app --factory --host 127.0.0.1 --port 18086 --no-proxy-headers
    } else {
        & .\.venv\Scripts\python.exe -m uvicorn investigator:app --host 127.0.0.1 --port 18086 --no-proxy-headers
    }
    if ($LASTEXITCODE) { throw 'Investigator command failed.' }
} finally { Pop-Location }
