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
    & $Gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "Gradle release build failed" }
} finally {
    Pop-Location
}

$BuiltApk = Join-Path $ProjDir "app\build\outputs\apk\release\app-release.apk"
$BuiltAab = Join-Path $ProjDir "app\build\outputs\bundle\release\app-release.aab"
if (-not (Test-Path $BuiltApk)) { throw "Built APK not found at $BuiltApk" }
if (-not (Test-Path $BuiltAab)) { throw "Built AAB not found at $BuiltAab" }

$LocalReleases = Join-Path $RepoRoot "local\releases"
if (Test-Path (Join-Path $RepoRoot ".git")) {
    New-Item -ItemType Directory -Force $LocalReleases | Out-Null
    $DestDir = $LocalReleases
} else {
    $DestDir = $OutRoot
}

$FinalApk  = Join-Path $DestDir "KerfusOuO-2.3.0.apk"
$FinalAab  = Join-Path $DestDir "KerfusOuO-2.3.0.aab"
$FinalApks = Join-Path $DestDir "KerfusOuO-2.3.0.apks"

Copy-Item -LiteralPath $BuiltApk -Destination $FinalApk -Force
Copy-Item -LiteralPath $BuiltAab -Destination $FinalAab -Force

& "$SdkDir\build-tools\36.1.0\apksigner.bat" verify --verbose "$FinalApk"
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$Bundletool = (Get-Command bundletool -ErrorAction SilentlyContinue).Source
if ($Bundletool) {
    $tmpStorePass = $null
    $tmpKeyPass = $null
    try {
        $btArgs = @(
            "build-apks",
            "--bundle=$FinalAab",
            "--output=$FinalApks",
            "--mode=universal",
            "--overwrite"
        )
        if ($env:RELEASE_STORE_FILE -and (Test-Path $env:RELEASE_STORE_FILE) -and $env:RELEASE_STORE_PASSWORD -and $env:RELEASE_KEY_ALIAS) {
            $keyPwd = if ($env:RELEASE_KEY_PASSWORD) { $env:RELEASE_KEY_PASSWORD } else { $env:RELEASE_STORE_PASSWORD }
            $tmpStorePass = [System.IO.Path]::GetTempFileName()
            $tmpKeyPass = [System.IO.Path]::GetTempFileName()
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText($tmpStorePass, $env:RELEASE_STORE_PASSWORD, $utf8NoBom)
            [System.IO.File]::WriteAllText($tmpKeyPass, $keyPwd, $utf8NoBom)
            $btArgs += @(
                "--ks=$env:RELEASE_STORE_FILE",
                "--ks-pass=file:$tmpStorePass",
                "--ks-key-alias=$env:RELEASE_KEY_ALIAS",
                "--key-pass=file:$tmpKeyPass"
            )
        }
        Write-Host "Using bundletool=$Bundletool"
        & $Bundletool @btArgs
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $FinalApks)) { throw "bundletool build-apks failed" }
    } finally {
        if ($tmpStorePass -and (Test-Path $tmpStorePass)) { Remove-Item -LiteralPath $tmpStorePass -Force }
        if ($tmpKeyPass -and (Test-Path $tmpKeyPass)) { Remove-Item -LiteralPath $tmpKeyPass -Force }
    }
} else {
    Write-Warning "bundletool not found; skipped universal .apks generation."
}

Get-Item $FinalApk, $FinalAab, $FinalApks -ErrorAction SilentlyContinue | Select-Object FullName, Length, LastWriteTime
