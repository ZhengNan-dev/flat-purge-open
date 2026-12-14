$ErrorActionPreference = 'Stop'

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

$JdkBin = 'D:\AntigravityWork\tools\jdk-25\jdk-25.0.5.1+2\bin'
$env:JAVA_HOME = 'D:\AntigravityWork\tools\jdk-25\jdk-25.0.5.1+2'
$Sdk = 'D:\AntigravityWork\tools\android-sdk'
$AndroidJar = "$Sdk\platforms\android-37.2\android.jar"
$BuildTools = "$Sdk\build-tools\36.0.0"

$Javac = "$JdkBin\javac.exe"
$Jar = "$JdkBin\jar.exe"
$Keytool = "$JdkBin\keytool.exe"
$Aapt2 = "$BuildTools\aapt2.exe"
$D8 = "$BuildTools\d8.bat"
$Zipalign = "$BuildTools\zipalign.exe"
$Apksigner = "$BuildTools\apksigner.bat"

$Ver = '2.3.0'
$BuildDir = Join-Path $Root 'build'
$DistDir = Join-Path $Root 'dist'
$KsDir = Join-Path $Root 'keystore'
$KsFile = Join-Path $KsDir 'eta-flat-purge.keystore'
$KsProps = Join-Path $Root 'keystore.properties'

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path "$BuildDir\res_compiled", "$BuildDir\stub_classes", "$BuildDir\hook_classes", "$BuildDir\hook_dex", "$BuildDir\ui_classes", "$BuildDir\ui_dex", $DistDir, $KsDir | Out-Null

# 1. 确保独立签名密钥库存在（绝不打印口令明文）
if (-not (Test-Path $KsFile) -or -not (Test-Path $KsProps)) {
    $bytes = New-Object byte[] 24
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $pass = [Convert]::ToBase64String($bytes) -replace '[^A-Za-z0-9]', 'A'
    $alias = 'etaflatpurge'
    if (Test-Path $KsFile) { Remove-Item -Force $KsFile }
    $env:ETAFLAT_GEN_PASS = $pass
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    & $Keytool -genkeypair -keystore $KsFile -storetype PKCS12 -alias $alias -keyalg RSA -keysize 2048 -validity 10000 -storepass:env ETAFLAT_GEN_PASS -keypass:env ETAFLAT_GEN_PASS -dname 'CN=Zhengnan, OU=EtaFlatPurge, O=Zhengnan, C=CN' 2>&1 | Out-Null
    $genCode = $LASTEXITCODE
    $ErrorActionPreference = $prevEap
    Remove-Item Env:ETAFLAT_GEN_PASS -ErrorAction SilentlyContinue
    if ($genCode -ne 0) { throw "keytool 生成独立签名失败 (exit=$genCode)" }
    @(
        "storeFile=keystore/eta-flat-purge.keystore"
        "keyAlias=$alias"
        "storePassword=$pass"
        "keyPassword=$pass"
    ) | Set-Content -Path $KsProps -Encoding UTF8
    Write-Host "Generated isolated release keystore at keystore/eta-flat-purge.keystore"
}

$props = @{}
foreach ($line in Get-Content $KsProps) {
    if ($line -match '^\s*([^#=]+?)\s*=\s*(.+?)\s*$') {
        $props[$matches[1]] = $matches[2]
    }
}

# 2. 编译资源与清单
Write-Host "=== [1/5] aapt2 compile & link ==="
& $Aapt2 compile --dir "$Root\res" -o "$BuildDir\res_compiled\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }

& $Aapt2 link -I $AndroidJar --manifest "$Root\AndroidManifest.xml" "$BuildDir\res_compiled\res.zip" -o "$BuildDir\base.apk" --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

# 3. 编译 Xposed Stub（仅参与编译期，不进 dex）
Write-Host "=== [2/5] javac stub & hook layer ==="
$stubFiles = Get-ChildItem -Path "$Root\stub" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp $AndroidJar -d "$BuildDir\stub_classes" $stubFiles
if ($LASTEXITCODE -ne 0) { throw "stub 编译失败" }

$hookFiles = Get-ChildItem -Path "$Root\src\hook" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp "$AndroidJar;$BuildDir\stub_classes" -d "$BuildDir\hook_classes" $hookFiles
if ($LASTEXITCODE -ne 0) { throw "Hook 层编译失败" }

& $Jar cf "$BuildDir\hook.jar" -C "$BuildDir\hook_classes" .
if ($LASTEXITCODE -ne 0) { throw "Hook jar 打包失败" }

& $D8 --release --min-api 24 --lib $AndroidJar --output "$BuildDir\hook_dex" "$BuildDir\hook.jar"
if ($LASTEXITCODE -ne 0) { throw "Hook dex 打包失败" }

# 4. 编译 UI 层
Write-Host "=== [3/5] javac & d8 UI layer ==="
$uiFiles = Get-ChildItem -Path "$Root\src\ui" -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -Xlint:-deprecation -cp $AndroidJar -d "$BuildDir\ui_classes" $uiFiles
if ($LASTEXITCODE -ne 0) { throw "UI 层编译失败" }

& $Jar cf "$BuildDir\ui.jar" -C "$BuildDir\ui_classes" .
if ($LASTEXITCODE -ne 0) { throw "UI jar 打包失败" }

& $D8 --release --min-api 24 --lib $AndroidJar --output "$BuildDir\ui_dex" "$BuildDir\ui.jar"
if ($LASTEXITCODE -ne 0) { throw "UI dex 打包失败" }

# 5. 合并打包、zipalign 与签名
Write-Host "=== [4/5] pack & zipalign ==="
$unsignedApk = "$BuildDir\unsigned.apk"
$alignedApk = "$BuildDir\aligned.apk"
$outApk = "$DistDir\FlatPurge-v$Ver.apk"

python "$Root\pack.py" "$BuildDir\base.apk" "$BuildDir\hook_dex\classes.dex" "$BuildDir\ui_dex\classes.dex" "$Root\assets\files" $unsignedApk
if ($LASTEXITCODE -ne 0) { throw "pack.py 打包失败" }

& $Zipalign -f -p 4 $unsignedApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

Write-Host "=== [5/5] apksigner sign ==="
Get-ChildItem -Path $DistDir -File -ErrorAction SilentlyContinue | Where-Object { $_.Extension -in '.apk', '.idsig' } | Remove-Item -Force
$env:ETAFLAT_KS_PASS = $props['storePassword']
$env:ETAFLAT_KEY_PASS = $props['keyPassword']
$ksAbs = Join-Path $Root $props['storeFile']
& $Apksigner sign --ks $ksAbs --ks-key-alias $props['keyAlias'] --ks-pass env:ETAFLAT_KS_PASS --key-pass env:ETAFLAT_KEY_PASS --min-sdk-version 24 --v4-signing-enabled false --out $outApk $alignedApk
$signCode = $LASTEXITCODE
Remove-Item Env:ETAFLAT_KS_PASS, Env:ETAFLAT_KEY_PASS -ErrorAction SilentlyContinue
if ($signCode -ne 0) { throw "apksigner 签名失败" }

Remove-Item -Recurse -Force $BuildDir
Write-Host "Build succeeded: $outApk"
