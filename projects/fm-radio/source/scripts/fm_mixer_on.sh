#!/system/bin/sh
# Apply the stock Samsung "fm_radio-*" mixer path from /vendor/etc/mixer_paths.xml
#
#   FM chip (s610) --SPDY--> NSRC2 --> WDMA2 --> BD_SRCCOM6 --> BD_MIXER
#                                                        --> RDMA3 --> SIFS0
#                                                        --> UAIF1 (speaker) / UAIF0 (headset)
#                                                        --> Madera codec
#
# usage: fm_mixer_on.sh speaker|headphone
T=/system/bin/tinymix
OUT="${1:-speaker}"

# ---------------- common part of media-speaker / media-headset ----------------
$T "ABOX SPUS ASRC3" 1
$T "ABOX RDMA3_A" BD_MIXER
$T "ABOX BD_SRCCOM0_A" VPCMOUT_DAI0
$T "ABOX BD_SRCCOM1_A" VPCMOUT_DAI1
$T "ABOX BD_SRCCOM2_A" VPCMOUT_DAI2
$T "ABOX BD_SRCCOM3_A" VPCMOUT_DAI3
$T "ABOX SPUS OUT3" SIFS0

if [ "$OUT" = "headphone" ]; then
    $T "ABOX UAIF0 SPK" SIFS0
    $T "ABOX Sound Type" HEADSET
    $T "DAC Center Mixer" "LR/2"
    $T "EP EP On" 0
    $T "HP HP On" 1
else
    $T "ABOX UAIF1 SPK" SIFS0
    $T "ABOX Sound Type" SPEAKER
    $T "Speaker Mute Switch(1:muted_0:un)" 0
fi

# ---------------- route-fm + route-fm-playback ----------------
$T "ABOX NSRC2" SPDY
$T "ABOX SIFM2" WDMA
$T "ABOX VPCMIN_DAI4_A" WDMA2
$T "ABOX VPCMIN_DAI7_A" WDMA2
$T "ABOX BD_SRCCOM6_A" WDMA2
$T "ABOX BD_SRCCOM6_B" VPCMOUT_DAI6

echo "fm mixer applied: $OUT"
