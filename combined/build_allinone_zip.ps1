$ErrorActionPreference = 'Stop'

$fixDir = 'D:\programs\2_SOFTWARE\SM-A21s\Roms\Custom roms\Android 13\pixel rom\Pixel Experience\fix-zips'
$outZip = Join-Path $fixDir 'combined\A21s-AllInOne-Fix-v3.zip'
$tmp    = Join-Path $env:TEMP 'a21s_allinone_stage_v3'
$trebleSrc = Join-Path $fixDir 'treble-settings-fix\treble_prefs_a21s.xml'
$v2Zip = Join-Path $fixDir 'combined\A21s-AllInOne-Fix-v2.zip'

Add-Type -AssemblyName System.IO.Compression.FileSystem

if (Test-Path -LiteralPath $tmp) { Remove-Item -LiteralPath $tmp -Recurse -Force }
New-Item -ItemType Directory -Force -Path $tmp | Out-Null

function Extract-Entry($zipPath, $entryName, $destPath) {
    $z = [IO.Compression.ZipFile]::OpenRead($zipPath)
    try {
        $e = $z.GetEntry($entryName)
        if ($null -eq $e) { throw "Entry not found: $entryName in $zipPath" }
        $dir = Split-Path -Parent $destPath
        if ($dir -and -not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
        $s = $e.Open()
        $f = [IO.File]::Create($destPath)
        try { $s.CopyTo($f) } finally { $f.Dispose(); $s.Dispose() }
    } finally { $z.Dispose() }
}

$crZip = Join-Path $fixDir 'call-recording-fix\CallRecordingFix-pixel247-magisk.zip'
$crRec = Join-Path $fixDir 'call-recording-fix\CallRecordingFix-pixel247-recovery.zip'
$fuZip = Join-Path $fixDir 'face-unlock-fix\FaceUnlockFix-magisk.zip'
$fmZip = Join-Path $fixDir 'fm-radio\A21s-FM-Radio-v1.5.zip'

# ---- call recording module ----
Extract-Entry $crZip 'module.prop'                 "$tmp\files\callrecording\module.prop"
Extract-Entry $crZip 'service.sh'                  "$tmp\files\callrecording\service.sh"
Extract-Entry $crZip 'stock.apk'                   "$tmp\files\callrecording\stock.apk"
Extract-Entry $crZip 'patched.apk'                 "$tmp\files\callrecording\patched.apk"
Extract-Entry $crZip 'dialer_phenotype_flags.xml'  "$tmp\files\callrecording\dialer_phenotype_flags.xml"
Extract-Entry $crZip 'files/starting_voice-ar_XA.m4a' "$tmp\files\callrecording\files\starting_voice-ar_XA.m4a"
Extract-Entry $crZip 'files/ending_voice-ar_XA.m4a'   "$tmp\files\callrecording\files\ending_voice-ar_XA.m4a"
Extract-Entry $crRec 'busybox'                     "$tmp\files\busybox"

# ---- face unlock module ----
Extract-Entry $fuZip 'module.prop'                 "$tmp\files\faceunlock\module.prop"
Extract-Entry $fuZip 'vendor/overlay/FaceConfigA21s.apk' "$tmp\files\faceunlock\vendor\overlay\FaceConfigA21s.apk"

# ---- boot animation module (already rebuilt for 720x1600, centered; taken from the v2 zip) ----
New-Item -ItemType Directory -Force -Path "$tmp\files\bootanim\system\product\media" | Out-Null
Extract-Entry $v2Zip 'files/bootanim/module.prop'                          "$tmp\files\bootanim\module.prop"
Extract-Entry $v2Zip 'files/bootanim/system/product/media/bootanimation.zip' "$tmp\files\bootanim\system\product\media\bootanimation.zip"
if (-not (Test-Path -LiteralPath "$tmp\files\bootanim\system\product\media\bootanimation.zip")) { throw 'bootanimation.zip missing' }

# ---- treble prefs ----
New-Item -ItemType Directory -Force -Path "$tmp\files\postboot" | Out-Null
Copy-Item -LiteralPath $trebleSrc -Destination "$tmp\files\postboot\treble_prefs.xml" -Force

# ---- postboot module files ----
$postProp = @'
id=a21s_postboot_fix
name=A21s post-boot settings (Treble audio + Play auto-update)
version=1.0
versionCode=1
author=OpenCode
description=Restores working TrebleApp preferences and audio props, and keeps Google Dialer auto-update disabled after every boot.
'@
[IO.File]::WriteAllText("$tmp\files\postboot\module.prop", $postProp, (New-Object Text.UTF8Encoding($false)))

$postService = @'
#!/system/bin/sh
# Restores the exact working Treble settings and keeps Play from updating Dialer.
MODDIR=${0%/*}
LOG=/data/local/tmp/a21s_postboot.log
PREFS=/data/user/0/me.phh.treble.app/shared_prefs/me.phh.treble.app_preferences.xml
DB=/data/data/com.android.vending/databases/localappstate.db

echo "a21s postboot service started" > "$LOG"

write_prefs() {
  D=$(dirname "$PREFS")
  mkdir -p "$D" 2>/dev/null
  chown 1000:1000 "$D" 2>/dev/null
  chmod 0771 "$D" 2>/dev/null
  chcon u:object_r:system_app_data_file:s0 "$D" 2>/dev/null
  cat "$MODDIR/treble_prefs.xml" > "$PREFS" 2>/dev/null
  chown 1000:1000 "$PREFS" 2>/dev/null
  chmod 0660 "$PREFS" 2>/dev/null
  chcon u:object_r:system_app_data_file:s0 "$PREFS" 2>/dev/null
}

# On a clean flash the phone is still locked at boot, so CE storage is locked.
# Retry until the user unlocks, then restore Dialer flags + silent prompts too.
ensure_files() {
  DP=/data/user/0/com.google.android.dialer
  CR=/data/adb/modules/callrecording_pixel_247
  n=0
  while [ $n -lt 90 ]; do
    write_prefs
    mkdir -p "$DP/files/callrecordingprompt" "$DP/shared_prefs" 2>/dev/null
    if [ -d "$DP/shared_prefs" ]; then
      cp -f "$CR/dialer_phenotype_flags.xml" "$DP/shared_prefs/dialer_phenotype_flags.xml" 2>/dev/null
      cp -f "$CR/files/starting_voice-ar_XA.m4a" "$DP/files/callrecordingprompt/starting_voice-ar_XA.m4a" 2>/dev/null
      cp -f "$CR/files/ending_voice-ar_XA.m4a" "$DP/files/callrecordingprompt/ending_voice-ar_XA.m4a" 2>/dev/null
      if [ -f "$DP/shared_prefs/dialer_phenotype_flags.xml" ] && [ -f "$DP/files/callrecordingprompt/starting_voice-ar_XA.m4a" ]; then
        OWNER=$(stat -c '%u:%g' "$DP" 2>/dev/null || echo 10114:10114)
        chown -R "$OWNER" "$DP/files" "$DP/shared_prefs" 2>/dev/null
        chmod 0660 "$DP/files/callrecordingprompt"/*.m4a "$DP/shared_prefs/dialer_phenotype_flags.xml" 2>/dev/null
        chcon -R u:object_r:app_data_file:s0 "$DP/files" "$DP/shared_prefs" 2>/dev/null
        echo "dialer + treble files restored after unlock" >> "$LOG"
        return 0
      fi
    fi
    sleep 10
    n=$((n + 1))
  done
  echo "WARNING: files not restored (screen not unlocked?)" >> "$LOG"
}

set_audio_props() {
  setprop persist.sys.phh.caf.audio_policy 0 2>/dev/null
  setprop persist.sys.phh.disable_audio_effects 1 2>/dev/null
  setprop persist.bluetooth.system_audio_hal.enabled true 2>/dev/null
  setprop persist.bluetooth.bluetooth_audio_hal.disabled false 2>/dev/null
  setprop persist.sys.bt.esco_transport_unit_size 16 2>/dev/null
  setprop persist.sys.phh.include_all_cameras true 2>/dev/null
}

# Early write, before TrebleApp finishes starting.
write_prefs
set_audio_props

i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 90 ]; do
  sleep 2
  i=$((i + 1))
done
sleep 5

# Write again after boot so in-memory defaults cannot win.
write_prefs
set_audio_props
ensure_files

# Copy Face Unlock overlay from module to system vendor (after screen unlock)
if [ -w /vendor ]; then
  cp -f /data/adb/modules/faceunlock_fix_a21s/vendor/overlay/FaceConfigA21s.apk /vendor/overlay/FaceConfigA21s.apk 2>/dev/null
  chmod 0644 /vendor/overlay/FaceConfigA21s.apk 2>/dev/null
  echo "Face overlay copied to system vendor" >> "$LOG"
fi

# Keep Dialer auto-update off (Play Store may be absent on first boot).
if [ -f "$DB" ]; then
  V=$(sqlite3 "$DB" "select auto_update from appstate where package_name='com.google.android.dialer';" 2>/dev/null)
  if [ "$V" != "2" ]; then
    am force-stop com.android.vending 2>/dev/null
    sqlite3 "$DB" "INSERT OR IGNORE INTO appstate(package_name,auto_update) VALUES('com.google.android.dialer',2);" 2>/dev/null
    sqlite3 "$DB" "UPDATE appstate SET auto_update=2 WHERE package_name='com.google.android.dialer';" 2>/dev/null
    echo "auto_update set to 2" >> "$LOG"
  fi
fi

echo "done. caf=$(getprop persist.sys.phh.caf.audio_policy) eff=$(getprop persist.sys.phh.disable_audio_effects)" >> "$LOG"
exit 0
'@
$postService = $postService.Replace("`r`n", "`n").Replace("`r", "`n")
[IO.File]::WriteAllText("$tmp\files\postboot\service.sh", $postService, (New-Object Text.UTF8Encoding($false)))

# ---- FM radio module (whole tree from the standalone FM zip) ----
$zf = [IO.Compression.ZipFile]::OpenRead($fmZip)
try {
    foreach ($e in $zf.Entries) {
        $rel = $e.FullName.Replace('\', '/')
        if ($rel.EndsWith('/')) { continue }
        $dest = Join-Path "$tmp\files\fmradio" ($rel.Replace('/', '\'))
        $dir = Split-Path -Parent $dest
        if ($dir -and -not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
        $s = $e.Open()
        $f = [IO.File]::Create($dest)
        try { $s.CopyTo($f) } finally { $f.Dispose(); $s.Dispose() }
    }
} finally { $zf.Dispose() }
if (-not (Test-Path -LiteralPath "$tmp\files\fmradio\bin\fmctl")) { throw 'fmctl missing in FM payload' }

# ---- recovery updater ----
New-Item -ItemType Directory -Force -Path "$tmp\META-INF\com\google\android" | Out-Null
$updateBinary = @'
#!/system/bin/sh
set -e
ZIP=$3
TMP=/tmp/a21s_allfix
if [ ! -w /tmp ]; then TMP=/data/local/tmp/a21s_allfix; fi
MODROOT=/data/adb/modules

ui_print() { echo "$1"; }

ui_print "=================================="
ui_print " A21s All-in-One Fix v3"
ui_print " Dialer + Face + Treble + Boot + FM"
ui_print "=================================="

mount /data 2>/dev/null || true
if [ ! -d /data/adb ]; then
  ui_print "ERROR: /data not mounted. Format Data first."
  exit 1
fi

rm -rf "$TMP"
mkdir -p "$TMP" "$MODROOT"
unzip -o "$ZIP" 'files/*' -d "$TMP" >/dev/null 2>&1 || {
  ui_print "ERROR: cannot unzip fix files"
  exit 1
}

# 1) Call recording (Magisk module, id=callrecording_pixel_247)
C="$MODROOT/callrecording_pixel_247"
ui_print "- installing call recording module"
rm -rf "$C"
mkdir -p "$C/files"
cp -f "$TMP/files/callrecording/module.prop" "$C/module.prop"
cp -f "$TMP/files/callrecording/service.sh" "$C/service.sh"
cp -f "$TMP/files/callrecording/stock.apk" "$C/stock.apk"
cp -f "$TMP/files/callrecording/patched.apk" "$C/patched.apk"
cp -f "$TMP/files/callrecording/dialer_phenotype_flags.xml" "$C/dialer_phenotype_flags.xml"
cp -f "$TMP/files/callrecording/files/starting_voice-ar_XA.m4a" "$C/files/starting_voice-ar_XA.m4a"
cp -f "$TMP/files/callrecording/files/ending_voice-ar_XA.m4a" "$C/files/ending_voice-ar_XA.m4a"
chmod 0755 "$C/service.sh"
chmod 0644 "$C/module.prop" "$C/stock.apk" "$C/patched.apk" "$C/dialer_phenotype_flags.xml" "$C/files/starting_voice-ar_XA.m4a" "$C/files/ending_voice-ar_XA.m4a"
restorecon -R "$C" 2>/dev/null || true

# 2) Face unlock overlay (Magisk module, id=faceunlock_fix_a21s)
F="$MODROOT/faceunlock_fix_a21s"
ui_print "- installing face unlock fix"
rm -rf "$F"
mkdir -p "$F/vendor/overlay"
cp -f "$TMP/files/faceunlock/module.prop" "$F/module.prop"
cp -f "$TMP/files/faceunlock/vendor/overlay/FaceConfigA21s.apk" "$F/vendor/overlay/FaceConfigA21s.apk"
chmod 0644 "$F/module.prop" "$F/vendor/overlay/FaceConfigA21s.apk"
restorecon -R "$F" 2>/dev/null || true

# 3) Post-boot settings (Treble + auto-update)
P="$MODROOT/a21s_postboot_fix"
ui_print "- installing post-boot settings"
rm -rf "$P"
mkdir -p "$P"
cp -f "$TMP/files/postboot/module.prop" "$P/module.prop"
cp -f "$TMP/files/postboot/service.sh" "$P/service.sh"
cp -f "$TMP/files/postboot/treble_prefs.xml" "$P/treble_prefs.xml"
chmod 0755 "$P/service.sh"
chmod 0644 "$P/module.prop" "$P/treble_prefs.xml"
restorecon -R "$P" 2>/dev/null || true

# 4) Boot animation fix (Magisk module, id=a21s_bootanim_fix)
B="$MODROOT/a21s_bootanim_fix"
ui_print "- installing boot animation fix (centered)"
rm -rf "$B"
mkdir -p "$B/system/product/media"
cp -f "$TMP/files/bootanim/module.prop" "$B/module.prop"
cp -f "$TMP/files/bootanim/system/product/media/bootanimation.zip" "$B/system/product/media/bootanimation.zip"
chmod 0644 "$B/module.prop" "$B/system/product/media/bootanimation.zip"
restorecon -R "$B" 2>/dev/null || true

# 5) FM radio (Magisk module, id=a21s_fm_radio)
R="$MODROOT/a21s_fm_radio"
ui_print "- installing FM radio module"
rm -rf "$R"
mkdir -p "$R"
cp -rf "$TMP/files/fmradio"/* "$R/"
chmod 0755 "$R/bin/fmctl" "$R/bin/"*.sh "$R/uninstall.sh" 2>/dev/null || true
chmod 0644 "$R/module.prop" "$R/system/priv-app/A21sFMRadio/A21sFMRadio.apk" "$R/system/etc/permissions/privapp-permissions-com.a21s.fm.xml" 2>/dev/null || true
restorecon -R "$R" 2>/dev/null || true

# 6) Repair Magisk busybox when the boot patch has no app installed
mkdir -p /data/adb/magisk
cp -f "$TMP/files/busybox" /data/adb/magisk/busybox
chmod 0755 /data/adb/magisk/busybox
restorecon /data/adb/magisk/busybox 2>/dev/null || true

# Apply immediately if Android is already booted with root.
if command -v pm >/dev/null 2>&1; then
  ui_print "- applying now (Android seems booted)"
  "$C/service.sh" 2>/dev/null || true
  "$P/service.sh" 2>/dev/null || true
fi

rm -rf "$TMP"
ui_print "Done. Reboot once, then verify."
exit 0
'@
$updateBinary = $updateBinary.Replace("`r`n", "`n").Replace("`r", "`n")
[IO.File]::WriteAllText("$tmp\META-INF\com\google\android\update-binary", $updateBinary, (New-Object Text.UTF8Encoding($false)))
[IO.File]::WriteAllText("$tmp\META-INF\com\google\android\updater-script", "ui_print(`"A21s All-in-One Fix v3`");`n", (New-Object Text.UTF8Encoding($false)))

# NOTE: do NOT put module.prop at the zip root. Magisk Manager would treat the
# zip as a plain module and skip our META-INF update-binary, installing nothing.

# ---- zip it ----
if (Test-Path -LiteralPath $outZip) { Remove-Item -LiteralPath $outZip -Force }
$fs = [IO.File]::Create($outZip)
try {
    $zip = [IO.Compression.ZipArchive]::new($fs, [IO.Compression.ZipArchiveMode]::Create, $false)
    try {
        Get-ChildItem -LiteralPath $tmp -Recurse -File | ForEach-Object {
            $rel = $_.FullName.Substring($tmp.Length + 1).Replace('\', '/')
            $entry = $zip.CreateEntry($rel, [IO.Compression.CompressionLevel]::Optimal)
            $es = $entry.Open()
            $src = [IO.File]::OpenRead($_.FullName)
            try { $src.CopyTo($es) } finally { $src.Dispose(); $es.Dispose() }
        }
    } finally { $zip.Dispose() }
} finally { $fs.Dispose() }

Remove-Item -LiteralPath $tmp -Recurse -Force

$i = Get-Item -LiteralPath $outZip
"OUTPUT=$($i.FullName)"
"SIZE_MB=$([math]::Round($i.Length/1MB,2))"
"MD5=$((Get-FileHash -Algorithm MD5 -LiteralPath $outZip).Hash)"
