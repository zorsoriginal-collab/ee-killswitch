# NL Kill Switch for Windows: closes the Claude app when the IP is not in NL, ES or EE.
# Started automatically at logon (see install.ps1).

$Allowed       = @('NL', 'ES', 'EE')
$RecheckSec    = 60     # how often to re-check the IP when the network has not changed
$AppPathRegex  = 'AnthropicClaude|\\WindowsApps\\[^\\]*Claude|\\Programs\\Claude'  # Claude desktop app only, not the Claude Code CLI

[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$dir = Join-Path $env:LOCALAPPDATA 'NLKillSwitch'
New-Item -ItemType Directory -Force $dir | Out-Null
$logFile = Join-Path $dir 'log.txt'

function Log($msg) {
    try {
        if ((Test-Path $logFile) -and (Get-Item $logFile).Length -gt 200KB) { Remove-Item $logFile -Force }
        Add-Content $logFile ("{0:yyyy-MM-dd HH:mm:ss}  {1}" -f (Get-Date), $msg)
    } catch {}
}

# Single instance only.
$mutex = New-Object System.Threading.Mutex($false, 'Local\NLKillSwitch')
if (-not $mutex.WaitOne(0)) { exit }

$sources = @(
    @{ Url = 'https://www.cloudflare.com/cdn-cgi/trace'; Parse = { param($t) if ($t -match 'loc=([A-Z]{2})') { $Matches[1] } } },
    @{ Url = 'https://ipinfo.io/country';                Parse = { param($t) $x = $t.Trim().ToUpper(); if ($x -match '^[A-Z]{2}$') { $x } } },
    @{ Url = 'https://ipwho.is/';                        Parse = { param($t) if ($t -match '"country_code"\s*:\s*"([A-Za-z]{2})"') { $Matches[1].ToUpper() } } }
)

# Country is known if two sources agree (or one answers and the rest fail).
# Disagreement or no answers gives $null, treated as "not allowed".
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
    if ($killed) { Log "Stopped Claude processes: $killed" }
}

# On a network change (VPN on/off, Wi-Fi) the previous result is dropped at once.
$global:netChanged = $true
Register-ObjectEvent -InputObject ([System.Net.NetworkInformation.NetworkChange]) `
    -EventName NetworkAddressChanged -Action { $global:netChanged = $true } | Out-Null

$country   = $null    # unknown = block
$checkedAt = [DateTime]::MinValue
Log "Started"

while ($true) {
    if ($global:netChanged) {
        $global:netChanged = $false
        $country = $null                    # treated as "not allowed" until checked
        Stop-ClaudeApp
        $country = Get-Country
        $checkedAt = Get-Date
        Log "Network changed, country: $country"
    }
    elseif (((Get-Date) - $checkedAt).TotalSeconds -ge $RecheckSec) {
        $new = Get-Country
        if ($new -ne $country) { Log "Country: $country -> $new" }
        $country = $new
        $checkedAt = Get-Date
    }

    if ($country -notin $Allowed) { Stop-ClaudeApp }
    Start-Sleep -Seconds 1
}
