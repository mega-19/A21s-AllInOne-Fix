#!/system/bin/sh
# Install (or update) the FM helper files that the "FM Radio" app uses.
# Everything lives in one plain directory so removal is a single rm -rf.
set -e
D=/data/adb/a21s_fm
mkdir -p "$D"
cp -f /data/local/tmp/fmctl          "$D/fmctl"
cp -f /data/local/tmp/fm_mixer_on.sh "$D/fm_mixer_on.sh"
cp -f /data/local/tmp/fm_mixer_off.sh "$D/fm_mixer_off.sh"
chmod 755 "$D/fmctl" "$D/fm_mixer_on.sh" "$D/fm_mixer_off.sh"
chown 0:0 "$D" "$D"/* 2>/dev/null || true
ls -lZ "$D"
echo "installed"
