$ErrorActionPreference = 'Stop'
$base = 'https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/751bff37182d3f1213fa05d7196b954e230abad9'
function Install-EmbeddingAsset($remote, $name, $digest) {
    $destination = Join-Path $PSScriptRoot "model/$name"
    if (!(Test-Path -LiteralPath $destination)) {
        $temp = "$destination.$([guid]::NewGuid()).part"
        curl.exe --fail --silent --show-error --location --proto '=https' "$base/$remote" --output $temp
        if ($LASTEXITCODE -or (Get-FileHash -LiteralPath $temp).Hash -ne $digest) {
            throw "Download or checksum failed for $name"
        }
        Move-Item -LiteralPath $temp -Destination $destination
    }
    if ((Get-FileHash -LiteralPath $destination).Hash -ne $digest) {
        throw "Unexpected local file for $name"
    }
}
Push-Location $PSScriptRoot
try {
    uv sync --locked --no-python-downloads --cache-dir .uv-cache
    if ($LASTEXITCODE) { throw 'Check uv and Python 3.12.' }
    if (!(Test-Path -LiteralPath model)) { New-Item -ItemType Directory -Path model | Out-Null }
    Install-EmbeddingAsset 'tokenizer.json' 'tokenizer.json' 'da0e79933b9ed51798a3ae27893d3c5fa4a201126cef75586296df9b4d2c62a0'
    Install-EmbeddingAsset 'onnx/model_quantized.onnx' 'model.onnx' 'afdb6f1a0e45b715d0bb9b11772f032c399babd23bfc31fed1c170afc848bdb1'
    Write-Output 'Verified local MiniLM assets.'
} finally { Pop-Location }
