$ErrorActionPreference = 'Stop'

$adb = 'C:\Users\hmadh\Documents\New folder\scrcpy-pc\scrcpy-win64-v5.0.1\adb.exe'
$root = 'C:\Users\hmadh\AppData\Local\Temp\opencode'
$apk = Join-Path $root 'GoogleDialer-silent-signed.apk'
$start = Join-Path $root 'voice_silent\zq.m4a'
$end = Join-Path $root 'voice_silent\fD.m4a'

Write-Host '== root =='
& $adb root | Out-Null

Write-Host '== remove any Dialer update =='
& $adb shell 'pm uninstall-system-updates com.google.android.dialer' 2>$null | Out-Null

Write-Host '== push patched Dialer =='
& $adb push $apk /data/local/tmp/GoogleDialer-silent.apk
& $adb shell chmod 0644 /data/local/tmp/GoogleDialer-silent.apk

Write-Host '== bind mount over system Dialer =='
& $adb shell 'mount -o bind /data/local/tmp/GoogleDialer-silent.apk /system/product/priv-app/GoogleDialer/GoogleDialer.apk'
& $adb shell md5sum /system/product/priv-app/GoogleDialer/GoogleDialer.apk

Write-Host '== silent disclosure audio =='
$prompt = '/data/user/0/com.google.android.dialer/files/callrecordingprompt'
& $adb shell "mkdir -p $prompt"
& $adb push $start "$prompt/starting_voice-ar_XA.m4a"
& $adb push $end "$prompt/ending_voice-ar_XA.m4a"
& $adb shell "chown 10114:10114 $prompt/starting_voice-ar_XA.m4a $prompt/ending_voice-ar_XA.m4a"
& $adb shell "chmod 0600 $prompt/starting_voice-ar_XA.m4a $prompt/ending_voice-ar_XA.m4a"
& $adb shell md5sum "$prompt/starting_voice-ar_XA.m4a" "$prompt/ending_voice-ar_XA.m4a"

Write-Host '== restart Dialer =='
& $adb shell am force-stop com.google.android.dialer
Write-Host 'Done.'
