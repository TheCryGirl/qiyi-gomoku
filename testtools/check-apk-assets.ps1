param([string]$Apk = '')
# Verify the files that are delivered, not just the inputs to aapt/Gradle.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (!$Apk) { $Apk = Join-Path $root 'app/build/outputs/apk/debug/app-debug.apk' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
function Verify-Entry([string]$name, [string]$source, [string]$expected = '') {
    $entry = $zip.GetEntry($name)
    if (!$entry) { throw "APK missing: $name" }
    $local = Get-Item -LiteralPath $source
    if ($entry.Length -ne $local.Length) { throw "APK/source size mismatch: $name" }
    $hash = [Security.Cryptography.SHA256]::Create(); $stream = $entry.Open()
    try { $actual = [BitConverter]::ToString($hash.ComputeHash($stream)).Replace('-', '') }
    finally { $stream.Dispose(); $hash.Dispose() }
    if ($actual -ne (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -or ($expected -and $actual -ne $expected)) { throw "APK/source/manifest digest mismatch: $name" }
    Write-Output ("OK {0} ({1} bytes)" -f $name,$entry.Length)
}
try {
    $assets = Join-Path $root 'app/src/main/assets'
    $manifest = Join-Path $assets 'engine-manifest.properties'
    Verify-Entry 'assets/engine-manifest.properties' $manifest
    $props = ConvertFrom-StringData -StringData ([IO.File]::ReadAllText($manifest))
    foreach ($item in $props['files'].Split(',')) {
        $file = $item.Trim(); $src = Join-Path $assets $file
        if ((Get-Item -LiteralPath $src).Length -ne [long]$props["$file.size"]) { throw "Manifest length mismatch: $file" }
        $expected = $props["$file.sha256"]
        if ($expected -notmatch '^[0-9a-f]{64}$') { throw "No expected digest for $file" }
        Verify-Entry "assets/$file" $src $expected
    }
    if ($props['files'] -match '(^|,)nnue/') {
        Verify-Entry 'lib/arm64-v8a/libpikafish.so' (Join-Path $root 'app/src/main/jniLibs/arm64-v8a/libpikafish.so')
    }
    if ($props['files'] -match '(^|,)rapfi/') {
        Verify-Entry 'lib/arm64-v8a/librapfi.so' (Join-Path $root 'app/src/main/jniLibs/arm64-v8a/librapfi.so')
    }
    foreach ($license in Get-ChildItem (Join-Path $assets 'licenses') -File) {
        Verify-Entry "assets/licenses/$($license.Name)" $license.FullName
    }
    'RESULT: PASS (packaging only; does not establish permission to redistribute)'
} finally { $zip.Dispose() }
