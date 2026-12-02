param([switch]$Reboot)

$ErrorActionPreference = 'Continue'

$adb  = 'C:\platform-tools\adb.exe'
$root = 'D:\scrcpy-pc'
$pref = '/data/user/0/me.phh.treble.app/shared_prefs/me.phh.treble.app_preferences.xml'
$tmp  = '/data/local/tmp/treble_prefs_a21s.xml'

# Exact working TrebleApp preferences for this device.
# key_samsung_alternate_audio_policy = false  -> fixes alarm volume (Max 0 -> Max 7)
$xml = @'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="key_misc_minimal_brightness" value="false" />
    <boolean name="key_ims_request_network" value="false" />
    <boolean name="key_misc_multi_camera" value="true" />
    <boolean name="key_huawei_headset_fix" value="false" />
    <boolean name="key_samsung_fod_single_click" value="false" />
    <string name="key_misc_fod_color">00ff00</string>
    <string name="key_samsung_flash_strength">1</string>
    <boolean name="key_misc_linear_brightness" value="false" />
    <string name="key_samsung_backlight_multiplier">-1</string>
    <boolean name="key_doze_pocket" value="false" />
    <string name="key_misc_display_fps">-1</string>
    <string name="key_misc_bluetooth">-1</string>
    <boolean name="key_ims_force_enable_setting" value="false" />
    <string name="key_custom_font_family"></string>
    <boolean name="key_samsung_audio_stereo" value="true" />
    <boolean name="key_samsung_alternate_audio_policy" value="false" />
    <boolean name="key_doze_chopchop" value="false" />
    <string name="key_misc_rounded_corners_overlay">-1</string>
    <boolean name="key_misc_no_hwcomposer" value="false" />
    <boolean name="key_misc_mediatek_touch_hint_rotate" value="false" />
    <boolean name="key_misc_remotectl" value="false" />
    <boolean name="key_misc_headset_devinput" value="false" />
    <boolean name="key_samsung_high_brightness" value="false" />
    <boolean name="key_misc_allow_binder_thread_on_incoming_calls" value="false" />
    <string name="key_misc_max_aspect_ratio_pre_o">1.86</string>
    <boolean name="key_misc_storage_fuse" value="false" />
    <boolean name="key_misc_force_navbar_off" value="false" />
    <boolean name="key_misc_force_camera2api_hal3" value="true" />
    <boolean name="key_misc_aod" value="false" />
    <boolean name="key_samsung_camera_ids" value="false" />
    <boolean name="key_samsung_colorspace" value="false" />
    <string name="key_misc_rounded_corners">-1</string>
    <boolean name="key_misc_disable_audio_effects" value="true" />
    <boolean name="key_samsung_extra_sensors" value="false" />
    <boolean name="key_misc_dt2w" value="false" />
    <boolean name="key_misc_dynamic_sysbta" value="true" />
    <string name="key_misc_camera_timestamp">-1</string>
    <string name="key_custom_accent_color"></string>
    <string name="key_misc_fps_divisor">1</string>
    <string name="key_samsung_esco_transport_unit_size">16</string>
    <string name="key_custom_icon_pack"></string>
    <boolean name="key_samsung_double_tap_to_wake" value="true" />
    <boolean name="key_misc_disable_buttons_backlight" value="false" />
    <boolean name="key_misc_restart_ril" value="false" />
    <string name="key_custom_pointer_type">0</string>
    <boolean name="key_samsung_glove_mode" value="false" />
    <string name="key_custom_icon_shape"></string>
    <boolean name="key_samsung_wireless_charging_transmit" value="false" />
    <boolean name="key_doze_handwave" value="false" />
    <boolean name="key_samsung_broken_fingerprint" value="false" />
    <string name="key_misc_mobile_signal">default</string>
    <boolean name="key_samsung_disable_back_mic" value="false" />
    <boolean name="key_misc_backlight_scale" value="false" />
</map>
'@

Write-Host '== root =='
& $adb root | Out-Null
& $adb wait-for-device

$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$backup = Join-Path $root "treble_prefs_backup_$stamp.xml"
Write-Host "== backup -> $backup =="
& $adb pull $pref $backup 2>&1 | Out-Null

Write-Host '== write Treble preferences =='
$local = Join-Path $root 'treble_prefs_a21s.xml'
[System.IO.File]::WriteAllText($local, $xml, (New-Object System.Text.UTF8Encoding($false)))
& $adb push $local $tmp 2>&1 | Out-Null
& $adb shell "cat $tmp > $pref; chown 1000:1000 $pref; chmod 0660 $pref; chcon u:object_r:system_app_data_file:s0 $pref; rm -f $tmp"

Write-Host '== set properties =='
& $adb shell 'setprop persist.sys.phh.caf.audio_policy 0; setprop persist.sys.phh.disable_audio_effects 1; setprop persist.bluetooth.system_audio_hal.enabled true; setprop persist.sys.bt.esco_transport_unit_size 16; setprop persist.bluetooth.bluetooth_audio_hal.disabled false'

Write-Host '== verify =='
& $adb shell 'echo caf_audio_policy=$(getprop persist.sys.phh.caf.audio_policy); echo disable_audio_effects=$(getprop persist.sys.phh.disable_audio_effects); echo sysbta=$(getprop persist.bluetooth.system_audio_hal.enabled); echo esco=$(getprop persist.sys.bt.esco_transport_unit_size); ls -ln /data/user/0/me.phh.treble.app/shared_prefs/me.phh.treble.app_preferences.xml; grep -o "key_samsung_alternate_audio_policy[^/]*" /data/user/0/me.phh.treble.app/shared_prefs/me.phh.treble.app_preferences.xml'
$t = & $adb shell 'dumpsys audio' 2>$null
$i = ($t | Select-String -Pattern '^- STREAM_ALARM:').LineNumber
if ($i) { $t[($i-1)..($i+8)] }

if ($Reboot) {
  Write-Host '== reboot =='
  & $adb reboot
  Write-Host 'Rebooting. Wait for the device, then run reapply_call_recording_fix_pixel247.ps1 if needed.'
} else {
  Write-Host 'Done. No reboot was forced. Reboot once when convenient, then reapply the Dialer fix if needed.'
}


