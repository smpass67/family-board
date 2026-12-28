<#
.SYNOPSIS
    Re-enables Fire TV packages disabled from debloat_packages.txt and resets privacy/DNS tweaks.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Device,
    [string]$AdbPath = "",
    [string]$ListFile = (Join-Path $PSScriptRoot "debloat_packages.txt"),
    [switch]$ResetDns,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"
if (-not $AdbPath) {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $AdbPath = $cmd.Source } else { throw "adb not found in PATH. Pass -AdbPath <path to adb.exe>." }
}
if ($Device -notmatch ':\d+$') { $Device = "$Device`:5555" }

& $AdbPath connect $Device | Out-Host
$pkgs = Get-Content $ListFile | Where-Object { $_ -match '^[a-zA-Z0-9_.]+\b' } | ForEach-Object { ($_ -split '\s+')[0].Trim() }

foreach ($pkg in $pkgs) {
    if ($DryRun) {
        Write-Host "[DRY-RUN] adb -s $Device shell pm enable $pkg"
    } else {
        & $AdbPath -s $Device shell "pm enable $pkg" | Out-Host
    }
}

if ($ResetDns) {
    if ($DryRun) {
        Write-Host "[DRY-RUN] settings put global private_dns_mode opportunistic"
    } else {
        & $AdbPath -s $Device shell "settings put global private_dns_mode opportunistic" | Out-Host
        & $AdbPath -s $Device shell "settings delete global private_dns_specifier" | Out-Host
    }
}
Write-Host "Done." -ForegroundColor Green
