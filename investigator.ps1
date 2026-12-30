[CmdletBinding(DefaultParameterSetName='Serve')]
param(
    [Parameter(ParameterSetName='Evaluation',Mandatory)][switch]$Evaluate,
    [Parameter(ParameterSetName='Tests')][switch]$Test,
    [Parameter(ParameterSetName='HistoryTests')][switch]$TestHistory,
    [Parameter(ParameterSetName='Applications',Mandatory)][ValidateSet('register','pause','resume')][string]$Action,
    [Parameter(ParameterSetName='Applications',Mandatory)][string]$Application,
    [Parameter(ParameterSetName='Applications')][ValidateRange(1024,65535)][int]$HealthPort,
    [Parameter(ParameterSetName='Applications')][string]$HealthPath = '/health',
    [Parameter(ParameterSetName='Serve')][switch]$Ollama,
    [Parameter(ParameterSetName='Serve')][Parameter(ParameterSetName='Replay')][ValidateRange(1024,65535)][int]$Port = 18086,
    [Parameter(ParameterSetName='Replay',Mandatory)][string]$Replay,
    [Parameter(ParameterSetName='Replay')][ValidateSet('gemini','ollama')][string]$Provider = 'gemini',
    [Parameter(ParameterSetName='Replay')][switch]$ConfirmFreeTier,
    [Parameter(ParameterSetName='Replay')][switch]$Preview,
    [Parameter(ParameterSetName='Replay')][switch]$UseMcp
)
$ErrorActionPreference = 'Stop'
if ($Replay) { $reportPath = (Resolve-Path -LiteralPath $Replay).Path }
Push-Location (Join-Path $PSScriptRoot 'ai/investigator')
try {
    & uv sync --locked --no-python-downloads
    if ($LASTEXITCODE) { throw 'Install Python 3.12 and check the project lockfile.' }
    if ($Evaluate) {
        & .\.venv\Scripts\python.exe evaluate.py
    } elseif ($Test) {
        & .\.venv\Scripts\python.exe -m unittest -v
    } elseif ($TestHistory) {
        & "$PSScriptRoot/infrastructure/history/start.ps1"
        & .\.venv\Scripts\python.exe -m unittest -v history_integration
    } elseif ($Action) {
        if ($Action -eq 'register' -and !$HealthPort) { throw 'Provide -HealthPort for registration.' }
        & "$PSScriptRoot/infrastructure/history/start.ps1"
        $options = @($Action.ToLowerInvariant(), $Application)
        if ($Action -eq 'register') { $options += @('--port', $HealthPort, '--path', $HealthPath) }
        & .\.venv\Scripts\python.exe register.py @options
    } elseif ($Replay) {
        $options = @('--provider', $Provider.ToLowerInvariant())
        if ($Preview) { $options += '--preview' }
        if ($ConfirmFreeTier) { $options += '--confirm-free-tier' }
        if ($UseMcp) { $options += @('--mcp-port', $Port) }
        & .\.venv\Scripts\python.exe replay.py $reportPath @options
    } else {
        & "$PSScriptRoot/infrastructure/history/start.ps1"
        $factory = if ($Ollama) { 'history:local_app' } else { 'history:default_app' }
        & .\.venv\Scripts\python.exe -m uvicorn $factory --factory --host 127.0.0.1 --port $Port --no-proxy-headers
    }
    if ($LASTEXITCODE) { throw 'Investigator command failed.' }
} finally { Pop-Location }
