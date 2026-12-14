$ErrorActionPreference = 'Stop'
$root = 'D:\a21s_fm\test'
$sdk  = 'C:\apk-builds\BuildFiles\android-sdk'
$bt   = "$sdk\build-tools\34.0.0"
$jar  = "$sdk\platforms\android-34\android.jar"
$out  = "$root\out"
New-Item -ItemType Directory -Force -Path $out, "$root\build\classes" | Out-Null

Write-Output '== aapt2 link =='
& "$bt\aapt2.exe" link -o "$out\base-unsigned.apk" `
    -I "$jar" `
    --manifest "$root\AndroidManifest.xml" `
    --min-sdk-version 33 --target-sdk-version 33
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Output '== javac =='
$srcs = Get-ChildItem "$root\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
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
$ks = 'D:\a21s_fm\build\fm.keystore'
& "$bt\zipalign.exe" -f 4 "$out\base-unsigned.apk" "$out\fm-aligned.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --min-sdk-version 33 --out "$out\FmTest.apk" "$out\fm-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Get-Item "$out\FmTest.apk" | ForEach-Object { "APK: {0}  {1} bytes" -f $_.FullName, $_.Length }
