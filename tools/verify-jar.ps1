param(
    [Parameter(Mandatory = $true)][string]$Artifact,
    [Parameter(Mandatory = $true)][string]$Jdk,
    [Parameter(Mandatory = $true)][string]$FabricLoaderJar
)
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $Artifact -PathType Leaf)) { throw "Missing mod JAR: $Artifact" }
$Artifact = (Resolve-Path -LiteralPath $Artifact).Path
$FabricLoaderJar = (Resolve-Path -LiteralPath $FabricLoaderJar).Path
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($Artifact)
try {
    $entry = $zip.GetEntry('fabric.mod.json')
    if (!$entry) { throw 'JAR does not contain fabric.mod.json' }
    $reader = [IO.StreamReader]::new($entry.Open())
    try { $mod = $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
    if ($mod.id -cne 'b23_csa' -or $mod.environment -cne 'client' -or
        $mod.depends.minecraft -cne '26.3' -or $mod.depends.fabricloader -cne '>=0.20.1' -or
        $mod.depends.java -cne '>=25') {
        throw 'Incorrect mod identity or compatibility metadata'
    }
    if (@($mod.entrypoints.client).Count -ne 1 -or !$mod.entrypoints.client[0]) {
        throw 'Expected a single client entrypoint'
    }
    $entrypoint = [string]$mod.entrypoints.client[0]
    if (!$zip.GetEntry($entrypoint.Replace('.', '/') + '.class')) { throw 'Entrypoint class missing' }
    if ($zip.Entries | Where-Object { $_.FullName -match '^(net/minecraft/|net/fabricmc/|META-INF/jars/)' }) {
        throw 'The mod JAR unexpectedly bundles game or loader classes'
    }
} finally { $zip.Dispose() }
& "$Jdk\bin\java.exe" '-cp' ($Artifact + [IO.Path]::PathSeparator + $FabricLoaderJar) `
    "$PSScriptRoot\VerifyEntrypoint.java" $entrypoint
if ($LASTEXITCODE -ne 0) { throw "Entrypoint smoke test failed: $LASTEXITCODE" }
Write-Host "JAR verified: $($mod.id) $($mod.version)"
