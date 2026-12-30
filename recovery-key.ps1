$ErrorActionPreference = 'Stop'
$folder = Join-Path $PSScriptRoot 'secrets'
$path = Join-Path $folder 'leave.properties'
if (!(Test-Path -LiteralPath $folder)) { New-Item -ItemType Directory -Path $folder | Out-Null }
if (!(Test-Path -LiteralPath $path)) {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $value = [Convert]::ToBase64String($bytes)
    New-Item -ItemType File -Path $path -Value "CM_RECOVERY_KEY=$value" | Out-Null
}
'--spring.config.additional-location=file:./secrets/leave.properties'
