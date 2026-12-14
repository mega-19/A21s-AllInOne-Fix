وعملت لك سكربت جاهز:

C:\Users\hmadh\Documents\New folder\scrcpy-pc\reapply_face_fix.ps1
طريقة الاستخدام بعد أي فلاشة
افتح PowerShell جوّه المجلد ده وشغّل:

powershell -ExecutionPolicy Bypass -File .\reapply_face_fix.ps1
السكربت هيعمل:

adb root
تركيب /vendor/overlay/FaceConfigA21s.apk
reboot
يتأكد إن مفيش غير CustomFaceProvider
أو يدوياً لو حابب
adb root
adb shell mount -o rw,remount /vendor
adb push FaceConfigA21s.apk /vendor/overlay/FaceConfigA21s.apk
adb shell chmod 0644 /vendor/overlay/FaceConfigA21s.apk
adb reboot
وبعد البوت شيك:

adb shell "dumpsys face" | findstr sensorId
المفروض يطلع سطر واحد بس:

Dumping for sensorId: 1008, provider: CustomFaceProvider