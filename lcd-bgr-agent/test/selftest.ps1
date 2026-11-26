# Headless self-test of the built agent: renders LCD text into a BufferedImage and checks the
# R/B fringe order (plain JDK = RGB; with the agent forcing BGR = BGR; dynamic attach flips it at runtime).
param(
    [string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$env:LOCALAPPDATA\Programs\CLion\jbr" }),
    [string]$Font = 'Dialog'
)
$ErrorActionPreference = 'Stop'
$agentRoot = Split-Path $PSScriptRoot -Parent
$exe = if ([System.IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
$java = Join-Path (Join-Path $Jdk 'bin') "java$exe"
$jar = Join-Path $agentRoot (Join-Path 'out' 'lcd-bgr-agent.jar')
$cp = Join-Path $agentRoot (Join-Path 'out' 'test')
$failures = 0

function Assert-Probe([string]$name, [string[]]$javaArgs, [string[]]$expect) {
    $ErrorActionPreference = 'Continue' # the agent logs to stderr; Windows PowerShell 5.1 would treat that as fatal
    $output = & $java @javaArgs 2>&1 | ForEach-Object { "$_" }
    $text = $output -join "`n"
    foreach ($e in $expect) {
        if ($text -notmatch [regex]::Escape($e)) {
            Write-Host "FAIL $name - expected '$e'`n$text"
            $script:failures++
            return
        }
    }
    Write-Host "ok   $name"
}

Assert-Probe 'no agent renders RGB' @('-Djava.awt.headless=true', '-cp', $cp, 'LcdProbe', 'image', $Font) @('-> RGB order')
Assert-Probe 'agent forces BGR' @("-javaagent:$jar=offscreen=bgr", '-Djava.awt.headless=true', '-cp', $cp, 'LcdProbe', 'image', $Font) @('lcdfix: patched sun/java2d/SunGraphics2D', '-> BGR order')
Assert-Probe 'agent disabled keeps RGB' @("-javaagent:$jar=offscreen=bgr,enabled=false", '-Djava.awt.headless=true', '-cp', $cp, 'LcdProbe', 'image', $Font) @('-> RGB order')
Assert-Probe 'dynamic attach flips at runtime' @('-Djdk.attach.allowAttachSelf=true', '-Djava.awt.headless=true', '-cp', $cp, 'LcdProbe', 'attach', $Font, $jar) @('before attach', 'RGB order', 'lcdfix: installed', 'after attach', 'BGR order')

if ($failures -gt 0) { throw "$failures self-test(s) failed" }
Write-Host 'All agent self-tests passed.'
