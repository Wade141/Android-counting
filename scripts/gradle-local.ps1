# Work around Java NIO Unix-domain socket failures under packaged Windows hosts.
param([string[]]$Tasks = @(':app:compileDebugKotlin'))
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$tempPath = Join-Path $projectRoot 'build/java-tmp'
New-Item -ItemType Directory -Force $tempPath | Out-Null
$previousOptions = $env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_TOOL_OPTIONS = "$previousOptions -Djdk.net.unixdomain.tmpdir=$($tempPath.Replace('\','/'))".Trim()
    Push-Location $projectRoot
    try { & ./gradlew.bat @Tasks --console=plain; $buildExit = $LASTEXITCODE }
    finally { Pop-Location }
} finally { $env:JAVA_TOOL_OPTIONS = $previousOptions }
exit $buildExit
