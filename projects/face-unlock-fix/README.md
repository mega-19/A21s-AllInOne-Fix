# Face Unlock — إصلاح فتح القفل بالوجه

إصلاح Face Unlock لجهاز SM-A217F على Pixel Experience 13 (Treble GSI)، لوحده من غير باقي الباقة.

## اللي بيعمله

| الموديول | الوظيفة |
|---|---|
| `faceunlock_fix_a21s` | `/vendor/overlay/FaceConfigA21s.apk` عبر magic mount |

> ⚠️ متحذفش `/vendor/overlay/FaceConfigA21s.apk` — ده إصلاح Face Unlock.

## أي زيب أستخدم؟

| الزيب | الاستخدام |
|---|---|
| `FaceUnlockFix-magisk.zip` | تركيب من تطبيق Magisk |
| `FaceUnlockFix-recovery.zip` | تركيب من الريكفري (TWRP / OrangeFox) |

## الملفات هنا

- `FaceConfigA21s.apk` — ملف الـoverlay الأصلي (MD5 ‏`4aa9952af09c0049239c92340f72794c`)
- `reapply_face_fix.ps1` — سكربت إعادة تركيب الـoverlay يدويًا

الدليل العربي الكامل للإصلاحات في [`README-AR.txt`](../../README-AR.txt) أعلى الريبو.
