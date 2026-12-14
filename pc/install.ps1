$ErrorActionPreference = 'Stop'
$dir = Join-Path $env:LOCALAPPDATA 'EEKillSwitch'
New-Item -ItemType Directory -Force $dir | Out-Null
Copy-Item (Join-Path $PSScriptRoot 'killswitch.ps1') $dir -Force

$script = Join-Path $dir 'killswitch.ps1'
$cmd = "powershell.exe -NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$script`""
Set-ItemProperty -Path 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name 'EEKillSwitch' -Value $cmd

Start-Process powershell.exe -WindowStyle Hidden -ArgumentList `
    '-NoProfile','-WindowStyle','Hidden','-ExecutionPolicy','Bypass','-File',"`"$script`""

Write-Host "Done. EE Kill Switch is running and will start at Windows logon."
Write-Host "Log: $dir\log.txt"
