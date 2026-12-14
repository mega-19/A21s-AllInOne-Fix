# إعدادات Treble — Treble Settings Fix

إعدادات Treble الصحيحة لجهاز SM-A217F على Pixel Experience 13 (Treble GSI):
خصائص الصوت/البلوتوث/الكاميرا، إعدادات TrebleApp، وتعطيل تحديث Dialer التلقائي.

## اللي بيعمله

| الموديول | الوظيفة |
|---|---|
| `a21s_postboot_fix` | إعدادات Treble الصحيحة وخصائص الصوت/البلوتوث/الكاميرا وتعطيل auto-update بتاع Dialer في كل إقلاع — وبيعيد المحاولة لحد ما الشاشة تُفتح (FBE) |

الخصائص المتوقعة بعد التركيب:

```
persist.sys.phh.caf.audio_policy=0
persist.sys.phh.disable_audio_effects=1
persist.sys.phh.samsung.camera_ids=false
persist.sys.phh.include_all_cameras=true
```

> الزيب المنفصل `TrebleSettingsFix-magisk.zip` هو نفس موديول `a21s_postboot_fix`
> اللي جوه الزيب الشامل بالحرف — ثبّته من تطبيق Magisk لو محتاج الإصلاح ده لوحده.

## الملفات هنا

- `TrebleSettingsFix-magisk.zip` — موديول Magisk جاهز للتركيب من التطبيق
- `apply_treble_settings_a21s.ps1` — سكربت تطبيق الإعدادات يدويًا عبر adb
- `treble_prefs_a21s.xml` — ملف إعدادات TrebleApp الجاهز

> ⚠️ متعملش force-stop أو battery restriction لـ TrebleApp.
> و`Alternate audio policy` لازم يفضل OFF.

الدليل العربي الكامل للإصلاحات في [`README-AR.txt`](../../README-AR.txt) أعلى الريبو.
