& {
    $ErrorActionPreference = 'Stop'
    $path = Join-Path $PSScriptRoot '.env'
    if (!(Test-Path $path)) {
        @("CM_DB_PASSWORD=$([guid]::NewGuid().ToString('N'))",
          "CM_S3_SECRET=$([guid]::NewGuid().ToString('N'))") | Set-Content -Encoding ASCII -Path $path
    }
    $configText = [IO.File]::ReadAllText($path)
    $updatedText = $configText
    foreach ($name in 'CM_EMPLOYEE_PASSWORD','CM_MANAGER_PASSWORD','CM_BACKUP_PASSWORD') {
        if ($updatedText -notmatch "(?m)^$name=") {
            if ($updatedText -and !$updatedText.EndsWith("`n")) { $updatedText += "`r`n" }
            $updatedText += "$name=$([guid]::NewGuid().ToString('N'))`r`n"
        } elseif ($name -ne 'CM_BACKUP_PASSWORD' -and $updatedText -match "(?m)^$name=[ \t]*(?=\r?$)") {
            $updatedText = $updatedText -replace "(?m)^$name=[ \t]*(?=\r?$)", "$name=$([guid]::NewGuid().ToString('N'))"
        }
    }
    foreach ($name in 'CM_DB_PASSWORD','CM_S3_SECRET','CM_EMPLOYEE_PASSWORD','CM_MANAGER_PASSWORD','CM_BACKUP_PASSWORD') {
        $entries = @($updatedText -split '\r?\n' | Where-Object { $_ -match "^$name=" })
        if ($entries.Count -ne 1 -or $entries[0] -notmatch "^$name=(\w+)$") {
            throw "Check $name in .env. Expected one nonempty entry with letters, numbers or underscores. Preserve existing storage credentials."
        }
        Set-Item "Env:$name" $Matches[1]
    }
    if ($updatedText -cne $configText) {
        if ([IO.File]::ReadAllText($path) -cne $configText) { throw 'The .env file changed. Run setup again.' }
        [IO.File]::WriteAllText($path, $updatedText)
    }
    if ($env:JAVA_TOOL_OPTIONS -notmatch '(^| )-Duser.timezone=UTC( |$)') {
        $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS -Duser.timezone=UTC".Trim()
    }
}
