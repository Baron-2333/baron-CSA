param(
    [string]$Jdk = $env:JAVA_HOME,
    [Parameter(Mandatory = $true)][string]$ModrinthMeta,
    [string]$Python = 'python.exe'
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME to JDK 25 or pass -Jdk.' }
& $Python -B (Join-Path $PSScriptRoot 'build.py') --jdk $Jdk --modrinth-meta $ModrinthMeta
if ($LASTEXITCODE -ne 0) { throw "Offline build failed: $LASTEXITCODE" }
