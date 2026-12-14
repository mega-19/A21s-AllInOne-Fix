#!/system/bin/sh
# Undo the FM mixer path (route-fm / route-fm-playback).
# Normal media playback is unaffected: a reboot restores every boot default,
# and the media path re-applies itself on the next playback anyway.
T=/system/bin/tinymix
$T "ABOX BD_SRCCOM6_B" None
$T "ABOX BD_SRCCOM6_A" None
$T "ABOX VPCMIN_DAI7_A" None
$T "ABOX VPCMIN_DAI4_A" None
$T "ABOX NSRC2" RESERVED
echo "fm mixer cleared"
