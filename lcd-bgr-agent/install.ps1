# Installs lcd-bgr-agent into JetBrains IDE user vmoptions (Help | Edit Custom VM Options file).
# Usage: .\install.ps1 [-AgentArgs "primary=bgr,other=rgb"] [-Products CLion,Rider,RustRover] [-Uninstall]
# Restart the IDE afterwards and set Settings | Appearance | Antialiasing: IDE = Subpixel, Editor = Subpixel.
param(
    [string]$AgentArgs = 'primary=bgr,other=rgb',
    [string[]]$Products = @('CLion', 'Rider', 'RustRover', 'IntelliJIdea', 'PyCharm', 'WebStorm', 'GoLand', 'DataGrip', 'PhpStorm'),
    [switch]$Uninstall
)
$ErrorActionPreference = 'Stop'
$installDir = Join-Path $env:LOCALAPPDATA 'lcd-bgr-agent'
$jar = Join-Path $installDir 'lcd-bgr-agent.jar'
$marker = 'lcd-bgr-agent.jar'

if (-not $Uninstall) {
    $built = Join-Path $PSScriptRoot 'out\lcd-bgr-agent.jar'
    if (-not (Test-Path $built)) { throw "Build first: $PSScriptRoot\build.ps1" }
    New-Item -ItemType Directory -Force $installDir | Out-Null
    Copy-Item $built $jar -Force
}

$exeNames = @{ CLion = 'clion64'; Rider = 'Rider64'; RustRover = 'rustrover64'; IntelliJIdea = 'idea64';
               PyCharm = 'pycharm64'; WebStorm = 'webstorm64'; GoLand = 'goland64'; DataGrip = 'datagrip64'; PhpStorm = 'phpstorm64' }

foreach ($product in $Products) {
    # Newest config dir per product, e.g. %APPDATA%\JetBrains\CLion2026.3
    $dir = Get-ChildItem (Join-Path $env:APPDATA 'JetBrains') -Directory -Filter "$product20*" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if (-not $dir) { continue }
    $file = Join-Path $dir.FullName "$($exeNames[$product]).exe.vmoptions"
    $lines = @()
    if (Test-Path $file) { $lines = @(Get-Content $file) }
    $kept = @($lines | Where-Object { $_ -notmatch [regex]::Escape($marker) })
    if (-not $Uninstall) {
        $kept += "-javaagent:$jar=$AgentArgs"
    }
    if (-not (Test-Path $file) -and $Uninstall) { continue }
    Set-Content -Encoding ascii $file $kept
    $state = if ($Uninstall) { 'removed from' } else { 'installed into' }
    Write-Host "$state $file"
}
if ($Uninstall) { Write-Host "Agent jar left at $jar (delete it after restarting the IDEs)." }
