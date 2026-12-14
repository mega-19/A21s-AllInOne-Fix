$ErrorActionPreference = 'Stop'
$root = 'D:\a21s_fm'
$sdk  = 'C:\apk-builds\BuildFiles\android-sdk'
$bt   = "$sdk\build-tools\34.0.0"
$jar  = "$sdk\platforms\android-34\android.jar"
$out  = "$root\out"
New-Item -ItemType Directory -Force -Path $out, "$root\build\gen", "$root\build\classes", "$root\build\res" | Out-Null

Write-Output '== aapt2 compile =='
& "$bt\aapt2.exe" compile --dir "$root\app\res" -o "$root\build\res\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Output '== aapt2 link =='
& "$bt\aapt2.exe" link -o "$out\base-unsigned.apk" `
    -I "$jar" `
    --manifest "$root\app\AndroidManifest.xml" `
    --java "$root\build\gen" `
    --min-sdk-version 33 --target-sdk-version 33 `
    --auto-add-overlay `
    "$root\build\res\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Output '== javac =='
$srcs = Get-ChildItem "$root\app\src","$root\build\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& javac -source 11 -target 11 -encoding UTF-8 -nowarn -classpath "$jar" -d "$root\build\classes" $srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Output '== d8 =='
$cls = Get-ChildItem "$root\build\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --min-api 33 --lib "$jar" --output "$out" $cls
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Output '== package =='
Push-Location $out
& "$bt\aapt.exe" add -f base-unsigned.apk classes.dex
if ($LASTEXITCODE -ne 0) { throw "aapt add failed" }
Pop-Location

Write-Output '== align + sign =='
$ks = "$root\build\fm.keystore"
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -keystore $ks -storepass android -keypass android `
        -alias fmkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=A21s FM, O=A21s, C=EG" | Out-Null
}
& "$bt\zipalign.exe" -f 4 "$out\base-unsigned.apk" "$out\fm-aligned.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --min-sdk-version 33 --out "$out\A21sFMRadio.apk" "$out\fm-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Get-Item "$out\A21sFMRadio.apk" | ForEach-Object { "APK: {0}  {1} bytes" -f $_.FullName, $_.Length }
