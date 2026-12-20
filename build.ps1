param(
    [string]$Jdk = $env:JAVA_HOME,
    [Parameter(Mandatory = $true)][string]$FabricLoaderJar
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME to JDK 25 or pass -Jdk.' }
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$FabricLoaderJar = (Resolve-Path -LiteralPath $FabricLoaderJar).Path
foreach ($tool in 'java', 'javac', 'jar') {
    if (!(Test-Path -LiteralPath "$Jdk\bin\$tool.exe" -PathType Leaf)) {
        throw "Could not find $tool.exe in the selected JDK"
    }
}
$resources = Join-Path $PSScriptRoot 'src\main\resources'
$mod = Get-Content -LiteralPath "$resources\fabric.mod.json" -Raw -Encoding UTF8 | ConvertFrom-Json
if ($mod.version -cnotmatch '\A[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?\z') {
    throw 'Invalid mod version for the artifact filename'
}
$sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot\src\main\java" -Recurse -File -Filter '*.java' |
    Select-Object -ExpandProperty FullName)
if (!$sources) { throw 'No mod Java sources were found' }
$libs = Join-Path $PSScriptRoot 'build\libs'
$work = Join-Path $PSScriptRoot ('build\work-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
$filename = "b23-csa-$($mod.version).jar"
$artifact = Join-Path $libs $filename
$candidate = Join-Path $work $filename
New-Item -ItemType Directory -Path $classes, $libs -Force | Out-Null
$env:TEMP = $work
$env:TMP = $work
try {
    & "$Jdk\bin\javac.exe" -encoding UTF-8 --release 25 -proc:none `
        -classpath $FabricLoaderJar -d $classes @sources
    if ($LASTEXITCODE -ne 0) { throw "Java compilation failed: $LASTEXITCODE" }
    & "$Jdk\bin\jar.exe" --create --file $candidate -C $classes . -C $resources .
    if ($LASTEXITCODE -ne 0) { throw "JAR packaging failed: $LASTEXITCODE" }
    & "$PSScriptRoot\tools\verify-jar.ps1" -Artifact $candidate -Jdk $Jdk -FabricLoaderJar $FabricLoaderJar
    Move-Item -LiteralPath $candidate -Destination $artifact -Force
    Write-Host "Built: $artifact"
} finally {
    Remove-Item -LiteralPath $work -Recurse -Force
}
