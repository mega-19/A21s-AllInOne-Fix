#!/system/bin/sh
# fm_stop.sh - full teardown, safe to run at any time (also as a "reset").
D=${0%/*}
[ -x "$D/fmctl" ] || D=/data/adb/a21s_fm

export ANDROID_ROOT=/system
export ANDROID_DATA=/data
export ANDROID_ART_ROOT=/apex/com.android.art
export ANDROID_I18N_ROOT=/apex/com.android.i18n
export ANDROID_TZDATA_ROOT=/apex/com.android.tzdata
export EXTERNAL_STORAGE=/sdcard
export PATH=/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/vendor/bin
T=/system/bin/tinymix

# 1. undo the ABOX routing
$T "ABOX VPCMIN_DAI7_A" None
$T "ABOX VPCMIN_DAI4_A" None
$T "ABOX SIFM2" None
$T "ABOX NSRC2" RESERVED

# 2. tell the HAL FM is off (also restores the call audio routing)
CLASSPATH="$D/fm.dex" app_process /system/bin FmParams l_fmradio_mode=off l_fmradio_mode

# 3. unregister the FM tuner input device (state=0 unavailable, role=1 source)
CLASSPATH="$D/fm.dex" app_process /system/bin FmConnect 0 1

# 4. release the tuner
killall fmctl 2>/dev/null
exit 0
