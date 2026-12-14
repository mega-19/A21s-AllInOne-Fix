#!/system/bin/sh
# Runs when the module is removed from Magisk: stop the tuner and restore the HAL.
D=/data/adb/modules/a21s_fm_radio/bin
if [ -x "$D/fm_stop.sh" ]; then
  sh "$D/fm_stop.sh" >/dev/null 2>&1
fi
killall fmctl 2>/dev/null
exit 0
