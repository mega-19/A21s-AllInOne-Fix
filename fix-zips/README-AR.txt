==========================================================
مجلس إصلاحات SM-A217F - Pixel Experience 13 (Treble GSI)
آخر تحديث: 27/11/2026
==========================================================

المجلد ده فيه كل الـ zips اللي بنستخدمها في تصليح الجهاز.
الملفات مرتبة من "الأهم/الحالي" لـ "احتياطي/قديم".

----------------------------------------------------------
1) الملفات الحالية (استخدم دول)
----------------------------------------------------------

[CallRecordingFix-pixel247-magisk.zip]
  MD5: CC128D410E752188CA4423454B0A9F05
  النوع: Magisk module (id=callrecording_pixel_247, version=4.0)
  الاستخدام: الحل الحالي لتسجيل المكالمات على Google Dialer 247.
  بيثبّت Dialer الموقّع من Google، وبعد الإقلاع يعمل bind-mount
  لـ patched.apk عبر service.sh. كمان بياسّكت إعلان بداية/نهاية
  التسجيل.
  التركيب: Magisk > Modules > Install from storage > اختار الزيب > reboot.
  محتويات مهمة جوه الزيب:
    patched.apk   MD5 afda7acfc72a8c6bcfae6470b1a86ffe
    service.sh    MD5 6403dc9f93541545fc0f881feac65bf8
    starting voice MD5 7fa2b1f1960b339d60b2d6aa32276cc3
    ending voice   MD5 315c3b35e29a42e7faa830508d805a7c

[CallRecordingFix-pixel247-recovery.zip]
  MD5: C487239D7A6B3AB46FB99A8CECE40C2E
  النوع: Flashable zip لـ TWRP / OrangeFox.
  الاستخدام: نفس الحل بالظبط لو مفيش Magisk أو عايز تركّب من الريكفري.
  فيه META-INF/update-binary + busybox.
  التركيب: Recovery > Install > اختر الزيب > swipe > reboot.

[FaceUnlockFix-magisk.zip]
  MD5: 36E9C17BA43BE1E74ADC918B396AE2D0
  النوع: Magisk module (id=faceunlock_fix_a21s).
  الاستخدام: يضيف /vendor/overlay/FaceConfigA21s.apk عبر magic mount
  عشان Face Unlock يستخدم CustomFaceProvider (sensorId 1008).
  APK جوه الزيب MD5: 4aa9952af09c0049239c92340f72794c (23754 bytes).
  التركيب: Magisk > Modules > Install from storage > reboot.

[FaceUnlockFix-recovery.zip]
  MD5: 27849B51999369161921E2630ADA43A9
  النوع: Flashable zip لـ TWRP / OrangeFox.
  الاستخدام: نفس إصلاح Face Unlock لكن من الريكفري.

----------------------------------------------------------
2) ملفات احتياطية / قديمة (متستخدمهاش مع الإعداد الحالي)
----------------------------------------------------------

[CallRecordingFix-magisk.zip]
  MD5: 441C01BB4439BD2D387864754F200FEA
  الإصدار القديم 1.0 (system/product overlay). كان قبل ما نروح
  لـ Dialer 247. مفيد للرجوع بس، مش للاستخدام الحالي.

[CallRecordingFix-recovery.zip]
  MD5: BFF138E747E68A6CF1B879A4BFC76AAA
  نفس الإصدار القديم لكن من الريكفري.

----------------------------------------------------------
3) فحص سريع بعد أي تركيب
----------------------------------------------------------

استخدم الأدر الموجود هنا:
  C:\platform-tools\adb.exe

أوامر التحقق المتوقعة:

  adb root
  adb shell 'pm path com.google.android.dialer | sed "s/package://" | xargs md5sum'
  => afda7acfc72a8c6bcfae6470b1a86ffe

  adb shell 'md5sum /data/adb/modules/callrecording_pixel_247/service.sh'
  => 6403dc9f93541545fc0f881feac65bf8

  adb shell 'dumpsys audio | grep -A4 "STREAM_ALARM:" | grep -E "Min|Max"'
  => Min: 1 / Max: 7

  adb shell 'getprop persist.sys.phh.caf.audio_policy; getprop persist.sys.phh.disable_audio_effects'
  => 0   ثم   1

  adb shell 'sqlite3 /data/data/com.android.vending/databases/localappstate.db "select auto_update from appstate where package_name=\"com.google.android.dialer\";"'
  => 2   (يعني التحديث التلقائي متوقف)

  adb shell 'ls -l /vendor/overlay/FaceConfigA21s.apk'
  => الملف موجود، حجمه 23754

  adb shell 'dumpsys face | grep sensorId'
  => 1008 / CustomFaceProvider

  adb shell 'md5sum /vendor/lib64/libexynoscamera3.so'
  => 14a8490731b4b2c09510d0bfd9feb8af

لو auto_update رجع 1، أعد تعطيله لـ Dialer بس:
  adb shell 'am force-stop com.android.vending; sqlite3 /data/data/com.android.vending/databases/localappstate.db "UPDATE appstate SET auto_update=2 WHERE package_name=\"com.google.android.dialer\";"'

----------------------------------------------------------
4) تحذيرات مهمة
----------------------------------------------------------

- متحذفش /vendor/overlay/FaceConfigA21s.apk — ده إصلاح Face Unlock.
- متعملش force-stop أو battery restriction لـ TrebleApp.
- Alternate audio policy لازم يفضل OFF:
    key_samsung_alternate_audio_policy=false
    persist.sys.phh.caf.audio_policy=0
- متلمسش خصائص الكاميرا الحالية:
    persist.sys.phh.samsung.camera_ids=false
    persist.sys.phh.include_all_cameras=true
- كاميرا 0 على PE13 بتطلع أقصى JPEG 4000x3000. محاولات الـ 48MP
  الحقيقية فشلت بسبب timeout في الـ HAL، واترجّع HAL للأصل.
  مفيش أي zip كاميرا في المجلد ده.

----------------------------------------------------------
5) مكان ملفات تانية مهمة (مش zips)
----------------------------------------------------------

  D:\opencode_camera_extract\keep\
    - GoogleDialer-pixel-patched-v3.apk  (afda7acf...)
    - magisk_pixel_bind\                  (الész الموديول الحالي)
    - libexynoscamera3.so                 (14a84907... - نسخة رجوع)
    - TrebleApp.apk + treble_prefs_backup.xml
    - final_verify.sh

الروم الرسمي (مصدر ملفات الكاميرا، 4.4 GB) مش منسوخ هنا، موجود في:
  D:\programs\2_SOFTWARE\SM-A21s\Roms\stok roms\android 12\SC\SAMFW.COM_SM-A217F_INS_A217FXXSCDXE2_fac.zip
  MD5: 797EAFFF1C771DC72108CB21447CF04F
==========================================================


[A21s-AllInOne-Fix-v1.zip] MD5 94ACDBE72C55D8CF782468C38272E1FF - All-in-one fix: call recording + Face Unlock + Treble settings + auto-update off. Details in A21s-AllInOne-Fix-v1-notes.txt






