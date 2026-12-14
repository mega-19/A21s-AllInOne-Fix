#!/system/bin/sh
# fm_on.sh - bring the S610 FM receiver up and hand the terminal to fmctl.
#
# Called as:  su -c "sh /path/fm_on.sh"
# The app keeps the stdin/stdout pipes, so "exec" makes fmctl own them.
D=${0%/*}
[ -x "$D/fmctl" ] || D=/data/adb/a21s_fm

export ANDROID_ROOT=/system
export ANDROID_DATA=/data
export ANDROID_ART_ROOT=/apex/com.android.art
export ANDROID_I18N_ROOT=/apex/com.android.i18n
export ANDROID_TZDATA_ROOT=/apex/com.android.tzdata
export EXTERNAL_STORAGE=/sdcard
export PATH=/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/vendor/bin

# 1. vendor HAL: FM_ON (without it AudioRecord(1998) is never routed)
CLASSPATH="$D/fm.dex" app_process /system/bin FmParams l_fmradio_mode=on l_fmradio_mode

# 2. register the FM tuner input device in the audio policy
CLASSPATH="$D/fm.dex" app_process /system/bin FmConnect 1 1

# 3. tuner daemon: holds /dev/radio0 open for the whole session
exec "$D/fmctl" daemon
