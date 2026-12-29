[CmdletBinding()]
param([string]$JavaHome=$env:JAVA_HOME, [switch]$Offline)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'rust-env.ps1')
if(-not $JavaHome){$JavaHome=Split-Path (Split-Path (Get-Command javac.exe).Source -Parent) -Parent}

# MinGW ld cannot resolve object names in some non-ASCII directories.
# Place all intermediate outputs in an ASCII directory, including proc macros.
$testRoot=Join-Path ([IO.Path]::GetTempPath()) ('ZirconPods-tests-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testRoot | Out-Null
$native=Join-Path $testRoot 'target'
$cargoArgs=@('--manifest-path',(Join-Path $PSScriptRoot 'rust\Cargo.toml'),'--target-dir',$native,'--locked')
if($Offline){$cargoArgs+='--offline'}
& cargo test @cargoArgs
if($LASTEXITCODE -ne 0){throw 'Rust core tests failed'}
& cargo build @cargoArgs
if($LASTEXITCODE -ne 0){throw 'Rust host JNI build failed'}

$sourceRoot=Join-Path $PSScriptRoot 'app\src\main\java\local\roselink\lite'
$tests=Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'tests') -Filter '*Test.java' -File | Sort-Object Name
$sources=Get-ChildItem -LiteralPath $sourceRoot -Filter '*.java' -File | Where-Object {
    -not (Select-String -Path $_.FullName -Pattern '^import (android|androidx|kotlin)\.')
}
& (Join-Path $JavaHome 'bin\javac.exe') --release 8 -encoding UTF-8 -d $testRoot $sources.FullName $tests.FullName
if($LASTEXITCODE -ne 0){throw 'JNI regression test compilation failed'}
foreach($test in $tests) {
    $testArgs=@('-Xcheck:jni',"-Djava.library.path=$native\debug",'-cp',$testRoot,"local.roselink.lite.$($test.BaseName)")
    if ($test.BaseName -eq 'GraphicEqFileTest') { $testArgs+=Join-Path $PSScriptRoot 'app\src\main\assets\eq_styles' }
    if ($test.BaseName -eq 'ProductCatalogTest') { $testArgs+=Join-Path $PSScriptRoot 'app\src\main\assets' }
    & (Join-Path $JavaHome 'bin\java.exe') @testArgs
    if($LASTEXITCODE -ne 0){throw "Failed $($test.BaseName)"}
}
Write-Output "Passed $($tests.Count) host suites using the native library."
