$ErrorActionPreference = 'Stop'
$root = 'D:\a21s_fm\test'
$sdk  = 'C:\apk-builds\BuildFiles\android-sdk'
$bt   = "$sdk\build-tools\34.0.0"
$jar  = "$sdk\platforms\android-34\android.jar"
$out  = "$root\out"
New-Item -ItemType Directory -Force -Path $out, "$root\build\dexclasses" | Out-Null
Remove-Item "$root\build\dexclasses\*" -Recurse -Force -ErrorAction SilentlyContinue

$srcs = @("$root\src\FmParams.java", "$root\src\FmCapture.java", "$root\src\FmConnect.java", "$root\src\FmPlayer.java")
& javac -source 11 -target 11 -encoding UTF-8 -nowarn -classpath "$jar" -d "$root\build\dexclasses" $srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

$cls = Get-ChildItem "$root\build\dexclasses" -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --min-api 33 --lib "$jar" --output "$out" $cls
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Move-Item -Force "$out\classes.dex" "$out\fm.dex"
Get-Item "$out\fm.dex" | ForEach-Object { "DEX: {0}  {1} bytes" -f $_.FullName, $_.Length }
