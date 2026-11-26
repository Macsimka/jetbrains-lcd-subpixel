# Builds lcd-bgr-agent.jar (needs JDK 25+: uses java.lang.classfile). Works on Windows PowerShell 5.1 and pwsh 7 (Linux/macOS).
# -Jdk defaults to $env:JAVA_HOME, else CLion's bundled JBR on Windows.
param([string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$env:LOCALAPPDATA\Programs\CLion\jbr" }))
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$out = Join-Path $root 'out'
$exe = if ([System.IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
$javac = Join-Path (Join-Path $Jdk 'bin') "javac$exe"
if (-not (Test-Path $javac)) { throw "javac not found: $javac (pass -Jdk or set JAVA_HOME to a JDK 25+)" }

Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $out 'classes') | Out-Null

$sources = Get-ChildItem (Join-Path $root 'src') -Recurse -Filter *.java | ForEach-Object FullName
& $javac --release 25 -d (Join-Path $out 'classes') @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

$manifest = "Premain-Class: lcdfix.Agent`nAgent-Class: lcdfix.Agent`nBoot-Class-Path: lcd-bgr-agent.jar`nCan-Retransform-Classes: true`nCan-Redefine-Classes: true`n`n"

# Pack by hand (JBR has no jar tool): forward-slash entry names, manifest first.
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$jarPath = Join-Path $out 'lcd-bgr-agent.jar'
$zip = [System.IO.Compression.ZipFile]::Open($jarPath, 'Create')
try {
    $entry = $zip.CreateEntry('META-INF/MANIFEST.MF')
    $w = New-Object System.IO.StreamWriter($entry.Open(), (New-Object System.Text.ASCIIEncoding))
    $w.Write($manifest); $w.Close()
    $base = (Resolve-Path (Join-Path $out 'classes')).Path
    Get-ChildItem $base -Recurse -File | ForEach-Object {
        $name = $_.FullName.Substring($base.Length + 1).Replace('\', '/')
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $_.FullName, $name) | Out-Null
    }
} finally { $zip.Dispose() }

& $javac -d (Join-Path $out 'test') (Join-Path (Join-Path $root 'test') 'LcdProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'test javac failed' }
Write-Host "Built $jarPath"
