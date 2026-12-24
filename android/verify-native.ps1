[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [string]$SdkPath=(Join-Path $env:LOCALAPPDATA 'Android\Sdk')
)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.IO.Compression.FileSystem
$tools=Join-Path $SdkPath 'build-tools\36.0.0'
$bin=Join-Path $SdkPath 'ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin'
$work=Join-Path ([IO.Path]::GetTempPath()) ('ZirconPods-audit-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
$package=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
$abis=@('arm64-v8a','armeabi-v7a','x86_64','x86')
try {
    # Read the actual DEX after R8. Dumping the uncompressed file also works
    # on Windows SDKs where dexdump can't memory-map a compressed APK entry.
    $members=@()
    $expected=@()
    foreach($entry in $package.Entries | Where-Object { $_.FullName -match '^classes[0-9]*\.dex$' }) {
        $dex=Join-Path $work $entry.Name
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$dex)
        $listing=Join-Path $work 'listing.txt'
        & (Join-Path $tools 'dexdump.exe') $dex > $listing
        if($LASTEXITCODE -ne 0){throw 'Unable to inspect packaged DEX'}
        foreach($item in Select-String -Path $listing -Pattern '\(in Llocal/roselink/lite/([\w$]+);\)' -Context 0,3) {
            $class=$item.Matches[0].Groups[1].Value
            $lines=$item.Context.PostContext
            $name=$lines[0].Split("'")[1]
            $type=$lines[1].Split("'")[1]
            $members+="$class.$name $type"
            if ($lines[2] -match '\bNATIVE\b') { $expected+="Java_local_roselink_lite_${class}_$name" }
        }
    }
    if (!$expected.Count) { throw 'No native ZirconPods methods in DEX' }
    # These members are called from Rust. Java-only reachability cannot protect them.
    foreach($signature in @(
        'ZirconProtocol.put (Llocal/roselink/lite/DeviceState;Ljava/lang/String;I)Z',
        'ZirconProtocol.firmware (Llocal/roselink/lite/DeviceState;Ljava/lang/String;)Z',
        'ZirconProtocol.batteries (Llocal/roselink/lite/DeviceState;III)Z',
        'ZirconProtocol.curve (Llocal/roselink/lite/DeviceState;[I)Z',
        'PresetCore$Row.<init> (Ljava/lang/String;Ljava/lang/String;[I)V',
        'PresetCore$Row.id Ljava/lang/String;',
        'PresetCore$Row.name Ljava/lang/String;',
        'PresetCore$Row.gains [I',
        'PresetCore$Snapshot.<init> (Ljava/lang/String;[Ljava/lang/String;)V'
    )) { if ($members -cnotcontains $signature) { throw "R8 changed JNI callback or field $signature" } }
    foreach ($abi in $abis) {
        $lib=$package.GetEntry("lib/$abi/libzircon_core.so")
        if(-not $lib -or $lib.Length -eq 0){throw "Missing Rust library for $abi"}
        $so=Join-Path $work "$abi.so"
        [IO.Compression.ZipFileExtensions]::ExtractToFile($lib,$so)
        $symbols=& (Join-Path $bin 'llvm-nm.exe') -D --defined-only $so
        if($LASTEXITCODE -ne 0){throw "Unable to inspect $abi symbols"}
        $actual=@($symbols | ForEach-Object {if($_ -cmatch ' (Java_local_roselink_lite_\w+)$'){$Matches[1]}})
        if (!$actual.Count -or (Compare-Object -CaseSensitive $expected $actual)) {throw "JNI symbols do not match the packaged classes for $abi"}
        $segments=@(& (Join-Path $bin 'llvm-readelf.exe') -l $so | Select-String '^\s*LOAD\s')
        if ($LASTEXITCODE -ne 0 -or !$segments.Count) { throw "Unable to read $abi program headers" }
        foreach ($segment in $segments) {
            $align=($segment.Line.Trim() -split '\s+')[-1]
            if ([Convert]::ToInt64($align,16) -lt 16384) { throw "$abi LOAD alignment too small" }
        }
        Write-Output "$abi - $($actual.Count) JNI exports - 16 KiB ELF alignment verified"
    }
} finally {
    $package.Dispose()
    # Only files extracted by this invocation in a newly created private folder.
    Get-ChildItem -LiteralPath $work -File | ForEach-Object { Remove-Item -LiteralPath $_.FullName }
    Remove-Item -LiteralPath $work
}
