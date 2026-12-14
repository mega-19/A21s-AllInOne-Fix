# A21s FM Radio (V4L2 / S610)

راديو FM لسامسونج **Galaxy A21s (SM-A217F)** على روم **PixelExperience Plus 13 GSI**
(بدون أي بورت لفريمورك سامسونج، وبدون تعديل على الـ ROM أو الـ vendor).

## الفكرة

الروم الـ GSI مفيهوش تطبيق FM ولا خدمة FM، لكن **كيرنل الـ vendor الستوك لسه فيه درايفر
الراديو**:

| العنصر | القيمة |
|---|---|
| جهاز V4L2 | `/dev/radio0` (char 81:57، group `audio`) |
| driver | `s610-radio` |
| اسم الكارت | `s610-radio` |
| العنوان | `14ac0000.fm` (DT compatible `samsung,exynos3830-fm`) |
| الـ chip | RichWave / Samsung S610 (SPEEDY) |
| إعدادات الكيرنل | `CONFIG_RADIO_S610=y`, `CONFIG_EXYNOS_FMP=y` |

يعني التشغيل مباشر عبر `ioctl` على `/dev/radio0` (V4L2 radio API)، من غير أي طبقة سامسونج.

## المكوّنات

```
src/fmctl.c            أداة C صغيرة: V4L2 tuner + daemon على stdin/stdout
scripts/fm_mixer_on.sh يطبّق مسار الصوت الستوك fm_radio-* عبر tinymix
scripts/fm_mixer_off.sh يرجّع المسار
app/                   تطبيق أندرويد بسيط (com.a21s.fm) بيشتغل fmctl عن طريق su
build_fmctl.ps1        بناء fmctl بـ zig cc (aarch64-linux-musl, static)
build_apk.ps1          بناء وتوقيع الـ APK
install_fm.sh          تثبيت ملفات الأداة في /data/adb/a21s_fm
```

## مسار الصوت (ستوك، من `/vendor/etc/mixer_paths.xml`)

```
S610 FM chip --SPDY--> NSRC2 --> WDMA2 --> BD_SRCCOM6 --> BD_MIXER
                                                   --> RDMA3 --> SIFS0
                                                   --> UAIF1 (speaker) / UAIF0 (headset)
                                                   --> Madera codec --> sma1303 amp
```

`ABOX SPDY Rate = 40000`، و`ABOX SIFM2 Rate` بيتظبط 40000 مع المسار.

## البناء

```powershell
# 1) الأداة الأصلية (zig cc)
powershell -File D:\a21s_fm\build_fmctl.ps1

# 2) التطبيق
powershell -File D:\a21s_fm\build_apk.ps1
```

## التثبيت

```powershell
adb push D:\a21s_fm\out\fmctl            /data/local/tmp/fmctl
adb push D:\a21s_fm\scripts\fm_mixer_on.sh  /data/local/tmp/fm_mixer_on.sh
adb push D:\a21s_fm\scripts\fm_mixer_off.sh /data/local/tmp/fm_mixer_off.sh
adb push D:\a21s_fm\install_fm.sh        /data/local/tmp/install_fm.sh
adb shell su -c "sh /data/local/tmp/install_fm.sh"
adb install -r D:\a21s_fm\out\A21sFMRadio.apk
```

## الاستخدام اليدوي (من غير التطبيق)

```bash
su
/data/adb/a21s_fm/fm_mixer_on.sh speaker    # يفتح مسار الصوت
/data/adb/a21s_fm/fmctl tune 100.1 --hold   # يظبط المحطة ويفضل مفتوح
/data/adb/a21s_fm/fmctl ctrls               # كل كنترولات الدرايفر
/data/adb/a21s_fm/fm_mixer_off.sh
```

## ملاحظات

- لازم صلاحية **root** (Magisk): التطبيق بينادي `su`، والتونر بيفضل مفتوح في daemon
  عشان الصوت يفضل شغال.
- السماعة السلكية بتشتغل كـ antenna على معظم أجهزة سامسونج؛ من غيرها الإشارة غالبًا ضعيفة.
- الدرايفر بيطبع `Failed to set gpio HIGH for FM eLNA` — ده تحذير من نزاع على GPIO
  `fm_lna_en` (اتحل في DT عن طريق pinctrl)، مش بيمنع التشغيل.
- الإزالة الكاملة: `adb shell su -c "rm -rf /data/adb/a21s_fm"` + حذف التطبيق.
