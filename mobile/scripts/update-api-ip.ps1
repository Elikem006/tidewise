# Points the app at this laptop: finds its current Wi-Fi / hotspot IPv4 address and writes
#   EXPO_PUBLIC_API_URL=http://<ip>:8080
# into mobile/.env.local (created from .env.example if missing). Run it whenever the phone can't reach
# the backend after reconnecting, because the hotspot hands out a new address. (Adapted from Tally.)

$ErrorActionPreference = "Stop"

$root = Join-Path $PSScriptRoot ".."
$envFile = Join-Path $root ".env.local"
$port = 8080

$connProfile = Get-NetConnectionProfile | Where-Object { $_.IPv4Connectivity -in @("Internet", "LocalNetwork") } | Select-Object -First 1
if (-not $connProfile) {
    Write-Error "No connected Wi-Fi or hotspot found. Connect the laptop to the same network as the phone."
    exit 1
}

$ip = (Get-NetIPAddress -InterfaceAlias $connProfile.InterfaceAlias -AddressFamily IPv4 |
    Where-Object { $_.IPAddress -notlike "169.254.*" } |
    Select-Object -First 1).IPAddress
if (-not $ip) {
    Write-Error "Could not find an IPv4 address on '$($connProfile.InterfaceAlias)'."
    exit 1
}

$line = "EXPO_PUBLIC_API_URL=http://${ip}:${port}"
if (-not (Test-Path $envFile)) {
    Set-Content -Path $envFile -Value $line -Encoding ascii
} else {
    $content = Get-Content $envFile -Raw
    if ($content -match 'EXPO_PUBLIC_API_URL=') {
        $content = $content -replace 'EXPO_PUBLIC_API_URL=[^\r\n]*', $line
    } else {
        $content = $content.TrimEnd() + "`r`n" + $line
    }
    Set-Content -Path $envFile -Value $content -NoNewline -Encoding ascii
}

Write-Host "API URL -> http://${ip}:${port} (adapter: $($connProfile.InterfaceAlias))" -ForegroundColor Green
Write-Host "Restart Expo with: npx expo start --clear" -ForegroundColor Cyan
