$path = Join-Path $PSScriptRoot '.env'
if (!(Test-Path $path)) {
    @("CM_DB_PASSWORD=$([guid]::NewGuid().ToString('N'))",
      "CM_S3_SECRET=$([guid]::NewGuid().ToString('N'))") | Set-Content -Encoding ASCII -Path $path
}
foreach ($name in 'CM_EMPLOYEE_PASSWORD','CM_MANAGER_PASSWORD','CM_BACKUP_PASSWORD') {
    if (!(Select-String -Quiet -Path $path -Pattern "^$name=")) {
        Add-Content -Encoding ASCII -Path $path -Value "$name=$([guid]::NewGuid().ToString('N'))"
    }
}
foreach ($line in Get-Content $path) {
    if ($line -match '^(CM_DB_PASSWORD|CM_S3_SECRET|CM_EMPLOYEE_PASSWORD|CM_MANAGER_PASSWORD|CM_BACKUP_PASSWORD)=(\w+)$') {
        Set-Item "Env:$($Matches[1])" $Matches[2]
    }
}
if ($env:JAVA_TOOL_OPTIONS -notmatch '(^| )-Duser.timezone=UTC( |$)') {
    $env:JAVA_TOOL_OPTIONS = "$env:JAVA_TOOL_OPTIONS -Duser.timezone=UTC".Trim()
}
