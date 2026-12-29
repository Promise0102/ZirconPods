# Host integration tests only. Run after restoring the project's Gradle and Cargo dependencies.
[CmdletBinding()]
param([string]$JavaHome=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
$android=(Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
. (Join-Path $android 'rust-env.ps1')
if(-not $JavaHome){ $JavaHome=Split-Path (Split-Path (Get-Command javac.exe).Source -Parent) -Parent }
$gradle=if($env:GRADLE_USER_HOME){$env:GRADLE_USER_HOME}else{Join-Path $env:USERPROFILE '.gradle'}
$cache=Join-Path $gradle 'caches\modules-2\files-2.1'
$java=Join-Path $JavaHome 'bin\java.exe'
$javac=Join-Path $JavaHome 'bin\javac.exe'
$src=Join-Path $android 'app\src\main\java\local\roselink\lite'
$tmp=Join-Path ([IO.Path]::GetTempPath()) ('RosePods-device-store-'+[guid]::NewGuid().ToString('N'))
$classes=Join-Path $tmp 'classes'
$kotlin=Join-Path $tmp 'kotlin'
$native=Join-Path $tmp 'target'
New-Item -ItemType Directory -Path $classes,$kotlin | Out-Null

# Use the Android project's Kotlin compiler, without Gradle or an emulator.
$compiler=@(foreach($artifact in @(
    'org.jetbrains.kotlin/kotlin-stdlib/2.0.21',
    'org.jetbrains.kotlin/kotlin-compiler-embeddable/2.0.21',
    'org.jetbrains.kotlin/kotlin-script-runtime/2.0.21',
    'org.jetbrains.kotlin/kotlin-reflect/1.6.10',
    'org.jetbrains.intellij.deps/trove4j/1.0.20200330',
    'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.6.4',
    'org.jetbrains/annotations/13.0'
)){
    $group,$name,$version=$artifact.Split('/')
    $jar=Get-ChildItem -Path "$cache\$group\$name\$version\*\$name-$version.jar" -File -ErrorAction SilentlyContinue | Select-Object -First 1
    if(!$jar){ throw "Missing Gradle cache entry $artifact. Restore dependencies with android\build.ps1 -Online." }
    $jar.FullName
})
$stdlib=$compiler[0]
$sources=Get-ChildItem -LiteralPath $src -Filter '*.java' -File | Where-Object {
    $_.Name -eq 'DeviceStore.java' -or -not (Select-String -LiteralPath $_.FullName -Pattern '^import (android|androidx|kotlin)\.')
}
& $javac --release 8 -encoding UTF-8 -d $classes "$PSScriptRoot\Context.java" "$PSScriptRoot\SharedPreferences.java" $sources.FullName
if($LASTEXITCODE){throw 'DeviceStore compilation failed'}
& $java -cp ($compiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -classpath "$classes;$stdlib" -d $kotlin "$src\AudioProfiles.kt"
if($LASTEXITCODE){throw 'AudioProfiles compilation failed'}
$classpath="$classes;$kotlin;$stdlib"
& $javac --release 8 -encoding UTF-8 -classpath $classpath -d $classes "$PSScriptRoot\DeviceStoreHostTest.java"
if($LASTEXITCODE){throw 'Host test compilation failed'}
& cargo build --manifest-path (Join-Path $android 'rust\Cargo.toml') --target-dir $native --offline --locked
if($LASTEXITCODE){throw 'Host JNI build failed'}
& $java -Xcheck:jni "-Djava.library.path=$native\debug" -classpath $classpath local.roselink.lite.DeviceStoreHostTest
if($LASTEXITCODE){throw 'Device store test failed'}
