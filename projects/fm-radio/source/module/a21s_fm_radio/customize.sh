#!/system/bin/sh
# Magisk installer script for a21s_fm_radio
SKIPUNZIP=0

ui_print "- A21s FM Radio (RichWave S610)"

if [ -e /dev/radio0 ]; then
  ui_print "- /dev/radio0 found"
else
  ui_print "! /dev/radio0 not found - this device/kernel has no FM tuner"
fi

set_perm_recursive "$MODPATH/bin" 0 0 0755 0755
set_perm_recursive "$MODPATH/system/priv-app/A21sFMRadio" 0 0 0755 0644
set_perm "$MODPATH/system/etc/permissions/privapp-permissions-com.a21s.fm.xml" 0 0 0644

ui_print "- First boot after install: open the app, grant root once."
ui_print "- Remove the module and reboot to undo everything."
