# Builds lcd-subpixel-plugin.zip (Settings > Plugins > Install Plugin from Disk) without Gradle,
# compiling against the jars of an installed or unpacked 2026.3+ IntelliJ-based IDE.
# Works on Windows PowerShell 5.1 and pwsh 7 (Linux/macOS, used by CI).
param(
    [string]$Ide = "$env:LOCALAPPDATA\Programs\CLion",
    [string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { Join-Path $Ide 'jbr' }),
    # Plugin version written into plugin.xml (CI passes the git tag without the leading 'v').
    [string]$Version = ''
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$out = Join-Path $root 'out'
$exe = if ([System.IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
$javac = Join-Path (Join-Path $Jdk 'bin') "javac$exe"
if (-not (Test-Path $javac)) { throw "javac not found: $javac (pass -Jdk or set JAVA_HOME to a JDK 25+)" }
$ideLib = Join-Path $Ide 'lib'
if (-not (Test-Path $ideLib)) { throw "IDE lib folder not found: $ideLib (pass -Ide)" }

# 1. Agent jar (embedded into the plugin)
& (Join-Path (Join-Path (Split-Path $root -Parent) 'lcd-bgr-agent') 'build.ps1') -Jdk $Jdk | Out-Null
$agentJar = Join-Path (Split-Path $root -Parent) (Join-Path 'lcd-bgr-agent' (Join-Path 'out' 'lcd-bgr-agent.jar'))

Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
$classes = Join-Path $out 'classes'
New-Item -ItemType Directory -Force (Join-Path $classes 'agent') | Out-Null

# 2. Compile plugin classes against the IDE jars + the bundled JNA module
$jna = Get-ChildItem (Join-Path $Ide 'plugins') -Recurse -Filter 'intellij.libraries.jna.jar' | Select-Object -First 1
if (-not $jna) { throw 'intellij.libraries.jna.jar not found in IDE plugins' }
$cp = (Join-Path $ideLib '*') + [System.IO.Path]::PathSeparator + $jna.FullName
$sources = Get-ChildItem (Join-Path $root 'src') -Recurse -Filter *.java | ForEach-Object FullName
& $javac --release 25 -nowarn -cp $cp -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
Copy-Item (Join-Path (Join-Path $root 'resources') '*') $classes -Recurse -Force   # plugin.xml, icons
if ($Version) {
    if ($Version -notmatch '^\d+(\.\d+){1,3}([-.][0-9A-Za-z.]+)?$') { throw "bad version: $Version" }
    $xmlPath = Join-Path (Join-Path $classes 'META-INF') 'plugin.xml'
    $xml = [System.IO.File]::ReadAllText($xmlPath)
    $xml = [regex]::Replace($xml, '<version>[^<]*</version>', "<version>$Version</version>")
    [System.IO.File]::WriteAllText($xmlPath, $xml, (New-Object System.Text.UTF8Encoding($false)))
}
Copy-Item $agentJar (Join-Path (Join-Path $classes 'agent') 'lcd-bgr-agent.jar')

# 3. Pack: plugin jar, then the distributable zip lcd-subpixel/lib/lcd-subpixel.jar
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
function New-ZipFromDir([string]$dir, [string]$zipPath) {
    $zip = [System.IO.Compression.ZipFile]::Open($zipPath, 'Create')
    try {
        $base = (Resolve-Path $dir).Path
        Get-ChildItem $base -Recurse -File | ForEach-Object {
            $name = $_.FullName.Substring($base.Length + 1).Replace('\', '/')
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $_.FullName, $name) | Out-Null
        }
    } finally { $zip.Dispose() }
}
$dist = Join-Path $out 'dist'
$libDir = Join-Path $dist (Join-Path 'lcd-subpixel' 'lib')
New-Item -ItemType Directory -Force $libDir | Out-Null
New-ZipFromDir $classes (Join-Path $libDir 'lcd-subpixel.jar')
$zipOut = Join-Path $out 'lcd-subpixel-plugin.zip'
New-ZipFromDir $dist $zipOut
Write-Host "Built $zipOut"
