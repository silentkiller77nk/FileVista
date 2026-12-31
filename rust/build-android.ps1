$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$crateDir = Join-Path $PSScriptRoot "filevista-core"
$jniLibsRoot = Join-Path $repoRoot "app\src\main\jniLibs"

$ndkRoot = if ($env:ANDROID_NDK_HOME -and (Test-Path $env:ANDROID_NDK_HOME)) {
    $env:ANDROID_NDK_HOME
} else {
    Join-Path $env:LOCALAPPDATA "Android\Sdk\ndk\28.2.13676358"
}

$toolchainBin = Join-Path $ndkRoot "toolchains\llvm\prebuilt\windows-x86_64\bin"
if (-not (Test-Path $toolchainBin)) {
    throw "Android NDK LLVM bin directory not found: $toolchainBin"
}

$arm64Linker = Join-Path $toolchainBin "aarch64-linux-android26-clang.cmd"
$arm32Linker = Join-Path $toolchainBin "armv7a-linux-androideabi26-clang.cmd"
$llvmAr = Join-Path $toolchainBin "llvm-ar.exe"

foreach ($tool in @($arm64Linker, $arm32Linker, $llvmAr)) {
    if (-not (Test-Path $tool)) {
        throw "Required NDK tool missing: $tool"
    }
}

$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = $arm64Linker
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER = $arm32Linker
$env:CC_aarch64_linux_android = $arm64Linker
$env:AR_aarch64_linux_android = $llvmAr
$env:CC_armv7_linux_androideabi = $arm32Linker
$env:AR_armv7_linux_androideabi = $llvmAr

Push-Location $crateDir
try {
    Write-Host "Building arm64-v8a (aarch64-linux-android)..."
    cargo build --release --target aarch64-linux-android
    if ($LASTEXITCODE -ne 0) { throw "arm64-v8a build failed with exit code $LASTEXITCODE" }

    Write-Host "Building armeabi-v7a (armv7-linux-androideabi)..."
    cargo build --release --target armv7-linux-androideabi
    if ($LASTEXITCODE -ne 0) { throw "armeabi-v7a build failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

$arm64DestDir = Join-Path $jniLibsRoot "arm64-v8a"
$arm32DestDir = Join-Path $jniLibsRoot "armeabi-v7a"
New-Item -ItemType Directory -Force -Path $arm64DestDir, $arm32DestDir | Out-Null

$arm64Src = Join-Path $crateDir "target\aarch64-linux-android\release\libfilevista_core.so"
$arm32Src = Join-Path $crateDir "target\armv7-linux-androideabi\release\libfilevista_core.so"
$arm64Dst = Join-Path $arm64DestDir "libfilevista_core.so"
$arm32Dst = Join-Path $arm32DestDir "libfilevista_core.so"

Copy-Item -Force $arm64Src $arm64Dst
Copy-Item -Force $arm32Src $arm32Dst

foreach ($so in @($arm64Dst, $arm32Dst)) {
    $bytes = (Get-Item $so).Length
    $kb = [math]::Round($bytes / 1024.0, 1)
    $mb = [math]::Round($bytes / (1024.0 * 1024.0), 2)
    Write-Host "COPIED: $so ($bytes bytes | $kb KB | $mb MB)"
}
