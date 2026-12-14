# إصلاحات SM-A217F — المجمّع والمشاريع المنفردة

الريبو ده فيه **مشروع مجمّع** و**مشاريع منفردة**، كلها في ريبو واحد:

| عايز إيه؟ | خد منين |
|---|---|
| كل الإصلاحات مرة واحدة (تسجيل مكالمات + Face Unlock + إعدادات Treble + أنيميشن إقلاع + راديو FM) | [`combined/`](combined/) — أو من [Releases v3](https://github.com/mega-19/A21s-AllInOne-Fix/releases/tag/v3) |
| تسجيل المكالمات بس | [`projects/call-recording-fix/`](projects/call-recording-fix/) |
| Face Unlock بس | [`projects/face-unlock-fix/`](projects/face-unlock-fix/) |
| إعدادات Treble بس | [`projects/treble-settings-fix/`](projects/treble-settings-fix/) |
| راديو FM بس | [`projects/fm-radio/`](projects/fm-radio/) |

الدليل العربي الكامل لكل الإصلاحات في [`README-AR.txt`](README-AR.txt).
التفاصيل اللي تحت خاصة بالمشروع المجمّع (v2).

---

# A21s All-in-One Fix v2

زيب واحد يركّب كل إصلاحات Samsung Galaxy A21s على Pixel Experience 13 (Treble GSI) بعد الفلاش النضيف — من غير أي أوامر adb أو سكربتات يدوية.

الإصلاحات كلها **systemless**؛ صورة الروم نفسها **ما اتنعدلتش**.

---

## 🆕 الجديد في v3

- **راديو FM بقى جوه الزيب الشامل**: الإنستالر بقى فيه 5 أقسام — قسم خامس بيتركّب موديول `a21s_fm_radio` (نفس موديول المشروع المستقل [`projects/fm-radio/`](projects/fm-radio/) بالحرف، تطبيق 2.8).
- المشروع المستقل لسه موجود لوحده زي ما هو؛ المجمّع بقى بديله الكامل.
- باقي محتوى v2 زي ما هو من غير تغيير.

---

## 🆕 الجديد في v2

- **إصلاح أنيميشن الإقلاع**: نفس رسومات ولوجو الروم الأصلي (مفيش تصميم جديد)، لكن أعيد بناؤه بمقاس `720x1559` و`trim.txt` متوافق مع شاشة A21s `720x1600`. ده بيمنع الـ runtime من تصغير الكانفس للنص — اللي كان بيرمي اللوجو أسفل يمين — فاللوجو والكلمة بيظهروا في **نص الشاشة**.
- نفس محتوى v1 بالكامل بدون أي تغيير في إعدادات الكاميرا/HAL.

---

## 📱 البيانات اللي الزيب مبني عليها

| العنصر | القيمة |
|---|---|
| الجهاز | Samsung Galaxy A21s — `SM-A217F` / `a21s` / `a21snsxx` |
| المعالج | Exynos 850 (arm64-v8a) |
| الروم | `PixelExperience_Plus_arm64-ab-13.0-20230914-UNOFFICIAL.img` |
| إصدار الروم | PixelExperience Plus / Android 13 / Treble GSI (`TQ3A.230805.001`) |
| Root | Magisk v31.1 (Boot Patch — `/debug_ramdisk/magisk`) |
| Dialer | Google Dialer `247.0.1016877637-pixel` — `versionCode=20245848` |
| Dialer المباتش MD5 | `afda7acfc72a8c6bcfae6470b1a86ffe` |
| service.sh MD5 | `6403dc9f93541545fc0f881feac65bf8` |
| صوت بداية التسجيل MD5 | `7fa2b1f1960b339d60b2d6aa32276cc3` |
| صوت نهاية التسجيل MD5 | `315c3b35e29a42e7faa830508d805a7c` |
| Face overlay MD5 | `4aa9952af09c0049239c92340f72794c` (23754 bytes) |
| Camera HAL MD5 | `14a8490731b4b2c09510d0bfd9feb8af` (الأصلي — ما اتنعدلش) |
| bootanimation.zip MD5 | `4eb3115df77e1c749f27893b13a39c25` |
| الزيب الشامل MD5 | `5B553D1E09AD73AD918B4C5F0BC52D26` |
| الزيب الشامل SHA256 | `0628E6E7349BF4E33726C51BD5767422A706093F9AB7B94C4DFEBA7C63AF6E90` |
| حجم الزيب | 77,481,156 بايت (73.89 MiB) |

### الخصائص بعد التركيب

```
persist.sys.phh.caf.audio_policy=0
persist.sys.phh.disable_audio_effects=1
persist.bluetooth.a2dp_offload.disabled=true
persist.bluetooth.bluetooth_audio_hal.disabled=false
persist.bluetooth.system_audio_hal.enabled=true
persist.sys.bt.esco_transport_unit_size=16
persist.sys.phh.samsung.camera_ids=false
persist.sys.phh.include_all_cameras=true
com.google.android.dialer|2        # Play auto-update = 2 (متوقف)
STREAM_ALARM: Min: 1 / Max: 7
Face: sensorId 1008 / CustomFaceProvider
```

---

## 🔧 إيه اللي بيحصل

الزيب بيركّب 4 موديولات Magisk:

| الموديول | الوظيفة |
|---|---|
| `callrecording_pixel_247` | Dialer 247 الموقّع من Google + bind-mount للـ APK المباتش + كتم إعلان بداية/نهاية التسجيل + phenotype flags |
| `faceunlock_fix_a21s` | `/vendor/overlay/FaceConfigA21s.apk` عبر magic mount |
| `a21s_postboot_fix` | إعدادات Treble الصحيحة، خصائص الصوت/البلوتوث/الكاميرا، وتعطيل auto-update بتاع Dialer في كل إقلاع — وبيعيد المحاولة لحد ما الشاشة تُفتح (FBE) |
| `a21s_bootanim_fix` | أنيميشن الإقلاع الأصلي متمركز على شاشة 720x1600 (جديد في v2) |
| `a21s_fm_radio` | راديو FM بشريحة S610 عبر HAL الستوك (جديد في v3 — نفس موديول [`projects/fm-radio/`](projects/fm-radio/)) |

كمان بيصلح `busybox` بتاع Magisk لو ناقص.

---

## 📥 التركيب

### لا يمكن تثبيته من الماجيسك مباشرة والسبب انه ليس مودل واحد ولكن اربعه داخل ملف
### لكن عند تثبيته من الريكفري يتم اضافة المودلات تلقائيا داخل الماجيسك

### من الريكفري (TWRP / OrangeFox)
1. فلش الروم
2. فلش Magisk (البوت المباتش) — **لازم**
3. Install ← `A21s-AllInOne-Fix-v2.zip` ← Swipe ← Reboot ← افتح الشاشة

> الزيب **ما بيpatchش البوت**. Magisk لازم يكون مركّب قبل أول إقلاع. الريكفري مش محتاج روت داخل أندرويد (له root بتاعه)، بس التشغيل محتاج Magisk.

---

## ✅ التحقق

باستخدام أي `adb` (مثال: `C:\platform-tools\adb.exe`):

```sh
adb root
adb shell 'pm path com.google.android.dialer | sed "s/package://" | xargs md5sum'
# => afda7acfc72a8c6bcfae6470b1a86ffe

adb shell 'ls /data/adb/modules'
# => a21s_bootanim_fix  a21s_postboot_fix  callrecording_pixel_247  faceunlock_fix_a21s

adb shell 'md5sum /product/media/bootanimation.zip'
# => 4eb3115df77e1c749f27893b13a39c25

adb shell 'getprop persist.sys.phh.caf.audio_policy; getprop persist.sys.phh.disable_audio_effects'
# => 0 , 1

adb shell 'dumpsys audio | grep -A4 STREAM_ALARM:'
# => Min: 1 / Max: 7

adb shell 'md5sum /vendor/lib64/libexynoscamera3.so'
# => 14a8490731b4b2c09510d0bfd9feb8af
```

---

## ⚠️ تحذيرات

- متحذفش `/vendor/overlay/FaceConfigA21s.apk` — ده إصلاح Face Unlock.
- متعملش force-stop أو battery restriction لـ TrebleApp.
- `Alternate audio policy` لازم يفضل OFF (`key_samsung_alternate_audio_policy=false`).
- خصائص الكاميرا الحالية متلمسش (`camera_ids=false`, `include_all_cameras=true`).
- كاميرا 0 على PE13 أقصى JPEG `4000x3000`. محاولات 48MP الحقيقية فشلت بسبب timeout في الـ HAL، والـ HAL رجع للأصل. مفيش أي باتش كاميرا في الريبو ده.
- لو عملت Format Data، الموديولات تتنصب من الزيب في أول إقلاع — بس لازم تفلش Magisk كمان.
- متغيّرش تصميم أنيميشن الإقلاع؛ الموديول بيستخدم نفس رسومات الروم الأصلية.

---

## 📁 محتوى الريبو والتحميل

| المسار | الوصف |
|---|---|
| [Releases / v3](https://github.com/mega-19/A21s-AllInOne-Fix/releases/tag/v3) | الزيب الشامل الأحدث (شامل FM) + ملف التعليمات |
| [Releases / v2](https://github.com/mega-19/A21s-AllInOne-Fix/releases/tag/v2) | الزيب الشامل v2 + ملف التعليمات |
| `combined/` | المشروع المجمّع: زيب v1 + التعليمات + سكربت البناء |
| `combined/A21s-AllInOne-Fix-v2-notes.txt` | تعليمات التحقق والتركيب |
| `projects/call-recording-fix/` | تسجيل المكالمات لوحده (magisk / recovery، ونسخة pixel247 الحالية) |
| `projects/face-unlock-fix/` | Face Unlock لوحده (magisk / recovery) |
| `projects/treble-settings-fix/` | إعدادات Treble: زيب Magisk منفصل + سكربت التطبيق + ملف الإعدادات |
| `projects/fm-radio/` | راديو FM (S610): زيب الموديول v1.5 + ملاحظات الإصدار |
| `README-AR.txt` | الدليل العربي الكامل للإصلاحات |

---

صُنع باسم **HMK** © 2026.
