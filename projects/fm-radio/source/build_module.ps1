$ErrorActionPreference = 'Stop'
$root = 'D:\a21s_fm'
$mod  = "$root\module\a21s_fm_radio"
$bin  = "$mod\bin"
$out  = "$root\out"

New-Item -ItemType Directory -Force -Path $bin, "$mod\system\priv-app\A21sFMRadio", $out | Out-Null

Write-Output '== stage binaries =='
Copy-Item "$root\out\fmctl"        "$bin\fmctl"        -Force
Copy-Item "$root\test\out\fm.dex"  "$bin\fm.dex"       -Force
Copy-Item "$root\scripts\fm_on.sh"         "$bin\fm_on.sh"         -Force
Copy-Item "$root\scripts\fm_stop.sh"       "$bin\fm_stop.sh"       -Force
Copy-Item "$root\scripts\fm_route_on.sh"   "$bin\fm_route_on.sh"   -Force
Copy-Item "$root\scripts\fm_route_off.sh"  "$bin\fm_route_off.sh"  -Force

Write-Output '== stage apk =='
Copy-Item "$out\A21sFMRadio.apk" "$mod\system\priv-app\A21sFMRadio\A21sFMRadio.apk" -Force

# Magisk zips must use unix paths and no extra directory level; 7z keeps them.
$zip = "$out\A21s-FM-Radio-v1.5.zip"
if (Test-Path $zip) { Remove-Item $zip -Force }
& 'C:\Program Files\7-Zip\7z.exe' a -tzip -mx=9 $zip "$mod\*" | Out-Null
if ($LASTEXITCODE -ne 0) { throw '7z failed' }

Get-Item $zip, "$mod\system\priv-app\A21sFMRadio\A21sFMRadio.apk" |
    ForEach-Object { "{0}  {1} bytes" -f $_.Name, $_.Length }
(Get-FileHash $zip -Algorithm MD5).Hash
