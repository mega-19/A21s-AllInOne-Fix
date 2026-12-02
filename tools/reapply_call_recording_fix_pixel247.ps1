$ErrorActionPreference = 'Stop'

$adb = 'C:\platform-tools\adb.exe'
$root = 'D:\opencode_camera_extract\keep'
$mod = Join-Path $root 'magisk_pixel_bind'
$pkg = 'com.google.android.dialer'
$dst = '/data/adb/modules/callrecording_pixel_247'

Write-Host '== root =='
& $adb root | Out-Null
& $adb wait-for-device
& $adb shell id

Write-Host '== busybox (use local copy only when present) =='
$busybox = Join-Path $root 'busybox'
if (Test-Path -LiteralPath $busybox) {
    & $adb push $busybox /data/adb/magisk/busybox 2>$null | Out-Null
    & $adb shell 'chmod 0755 /data/adb/magisk/busybox; restorecon /data/adb/magisk/busybox 2>/dev/null'
} else {
    Write-Host 'No local busybox copy; relying on Magisk built-in busybox.'
}

Write-Host '== install module files =='
& $adb shell "rm -rf $dst; mkdir -p $dst/files"
& $adb push "$mod\module.prop" "$dst/module.prop" 2>$null | Out-Null
& $adb push "$mod\service.sh" "$dst/service.sh" 2>$null | Out-Null
& $adb push "$mod\stock.apk" "$dst/stock.apk" 2>$null | Out-Null
& $adb push "$mod\patched.apk" "$dst/patched.apk" 2>$null | Out-Null
& $adb push "$mod\dialer_phenotype_flags.xml" "$dst/dialer_phenotype_flags.xml" 2>$null | Out-Null
& $adb push "$mod\files\starting_voice-ar_XA.m4a" "$dst/files/starting_voice-ar_XA.m4a" 2>$null | Out-Null
& $adb push "$mod\files\ending_voice-ar_XA.m4a" "$dst/files/ending_voice-ar_XA.m4a" 2>$null | Out-Null
& $adb shell "chmod 0755 $dst/service.sh; chmod 0644 $dst/module.prop $dst/stock.apk $dst/patched.apk $dst/dialer_phenotype_flags.xml $dst/files/starting_voice-ar_XA.m4a $dst/files/ending_voice-ar_XA.m4a; restorecon -R $dst 2>/dev/null"

Write-Host '== apply patch now =='
& $adb shell "$dst/service.sh"
& $adb shell 'cat /data/local/tmp/callrecording_pixel.log'
& $adb shell "pm path $pkg"

Write-Host 'Done. Reboot to verify the module reapplies automatically.'



