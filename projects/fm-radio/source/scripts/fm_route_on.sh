#!/system/bin/sh
# fm_route_on.sh [headset|speaker]
#
# Applies the stock "fm_radio-headset" / "fm_radio-speaker" path.
#
# Why this is needed even though mixer_paths.xml defines these paths:
#   audio.primary.exynos850.so SKIPS playback routing while FM is on
#   (fmradio_check_need_to_skip_routing). It expects the FM route to be
#   programmed from outside, so nothing connects the DAC and the headset
#   stays silent.  On top of that, "DAC Gain" defaults to 0 on this codec
#   which is *muted*, so even a correct HP route stays silent.
#
# DEV=speaker -> loudspeaker, DEV=headset (default) -> wired headset/earpiece.
DEV="${1:-headset}"
T=/system/bin/tinymix
[ -x "$T" ] || T=tinymix

# --- route-fm: S610 -> SPDY -> NSRC2 -> WDMA2 -> VPCMIN_DAI4/7 (AP capture) ---
$T "ABOX SPDY Rate" 40000
$T "ABOX NSRC2" SPDY
$T "ABOX SIFM2" WDMA
$T "ABOX VPCMIN_DAI4_A" WDMA2
$T "ABOX VPCMIN_DAI7_A" WDMA2

# --- route-fm-playback: DISABLED on purpose --------------------------------
# The DSP FM core (WDMA2 -> BD_SRCCOM6 -> BD_MIXER) and the AP loopback
# (AudioTrack -> VPCMOUT_DAI0..3 -> BD_SRCCOM0..3) carry the SAME station at
# slightly different rates/latency. Mixing both makes the audio sound hissy
# ("وش"). We use the AP loopback only, so keep the DSP feed disconnected.
$T "ABOX BD_SRCCOM6_A" None
$T "ABOX BD_SRCCOM6_B" None

# --- common playback chain: BD_MIXER -> RDMA3 -> SIFS0 --------------------
$T "ABOX SPUS ASRC3" 1
$T "ABOX RDMA3_A" BD_MIXER
$T "ABOX SPUS OUT3" SIFS0
$T "ABOX BD_SRCCOM0_A" VPCMOUT_DAI0
$T "ABOX BD_SRCCOM1_A" VPCMOUT_DAI1
$T "ABOX BD_SRCCOM2_A" VPCMOUT_DAI2
$T "ABOX BD_SRCCOM3_A" VPCMOUT_DAI3
$T "DAC Center Mixer" LR/2
# DAC Gain is 0 by default = silent on this codec; stock fm_radio-headset gain
# path uses 130 130 with DAC Center Gain 0 (see /vendor/etc/mixer_gains.xml).
$T "DAC Gain" 130 130
$T "DAC Center Gain" 0

if [ "$DEV" = "speaker" ]; then
    $T "ABOX Sound Type" SPEAKER
    $T "ABOX UAIF1 SPK" SIFS0
    $T "ABOX UAIF0 SPK" RESERVED
    $T "Speaker Mute Switch(1:muted_0:un)" 0
    $T "HP HP On" 0
    $T "EP EP On" 0
    echo "fm route on (speaker)"
else
    $T "ABOX Sound Type" HEADSET
    $T "ABOX UAIF0 SPK" SIFS0
    $T "ABOX UAIF1 SPK" RESERVED
    $T "Speaker Mute Switch(1:muted_0:un)" 1
    $T "EP EP On" 0
    $T "HP HP On" 1
    echo "fm route on (headset)"
fi
