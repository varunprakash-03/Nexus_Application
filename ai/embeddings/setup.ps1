param([switch]$Answers)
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
    if ($Answers) {
        $base = 'https://huggingface.co/Xenova/flan-t5-small/resolve/311454e83bc784267fd7eef5940ee854144abbec'
        Install-EmbeddingAsset 'tokenizer.json' 'flan.json' 'd7af4599a1914d04aaf44839418757f40ccca4c78033edeba369484978378335'
        Install-EmbeddingAsset 'onnx/encoder_model_quantized.onnx' 'encoder.onnx' '968ce399b8dcdfd4c36833db51e9f78f327f7272ee9e2777fc2b3c8693208e90'
        Install-EmbeddingAsset 'onnx/decoder_model_quantized.onnx' 'decoder.onnx' '7f090cbd1281a9c896a070b424ceb18df45da6e78d16895a14c72387708db216'
        Write-Output 'Verified local FLAN-T5 assets.'
    }
} finally { Pop-Location }
