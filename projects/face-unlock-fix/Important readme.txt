أيوه، عملتهم لك اتنين ✅ واتحقق من محتواهم (الملف جوههم مطابق بالـ hash).

## 1) zip للريكفري (TWRP / OrangeFox)
```
C:\Users\hmadh\Documents\New folder\scrcpy-pc\FaceUnlockFix-recovery.zip
```

الخطوات:
1. انسخ الملف للموبايل.
2. Reboot → Recovery.
3. Install → اختر `FaceUnlockFix-recovery.zip` → swipe.
4. Reboot System.
5. شيك:
```bat
adb shell "dumpsys face" | findstr sensorId
```
لازم يطلع بس: `sensorId 1008 / CustomFaceProvider`.

الـ zip بيعمل:
- `mount -o rw,remount /vendor`
- يكتب `/vendor/overlay/FaceConfigA21s.apk`
- `chmod 0644` + ضبط الـ SELinux context
- وفيه نسخة احتياطية جوهه (base64) لو الـ `unzip` مش متوفر في الريكفري.

⚠️ مجربتش الفلاشة فعلياً في الريكفري عشان الموبايل شغال تمام دلوقتي، بس البنية والملفات اتأكدوا.

---

## 2) zip للماجيسك (Magisk Module)
```
C:\Users\hmadh\Documents\New folder\scrcpy-pc\FaceUnlockFix-magisk.zip
```

الخطوات:
1. ثبّت Magisk أولاً (لو مش مثبت).
2. Magisk → Modules → Install from storage → اختر الملف.
3. Reboot.
4. نفس الشيك:
```bat
adb shell "dumpsys face" | findstr sensorId
```

ده Magisk module عادي: بيحط `vendor/overlay/FaceConfigA21s.apk` عن الـ magic mount من غير ما يلمس الـ vendor الأصلي.

⚠️ جهازك `vbmeta` حالة `locked`، فلو ناوي تثبّت Magisk هتحتاج طريقة patched boot مناسبة للـ GSI — مش لازم أصلاً لو الريكفري متوفر عندك.

---

## المهم
- استخدم **واحد منهم بس** حسب اللي متاح لك.
- لو `/vendor` اتمسح بعد الفلاشة، الريكفري zip أو الماجيسك module هيحلوا المشكلة.
- متحذفش `/vendor/overlay/FaceConfigA21s.apk` بعد كده.
- السكربت والـ APK الأصلي لسه موجودين كمان في نفس المجلد لو حببت ترجع للطريقة اليدوية.