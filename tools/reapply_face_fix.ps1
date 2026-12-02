$adb = "C:\platform-tools\adb.exe"
$apk = Join-Path $PSScriptRoot "FaceConfigA21s.apk"
if (-not (Test-Path $apk)) { throw "FaceConfigA21s.apk not found next to this script" }
& $adb wait-for-device
& $adb root | Out-Null
Start-Sleep -Seconds 2
& $adb shell "mount -o rw,remount /vendor"
& $adb push $apk /vendor/overlay/FaceConfigA21s.apk
& $adb shell "chmod 0644 /vendor/overlay/FaceConfigA21s.apk"
& $adb reboot
& $adb wait-for-device
do {
    Start-Sleep -Seconds 5
    $boot = (& $adb shell getprop sys.boot_completed 2>$null).Trim()
} while ($boot -ne "1")
& $adb shell "dumpsys face" | Select-String "Dumping for sensorId"
& $adb shell "dumpsys biometric" | Select-String " ID\("


