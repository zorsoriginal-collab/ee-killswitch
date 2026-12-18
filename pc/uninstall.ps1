Remove-ItemProperty -Path 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name 'NLKillSwitch' -ErrorAction SilentlyContinue
Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" |
    Where-Object { $_.CommandLine -match 'NLKillSwitch\\killswitch\.ps1' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
Write-Host "NL Kill Switch stopped and removed from startup."
