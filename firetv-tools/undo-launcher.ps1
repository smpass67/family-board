<#
.SYNOPSIS
    Disables the CleanYourTV Home redirect and restores stock Amazon Fire TV Home,
    screensaver, and 1.0x animations. Pass -Uninstall to also remove com.gathin.tvhome.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Device,
    [string]$AdbPath = "",
    [switch]$Uninstall
)

$ErrorActionPreference = "Stop"
if (-not $AdbPath) {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { $AdbPath = $cmd.Source } else { throw "adb not found in PATH. Pass -AdbPath <path to adb.exe>." }
}
if ($Device -notmatch ':\d+$') { $Device = "$Device`:5555" }

& $AdbPath connect $Device | Out-Host
& $AdbPath -s $Device shell "settings put secure accessibility_enabled 0"
& $AdbPath -s $Device shell "settings delete secure enabled_accessibility_services"
& $AdbPath -s $Device shell "settings delete global alarm_manager_constants"
& $AdbPath -s $Device shell "settings put global window_animation_scale 1.0"
& $AdbPath -s $Device shell "settings put global transition_animation_scale 1.0"
& $AdbPath -s $Device shell "settings put global animator_duration_scale 1.0"
& $AdbPath -s $Device shell "settings put secure screensaver_components com.amazon.ftv.screensaver/.app.services.ScreensaverService"
& $AdbPath -s $Device shell "settings put secure screensaver_default_component com.amazon.ftv.screensaver/.app.services.ScreensaverService"

if ($Uninstall) {
    Write-Host "Uninstalling com.gathin.tvhome ..." -ForegroundColor Yellow
    & $AdbPath -s $Device uninstall com.gathin.tvhome | Out-Host
}

& $AdbPath -s $Device shell "input keyevent KEYCODE_HOME" | Out-Null
Write-Host "Restored stock Amazon Fire TV Home, screensaver, and 1.0x animations." -ForegroundColor Green
