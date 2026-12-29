$ErrorActionPreference = "Stop"

$SdkDir     = "$env:LOCALAPPDATA\Android\Sdk"
$BuildTools = "$SdkDir\build-tools\36.1.0"
$Platform   = "$SdkDir\platforms\android-36\android.jar"
$ProjDir    = $PSScriptRoot
$OutRoot    = Split-Path $ProjDir -Parent
$BuildDir   = "$ProjDir\build"
$Keystore   = "$BuildDir\debug.keystore"
$FinalApk   = "$OutRoot\KerfusOuO-1.0.0.apk"

New-Item -ItemType Directory -Force "$BuildDir\compiled_res", "$BuildDir\gen", "$BuildDir\classes", "$BuildDir\dex" | Out-Null

Write-Host "[1/6] Compiling resources with aapt2..."
& "$BuildTools\aapt2.exe" compile --dir "$ProjDir\res" -o "$BuildDir\compiled_res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking APK base & generating R.java..."
& "$BuildTools\aapt2.exe" link `
    -I "$Platform" `
    --manifest "$ProjDir\AndroidManifest.xml" `
    -A "$ProjDir\assets" `
    --java "$BuildDir\gen" `
    -o "$BuildDir\app-unsigned.apk" `
    "$BuildDir\compiled_res.zip" `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources (target Java 11 bytecode)..."
$JavaFiles = Get-ChildItem "$ProjDir\src", "$BuildDir\gen" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
& javac --release 11 -encoding UTF-8 -cp "$Platform" -d "$BuildDir\classes" $JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Dexing classes with d8..."
$ClassFiles = Get-ChildItem "$BuildDir\classes" -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& "$BuildTools\d8.bat" --min-api 21 --lib "$Platform" --output "$BuildDir\dex" $ClassFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Adding classes.dex & running zipalign..."
python -c "import zipfile; z=zipfile.ZipFile(r'$BuildDir\app-unsigned.apk','a',zipfile.ZIP_DEFLATED); z.write(r'$BuildDir\dex\classes.dex','classes.dex'); z.close()"
if ($LASTEXITCODE -ne 0) { throw "adding classes.dex failed" }
& "$BuildTools\zipalign.exe" -f -p 4 "$BuildDir\app-unsigned.apk" "$BuildDir\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] Signing APK with debug key..."
$Keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source
if (-not $Keytool) {
    $KeytoolCandidates = @(
        (Join-Path (Split-Path (Get-Command javac).Source -Parent) "keytool.exe"),
        "C:\Program Files\jadx-gui\runtime\bin\keytool.exe"
    ) + (Get-ChildItem "C:\Program Files\Java\*\bin\keytool.exe" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
    $Keytool = $KeytoolCandidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}
if (-not $Keytool) { throw "keytool.exe not found" }
if (-not (Test-Path $Keystore)) {
    & $Keytool -genkeypair -v -keystore "$Keystore" -storepass android -alias androiddebugkey -keypass android `
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Kerfus OuO,O=ZGQinc,C=CN" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
& "$BuildTools\apksigner.bat" sign --ks "$Keystore" --ks-pass pass:android --key-pass pass:android `
    --out "$FinalApk" "$BuildDir\app-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& "$BuildTools\apksigner.bat" verify --verbose "$FinalApk"
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Get-Item "$FinalApk" | Select-Object Name, Length, LastWriteTime
