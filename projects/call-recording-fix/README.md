# تسجيل المكالمات — Call Recording Fix

إصلاح تسجيل المكالمات على Pixel Experience 13 (Treble GSI) لجهاز SM-A217F،
لوحده من غير باقي إصلاحات الباقة.

## اللي بيعمله

| الموديول | الوظيفة |
|---|---|
| `callrecording_pixel_247` | Dialer 247 الموقّع من Google + bind-mount للـ APK المباتش + كتم إعلان بداية/نهاية التسجيل + phenotype flags |

## أي زيب أستخدم؟

| الزيب | الاستخدام |
|---|---|
| `CallRecordingFix-pixel247-magisk.zip` | **الحالي** — تركيب من تطبيق Magisk |
| `CallRecordingFix-pixel247-recovery.zip` | تركيب من الريكفري (TWRP / OrangeFox) |
| `CallRecordingFix-magisk.zip` | نسخة أقدم |
| `CallRecordingFix-recovery.zip` | نسخة أقدم (ريكفري) |

> ملحوظة: الزيب الشامل ما بيتركّبش من Magisk مباشرة لأنه 4 موديولات في ملف واحد،
> لكن الزيبات المنفردة هنا موديول واحد فبتتركّب من Magisk عادي، ومن الريكفري برضه.

## إعادة التطبيق يدويًا

`reapply_call_recording_fix_pixel247.ps1` — سكربت إعادة تطبيق الإصلاح (bind-mount الـ Dialer)
لو حصل reset بعد تحديث.

الدليل العربي الكامل للإصلاحات في [`README-AR.txt`](../../README-AR.txt) أعلى الريبو.
