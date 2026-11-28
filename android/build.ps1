param([string]$ApiBaseUrl = "")

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

New-Item -ItemType Directory -Force -Path ".gradle-home", ".tmp", ".android-home" | Out-Null

$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot ".gradle-home"
$env:TEMP = Join-Path $PSScriptRoot ".tmp"
$env:TMP = $env:TEMP
$env:ANDROID_USER_HOME = Join-Path $PSScriptRoot ".android-home"
$env:ANDROID_HOME = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "D:\Android\Sdk" }
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$sourceKeystore = Join-Path $env:USERPROFILE ".android\debug.keystore"
$targetKeystore = Join-Path $env:ANDROID_USER_HOME "debug.keystore"
if ((Test-Path $sourceKeystore) -and -not (Test-Path $targetKeystore)) {
    Copy-Item -LiteralPath $sourceKeystore -Destination $targetKeystore
}

$cachedGradle = Get-ChildItem (Join-Path $env:USERPROFILE ".gradle\wrapper\dists\gradle-8.14.3-bin") -Recurse -Filter "gradle.bat" -ErrorAction SilentlyContinue | Select-Object -First 1

$gradleArgs = @(":app:assembleDebug", ":admin:assembleDebug")
if ($ApiBaseUrl) {
    $gradleArgs += "-PZD_API_BASE_URL=$ApiBaseUrl"
}

if ($null -ne $cachedGradle) {
    & $cachedGradle.FullName @gradleArgs
} else {
    & (Join-Path $PSScriptRoot "gradlew.bat") @gradleArgs
}

if ($LASTEXITCODE -ne 0) {
    throw "Gradle build failed with exit code $LASTEXITCODE"
}

$userApk = Join-Path $PSScriptRoot "app\build\outputs\apk\debug\app-debug.apk"
$adminApk = Join-Path $PSScriptRoot "admin\build\outputs\apk\debug\admin-debug.apk"

$userOut = Join-Path $PSScriptRoot "ZeroDistance-user.apk"
$adminOut = Join-Path $PSScriptRoot "ZeroDistance-admin.apk"
$publicOut = Join-Path $PSScriptRoot "ZeroDistance-public.apk"

Copy-Item -LiteralPath $userApk -Destination $userOut -Force
Copy-Item -LiteralPath $adminApk -Destination $adminOut -Force
Copy-Item -LiteralPath $userApk -Destination $publicOut -Force

Write-Output ""
Write-Output "User  APK: $userOut"
Write-Output "Admin APK: $adminOut"