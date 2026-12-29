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
    $tmpRawApks = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "kerfus_raw_splits.apks")
    try {
        $btArgs = @(
            "build-apks",
            "--bundle=$FinalAab",
            "--output=$tmpRawApks",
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
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $tmpRawApks)) { throw "bundletool build-apks failed" }

        # Flatten the minSdk-24 split set into zip root as base.apk + split_config.*.apk (SAI / MT Manager format).
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        if (Test-Path $FinalApks) { Remove-Item -LiteralPath $FinalApks -Force }
        $splitMap = [ordered]@{
            "splits/base-master.apk"      = "base.apk"
            "splits/base-arm64_v8a.apk"   = "split_config.arm64_v8a.apk"
            "splits/base-armeabi_v7a.apk" = "split_config.armeabi_v7a.apk"
            "splits/base-x86.apk"         = "split_config.x86.apk"
            "splits/base-x86_64.apk"      = "split_config.x86_64.apk"
            "splits/base-en.apk"          = "split_config.en.apk"
            "splits/base-zh.apk"          = "split_config.zh.apk"
        }
        $srcZip = [System.IO.Compression.ZipFile]::OpenRead($tmpRawApks)
        $dstZip = [System.IO.Compression.ZipFile]::Open($FinalApks, [System.IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($entryKey in $splitMap.Keys) {
                $srcEntry = $srcZip.GetEntry($entryKey)
                if (-not $srcEntry) { throw "Missing expected split entry: $entryKey" }
                $dstEntry = $dstZip.CreateEntry($splitMap[$entryKey], [System.IO.Compression.CompressionLevel]::NoCompression)
                $inStream = $srcEntry.Open()
                $outStream = $dstEntry.Open()
                try {
                    $inStream.CopyTo($outStream)
                } finally {
                    $outStream.Dispose()
                    $inStream.Dispose()
                }
            }
        } finally {
            $dstZip.Dispose()
            $srcZip.Dispose()
        }
    } finally {
        if ($tmpStorePass -and (Test-Path $tmpStorePass)) { Remove-Item -LiteralPath $tmpStorePass -Force }
        if ($tmpKeyPass -and (Test-Path $tmpKeyPass)) { Remove-Item -LiteralPath $tmpKeyPass -Force }
        if (Test-Path $tmpRawApks) { Remove-Item -LiteralPath $tmpRawApks -Force }
    }
} else {
    Write-Warning "bundletool not found; skipped flat split .apks generation."
}

Get-Item $FinalApk, $FinalAab, $FinalApks -ErrorAction SilentlyContinue | Select-Object FullName, Length, LastWriteTime
