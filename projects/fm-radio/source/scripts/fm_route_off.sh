#!/system/bin/sh
# fm_route_off.sh - undo fm_route_on.sh (FM session teardown).
# NOTE: intentionally leaves "DAC Gain" raised; resetting it to 0 silences
# normal media playback on the headset (0 == muted on this codec).
T=/system/bin/tinymix
[ -x "$T" ] || T=tinymix

$T "ABOX VPCMIN_DAI7_A" None
$T "ABOX VPCMIN_DAI4_A" None
$T "ABOX SIFM2" None
$T "ABOX NSRC2" RESERVED
$T "ABOX BD_SRCCOM6_A" None
$T "ABOX UAIF0 SPK" RESERVED
$T "ABOX UAIF1 SPK" RESERVED
$T "ABOX BD_SRCCOM0_A" None
$T "ABOX BD_SRCCOM1_A" None
$T "ABOX BD_SRCCOM2_A" None
$T "ABOX BD_SRCCOM3_A" None
$T "HP HP On" 0
$T "EP EP On" 0
$T "Speaker Mute Switch(1:muted_0:un)" 1
echo "fm route off"
