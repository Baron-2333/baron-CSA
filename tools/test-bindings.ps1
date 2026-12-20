param([string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { throw 'Set JAVA_HOME to a JDK or pass -Jdk.' }
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$root = Split-Path -Parent $PSScriptRoot
$storage = Join-Path $root 'src\main\java\b23\csa\storage'
$test = Join-Path $root 'src\test\java\b23\csa\storage\BindingStoreTest.java'
$work = Join-Path $root ('build\test-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
$data = Join-Path $work 'data'
$oldTemp = $env:TEMP
$oldTmp = $env:TMP
[IO.Directory]::CreateDirectory($classes) | Out-Null
try {
    $env:TEMP = $work
    $env:TMP = $work
    $sources = @($test)
    if (Test-Path -LiteralPath $storage -PathType Container) {
        $sources += @(Get-ChildItem -LiteralPath $storage -Filter '*.java' -File | Select-Object -ExpandProperty FullName)
    }
    & "$Jdk\bin\javac.exe" -encoding UTF-8 --release 25 -proc:none -d $classes @sources
    if ($LASTEXITCODE -ne 0) { throw "Binding test compilation failed: $LASTEXITCODE" }
    & "$Jdk\bin\java.exe" "-Djava.io.tmpdir=$work" -cp $classes b23.csa.storage.BindingStoreTest $data
    if ($LASTEXITCODE -ne 0) { throw "Binding tests failed: $LASTEXITCODE" }
} finally {
    $env:TEMP = $oldTemp
    $env:TMP = $oldTmp
    Remove-Item -LiteralPath $work -Recurse -Force
}
