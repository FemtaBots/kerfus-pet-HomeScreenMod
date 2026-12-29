$ErrorActionPreference = "Stop"

$ProjDir  = $PSScriptRoot
$OutRoot  = Split-Path $ProjDir -Parent
$RepoRoot = Split-Path $OutRoot -Parent
$SdkDir   = "$env:LOCALAPPDATA\Android\Sdk"

if (-not $env:JAVA_HOME -and (Test-Path "C:\Program Files\Android\Android Studio\jbr")) {
    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
}
if (-not $env:ANDROID_HOME -and (Test-Path $SdkDir)) {
    $env:ANDROID_HOME = $SdkDir
}

# Prefer bundled gradle wrapper if present, otherwise fall back to cached Gradle 9.8.0 or PATH.
$Gradle = Join-Path $ProjDir "gradlew.bat"
if (-not (Test-Path $Gradle)) {
    $Gradle = (Get-Command gradle -ErrorAction SilentlyContinue).Source
}
if (-not $Gradle) {
    $Gradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists" -Recurse -Filter "gradle.bat" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Gradle) { throw "gradle.bat not found." }

Write-Host "Using JAVA_HOME=$env:JAVA_HOME"
Write-Host "Using Gradle=$Gradle"

Push-Location $ProjDir
try {
    & $Gradle :app:assembleRelease --no-daemon --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "Gradle assembleRelease failed" }
} finally {
    Pop-Location
}

$BuiltApk = Join-Path $ProjDir "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $BuiltApk)) { throw "Built APK not found at $BuiltApk" }

$LocalReleases = Join-Path $RepoRoot "local\releases"
if (Test-Path (Join-Path $RepoRoot ".git")) {
    New-Item -ItemType Directory -Force $LocalReleases | Out-Null
    $FinalApk = Join-Path $LocalReleases "KerfusOuO-2.3.0.apk"
} else {
    $FinalApk = Join-Path $OutRoot "KerfusOuO-2.3.0.apk"
}
Copy-Item -LiteralPath $BuiltApk -Destination $FinalApk -Force

& "$SdkDir\build-tools\36.1.0\apksigner.bat" verify --verbose "$FinalApk"
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Get-Item "$FinalApk" | Select-Object FullName, Length, LastWriteTime
