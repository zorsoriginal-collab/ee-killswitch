# EE Kill Switch для Windows: закрывает приложение Claude, если IP не эстонский.
# Запускается автоматически при входе в систему (см. install.ps1).

$Allowed       = 'EE'
$RecheckSec    = 60     # как часто перепроверять IP, если сеть не менялась
$AppPathRegex  = 'AnthropicClaude|\\WindowsApps\\[^\\]*Claude|\\Programs\\Claude'  # только приложение Claude, не Claude Code CLI

[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$dir = Join-Path $env:LOCALAPPDATA 'EEKillSwitch'
New-Item -ItemType Directory -Force $dir | Out-Null
$logFile = Join-Path $dir 'log.txt'

function Log($msg) {
    try {
        if ((Test-Path $logFile) -and (Get-Item $logFile).Length -gt 200KB) { Remove-Item $logFile -Force }
        Add-Content $logFile ("{0:yyyy-MM-dd HH:mm:ss}  {1}" -f (Get-Date), $msg)
    } catch {}
}

# Только один экземпляр.
$mutex = New-Object System.Threading.Mutex($false, 'Local\EEKillSwitch')
if (-not $mutex.WaitOne(0)) { exit }

$sources = @(
    @{ Url = 'https://www.cloudflare.com/cdn-cgi/trace'; Parse = { param($t) if ($t -match 'loc=([A-Z]{2})') { $Matches[1] } } },
    @{ Url = 'https://ipinfo.io/country';                Parse = { param($t) $x = $t.Trim().ToUpper(); if ($x -match '^[A-Z]{2}$') { $x } } },
    @{ Url = 'https://ipwho.is/';                        Parse = { param($t) if ($t -match '"country_code"\s*:\s*"([A-Za-z]{2})"') { $Matches[1].ToUpper() } } }
)

# Страна считается известной, если двое ответили одинаково (или ответил один, остальные упали).
# Расхождение или отсутствие ответов даёт $null: это «не Эстония».
function Get-Country {
    $counts = @{}
    foreach ($s in $sources) {
        try {
            $text = [string](Invoke-WebRequest -Uri $s.Url -UseBasicParsing -TimeoutSec 4).Content
            $c = & $s.Parse $text
            if ($c) {
                $counts[$c] = 1 + [int]$counts[$c]
                if ($counts[$c] -ge 2) { return $c }
            }
        } catch {}
    }
    if ($counts.Count -eq 1) { return @($counts.Keys)[0] }
    return $null
}

function Stop-ClaudeApp {
    $killed = 0
    Get-Process -ErrorAction SilentlyContinue | ForEach-Object {
        $p = $null
        try { $p = $_.Path } catch {}
        if ($p -and $p -match $AppPathRegex) {
            try { Stop-Process -Id $_.Id -Force -ErrorAction Stop; $killed++ } catch {}
        }
    }
    if ($killed) { Log "Закрыто процессов Claude: $killed" }
}

# При смене сети (VPN вкл/выкл, Wi-Fi) прежний результат сбрасывается сразу.
$global:netChanged = $true
Register-ObjectEvent -InputObject ([System.Net.NetworkInformation.NetworkChange]) `
    -EventName NetworkAddressChanged -Action { $global:netChanged = $true } | Out-Null

$country   = $null    # неизвестно = блокируем
$checkedAt = [DateTime]::MinValue
Log "Запущен"

while ($true) {
    if ($global:netChanged) {
        $global:netChanged = $false
        $country = $null                    # сразу «не Эстония», пока не проверим
        Stop-ClaudeApp
        $country = Get-Country
        $checkedAt = Get-Date
        Log "Сеть изменилась, страна: $country"
    }
    elseif (((Get-Date) - $checkedAt).TotalSeconds -ge $RecheckSec) {
        $new = Get-Country
        if ($new -ne $country) { Log "Страна: $country -> $new" }
        $country = $new
        $checkedAt = Get-Date
    }

    if ($country -ne $Allowed) { Stop-ClaudeApp }
    Start-Sleep -Seconds 1
}
