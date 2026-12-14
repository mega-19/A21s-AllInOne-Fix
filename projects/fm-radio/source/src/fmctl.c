/*
 * fmctl.c - minimal V4L2 FM radio control for Samsung A21s (s610-radio)
 *
 * Device: /dev/radio0   driver: s610-radio   chip: RichWave (Samsung S610 FM)
 *
 * Why: the GSI has no FM app or FM service, but the stock vendor kernel keeps
 * the V4L2 radio driver.  This tool talks to it directly.
 *
 * Build (static musl cross compiler):
 *   aarch64-linux-musl-gcc -O2 -static -o fmctl fmctl.c
 *
 * Usage:
 *   fmctl info
 *   fmctl tune 100.1 [--hold] [--signal]
 *   fmctl get
 *   fmctl vol 12
 *   fmctl mute 0|1
 *   fmctl off
 *   fmctl seek up|down [--hold]
 */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <signal.h>
#include <time.h>
#include <sys/ioctl.h>
#include <poll.h>
#include <linux/videodev2.h>

#define DEV_PATH "/dev/radio0"

static int g_fd = -1;
static volatile sig_atomic_t g_stop = 0;

#define CID_IFC1 0x0800000au
#define CID_IFC2 0x0800000bu

static void on_sig(int s) { (void)s; g_stop = 1; }

static int xioctl(int fd, unsigned long req, void *arg)
{
    int r;
    do { r = ioctl(fd, req, arg); } while (r < 0 && errno == EINTR);
    return r;
}

static int open_dev(void)
{
    g_fd = open(DEV_PATH, O_RDWR | O_CLOEXEC);
    if (g_fd < 0) {
        fprintf(stderr, "open(%s): %s\n", DEV_PATH, strerror(errno));
        return -1;
    }
    return 0;
}

static void close_dev(void)
{
    if (g_fd >= 0) { close(g_fd); g_fd = -1; }
}

/* This vendor driver does not use the standard V4L2 unit (62.5 Hz / 1/16 kHz):
 * it reports and accepts  freq_raw = MHz * 16,000,000.
 * e.g. 87.5 MHz -> 1,400,000,000 and 108.0 MHz -> 1,728,000,000. */
#define UNITS_PER_MHZ 16000000.0

static int num_units(double mhz) { return (int)(mhz * UNITS_PER_MHZ + 0.5); }
static double units_mhz(unsigned int u) { return (double)u / UNITS_PER_MHZ; }

static void print_cap(void)
{
    struct v4l2_capability cap;
    memset(&cap, 0, sizeof cap);
    if (xioctl(g_fd, VIDIOC_QUERYCAP, &cap) < 0) {
        printf("QUERYCAP failed: %s\n", strerror(errno));
        return;
    }
    printf("driver      : %s\n", (char *)cap.driver);
    printf("card        : %s\n", (char *)cap.card);
    printf("bus_info    : %s\n", (char *)cap.bus_info);
    printf("version     : %u.%u.%u\n",
           (cap.version >> 16) & 0xff, (cap.version >> 8) & 0xff, cap.version & 0xff);
    printf("capabilities: 0x%08x%s%s%s\n", cap.capabilities,
           (cap.capabilities & V4L2_CAP_RADIO) ? " RADIO" : "",
           (cap.capabilities & V4L2_CAP_TUNER) ? " TUNER" : "",
           (cap.capabilities & V4L2_CAP_RDS_CAPTURE) ? " RDS" : "");
}

static int get_tuner(struct v4l2_tuner *t)
{
    memset(t, 0, sizeof *t);
    t->index = 0;
    if (xioctl(g_fd, VIDIOC_G_TUNER, t) < 0) {
        printf("G_TUNER failed: %s\n", strerror(errno));
        return -1;
    }
    return 0;
}

static int get_freq(struct v4l2_frequency *f)
{
    memset(f, 0, sizeof *f);
    f->tuner = 0;
    f->type = V4L2_TUNER_RADIO;
    if (xioctl(g_fd, VIDIOC_G_FREQUENCY, f) < 0) {
        printf("G_FREQUENCY failed: %s\n", strerror(errno));
        return -1;
    }
    return 0;
}

static int set_freq_mhz(double mhz)
{
    struct v4l2_frequency f;
    memset(&f, 0, sizeof f);
    f.tuner = 0;
    f.type = V4L2_TUNER_RADIO;
    f.frequency = (unsigned int)num_units(mhz);
    if (xioctl(g_fd, VIDIOC_S_FREQUENCY, &f) < 0) {
        printf("S_FREQUENCY(%u = %.3f MHz) failed: %s\n",
               f.frequency, mhz, strerror(errno));
        return -1;
    }
    return 0;
}

static int get_ctrl_int(unsigned int id, int *out)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = id;
    if (xioctl(g_fd, VIDIOC_G_CTRL, &c) < 0) return -1;
    *out = c.value;
    return 0;
}

#define CID_RSSI 0x08000005u
#define CID_SNR  0x08000006u
#define CID_RSSI_TH 0x0800000cu
#define CID_RDS_ON  0x08000009u
#define CID_BLEND_COEFF 0x08000003u
#define CID_REG_ADDR    0x0800000fu
#define CID_REG_RW      0x08000010u

static int set_ctrl_int(unsigned int id, int val)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = id;
    c.value = val;
    return xioctl(g_fd, VIDIOC_S_CTRL, &c);
}

static long now_ms(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

/* read raw RDS bytes (blocks or parser events) for a bounded time, as hex */
static void rds_hex(int ms)
{
    int fl = fcntl(g_fd, F_GETFL, 0);
    if (fl >= 0) fcntl(g_fd, F_SETFL, fl & ~O_NONBLOCK);
    long end = now_ms() + ms;
    while (!g_stop && now_ms() < end) {
        struct pollfd p = { .fd = g_fd, .events = POLLIN };
        long left = end - now_ms();
        if (left < 0) left = 0;
        int r = poll(&p, 1, (int)left);
        if (r <= 0) break;
        unsigned char buf[192];
        ssize_t n = read(g_fd, buf, sizeof buf);
        if (n <= 0) continue;
        for (ssize_t i = 0; i < n; i++)
            printf("%02x", buf[i]);
    }
    if (fl >= 0) fcntl(g_fd, F_SETFL, fl);
    printf("\n");
}

/* read RDS blocks for a bounded time; the driver's read() blocks by default */
static void rds_dump(int ms)
{
    int fl = fcntl(g_fd, F_GETFL, 0);
    if (fl >= 0) fcntl(g_fd, F_SETFL, fl & ~O_NONBLOCK);
    long end = now_ms() + ms;
    int blocks = 0, printed = 0;
    while (!g_stop && now_ms() < end) {
        struct pollfd p = { .fd = g_fd, .events = POLLIN };
        long left = end - now_ms();
        if (left < 0) left = 0;
        int r = poll(&p, 1, (int)left);
        if (r <= 0) break;
        struct v4l2_rds_data buf[4];
        ssize_t n = read(g_fd, buf, sizeof buf);
        if (n <= 0) continue;
        int cnt = (int)(n / (ssize_t)sizeof(buf[0]));
        blocks += cnt;
        for (int i = 0; i < cnt && printed < 400; i++, printed++)
            printf(" %c%02x%02x", buf[i].block, buf[i].msb, buf[i].lsb);
    }
    if (fl >= 0) fcntl(g_fd, F_SETFL, fl);
    printf(" blocks=%d\n", blocks);
}

/*
 * The search threshold is a signed dBm value stored in a u8, so -85 dBm is
 * written as 171.  The S610 default (142 = -114 dBm) accepts almost anything,
 * which makes a hardware seek stop on the very first channel.
 */
static int set_rssi_th(int dbm)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = CID_RSSI_TH;
    c.value = dbm & 0xff;
    if (xioctl(g_fd, VIDIOC_S_CTRL, &c) < 0) {
        printf("set rssi_th %d failed: %s\n", dbm, strerror(errno));
        return -1;
    }
    return 0;
}

static void print_state(void)
{
    struct v4l2_frequency f;
    struct v4l2_tuner t;
    struct v4l2_control c;

    if (get_freq(&f) == 0)
        printf("frequency   : %u units = %.2f MHz\n", f.frequency, units_mhz(f.frequency));

    if (get_tuner(&t) == 0) {
        printf("tuner       : %s\n", (char *)t.name);
        printf("range       : %.2f - %.2f MHz\n",
               units_mhz(t.rangelow), units_mhz(t.rangehigh));
        printf("signal      : %d\n", t.signal);
        printf("afc         : 0x%x\n", t.afc);
        printf("rxsubchans  : 0x%x%s%s%s\n", t.rxsubchans,
               (t.rxsubchans & V4L2_TUNER_SUB_MONO) ? " MONO" : "",
               (t.rxsubchans & V4L2_TUNER_SUB_STEREO) ? " STEREO" : "",
               (t.rxsubchans & V4L2_TUNER_SUB_RDS) ? " RDS" : "");
        printf("audmode     : 0x%x\n", t.audmode);
        printf("capability  : 0x%x\n", t.capability);
    }

    memset(&c, 0, sizeof c);
    c.id = V4L2_CID_AUDIO_VOLUME;
    if (xioctl(g_fd, VIDIOC_G_CTRL, &c) == 0)
        printf("volume      : %d\n", c.value);

    memset(&c, 0, sizeof c);
    c.id = V4L2_CID_AUDIO_MUTE;
    if (xioctl(g_fd, VIDIOC_G_CTRL, &c) == 0)
        printf("mute        : %d\n", c.value);

    int rssi, snr;
    if (get_ctrl_int(CID_RSSI, &rssi) == 0)
        printf("rssi        : %d\n", rssi);
    if (get_ctrl_int(CID_SNR, &snr) == 0)
        printf("snr         : %d\n", snr);
}

static int set_volume(int v)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = V4L2_CID_AUDIO_VOLUME;
    c.value = v;
    if (xioctl(g_fd, VIDIOC_S_CTRL, &c) < 0) {
        printf("set volume %d failed: %s\n", v, strerror(errno));
        return -1;
    }
    return 0;
}

static int set_mute(int m)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = V4L2_CID_AUDIO_MUTE;
    c.value = m;
    if (xioctl(g_fd, VIDIOC_S_CTRL, &c) < 0) {
        printf("set mute %d failed: %s\n", m, strerror(errno));
        return -1;
    }
    return 0;
}

/*
 * Force mono / stereo.  This is the real fix for the hiss of a weak station:
 * in stereo the demodulator also outputs the noisy 38 kHz L-R subcarrier, which
 * is what listeners hear as "ظˆط´".  The driver implements mono by loading
 * blend_coeffs_dis (0x00FF) instead of blend_coeffs_soft (0x095A).
 */
static int set_audmode(unsigned int mode)
{
    struct v4l2_tuner t;
    memset(&t, 0, sizeof t);
    t.index = 0;
    t.audmode = mode;
    if (xioctl(g_fd, VIDIOC_S_TUNER, &t) < 0) {
        printf("S_TUNER(audmode=%u) failed: %s\n", mode, strerror(errno));
        return -1;
    }
    return 0;
}

/*
 * V4L2_CID_TUNE_DEEMPHASIS on this driver is a plain on/off switch for the
 * chip's de-emphasis filter: 1 -> off, 2 -> on (75 us).  Off makes the treble
 * harsher and the hiss more audible.
 */
static int set_deemph(int on)
{
    struct v4l2_control c;
    memset(&c, 0, sizeof c);
    c.id = V4L2_CID_TUNE_DEEMPHASIS;
    c.value = on ? 2 : 1;
    if (xioctl(g_fd, VIDIOC_S_CTRL, &c) < 0) {
        printf("set deemph %d failed: %s\n", on, strerror(errno));
        return -1;
    }
    return 0;
}

static int set_blend_coeff(int v)
{
    if (v < 0) v = 0;
    if (v > 0xffff) v = 0xffff;
    if (set_ctrl_int(CID_BLEND_COEFF, v) < 0) {
        printf("set blend %d failed: %s\n", v, strerror(errno));
        return -1;
    }
    return 0;
}

/* raw S610 register access (register window 0x08000010/0x08000011) */
static int speedy_set(unsigned int addr, unsigned int val)
{
    if (set_ctrl_int(CID_REG_ADDR, (int)addr) < 0) return -1;
    if (set_ctrl_int(CID_REG_RW, (int)val) < 0) return -1;
    return 0;
}

static int speedy_get(unsigned int addr, int *out)
{
    if (set_ctrl_int(CID_REG_ADDR, (int)addr) < 0) return -1;
    return get_ctrl_int(CID_REG_RW, out);
}

/* diagnostic: print the non-zero S610 registers of an address window */
static void speedy_scan(unsigned int lo, unsigned int hi)
{
    for (unsigned int a = lo; a <= hi && !g_stop; a++) {
        int v = -1;
        if (speedy_get(a, &v) == 0 && v != 0 && v != -1)
            printf("reg[0x%03x] = 0x%08x\n", a, v);
    }
}

static void list_ctrls(void)
{
    struct v4l2_queryctrl q;
    struct v4l2_querymenu m;
    static const unsigned int ranges[][2] = {
        { V4L2_CID_BASE,          V4L2_CID_BASE + 0xff },
        { V4L2_CID_CAMERA_CLASS_BASE, V4L2_CID_CAMERA_CLASS_BASE + 0x30 },
        { 0x08000000u,            0x080000ffu },
        { 0x00982000u,            0x009820ffu },
    };
    for (unsigned int r = 0; r < sizeof(ranges) / sizeof(ranges[0]); r++) {
        for (unsigned int id = ranges[r][0]; id <= ranges[r][1]; id++) {
            memset(&q, 0, sizeof q);
            q.id = id;
            if (xioctl(g_fd, VIDIOC_QUERYCTRL, &q) < 0) continue;
            if (q.flags & V4L2_CTRL_FLAG_DISABLED) continue;
            printf("ctrl 0x%08x %-32s type=%u min=%d max=%d step=%d def=%d\n",
                   q.id, (char *)q.name, q.type, q.minimum, q.maximum, q.step, q.default_value);
            if (q.type == V4L2_CTRL_TYPE_MENU || q.type == V4L2_CTRL_TYPE_INTEGER_MENU) {
                for (int i = q.minimum; i <= q.maximum; i++) {
                    memset(&m, 0, sizeof m);
                    m.id = q.id;
                    m.index = i;
                    if (xioctl(g_fd, VIDIOC_QUERYMENU, &m) == 0)
                        printf("       [%d] %s\n", i, (char *)m.name);
                }
            }
        }
    }
}

static int read_rds_raw(void)
{
    struct v4l2_rds_data buf[64];
    ssize_t n = read(g_fd, buf, sizeof buf);
    if (n <= 0) return 0;
    int cnt = (int)(n / (ssize_t)sizeof(buf[0]));
    printf("[rds]");
    for (int i = 0; i < cnt; i++)
        printf(" %c%02x%02x", buf[i].block, buf[i].msb, buf[i].lsb);
    printf("\n");
    return cnt;
}

static void hold_loop(int rds)
{
    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);
    if (rds) {
        int fl = fcntl(g_fd, F_GETFL, 0);
        fcntl(g_fd, F_SETFL, fl | O_NONBLOCK);
    }
    int n = 0;
    struct v4l2_tuner t;
    while (!g_stop) {
        struct timespec ts = { .tv_sec = 1, .tv_nsec = 0 };
        nanosleep(&ts, NULL);
        if (rds) {
            for (int i = 0; i < 20; i++) {
                if (read_rds_raw() <= 0) { usleep(20000); if (g_stop) break; }
            }
        }
        if (++n % 5 == 0 && get_tuner(&t) == 0)
            printf("[hold] signal=%d subchans=0x%x\n", t.signal, t.rxsubchans);
        if (n % 30 == 0) fflush(stdout);
    }
    printf("stopping\n");
}

static void get_status_line(char *out, size_t n)
{
    struct v4l2_frequency f;
    struct v4l2_tuner t;
    memset(&f, 0, sizeof f); memset(&t, 0, sizeof t);
    f.tuner = 0; f.type = V4L2_TUNER_RADIO; t.index = 0;
    double mhz = 0.0; int sig = -1; unsigned int sub = 0;
    if (xioctl(g_fd, VIDIOC_G_FREQUENCY, &f) == 0) mhz = units_mhz(f.frequency);
    if (xioctl(g_fd, VIDIOC_G_TUNER, &t) == 0) { sig = t.signal; sub = t.rxsubchans; }
    int rssi = -1, snr = -1;
    get_ctrl_int(CID_RSSI, &rssi);
    get_ctrl_int(CID_SNR, &snr);
    snprintf(out, n, "STATUS freq=%.2f signal=%d rssi=%d snr=%d subchans=0x%x audmode=%u",
             mhz, sig, rssi, snr, sub, t.audmode);
}

static void daemon_loop(void)
{
    char line[256];
    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);
    setvbuf(stdout, NULL, _IOLBF, 0);
    {
        int fl = fcntl(g_fd, F_GETFL, 0);
        fcntl(g_fd, F_SETFL, fl | O_NONBLOCK);
    }
    /*
     * V4L2_CID_AUDIO_MUTE must be 1 for the DIGITAL (SPDY) output to carry the
     * demodulated audio.  With 0 the S610 keeps the analog line-out path alive
     * and the ABOX capture DMA only returns zeros (verified on SM-A217F).
     */
    set_mute(1);
    /*
     * Weak stations: default to mono.  The stereo L-R subcarrier is where the
     * hiss comes from, and on a city fringe signal it is nearly all noise.
     * "mono 0" switches back to stereo.
     */
    unsigned int audmode = V4L2_TUNER_MODE_MONO;
    set_audmode(audmode);
    set_deemph(1);
    static char st[160];
    get_status_line(st, sizeof st);
    printf("READY %s\n", st);

    while (!g_stop && fgets(line, sizeof line, stdin)) {
        char cmd[32] = {0};
        char arg[64] = {0};
        int n = sscanf(line, "%31s %63s", cmd, arg);
        if (n <= 0) continue;
        if (!strcmp(cmd, "quit") || !strcmp(cmd, "exit")) break;
        else if (!strcmp(cmd, "tune") && n >= 2) {
            double mhz = atof(arg);
            if (mhz < 50 || mhz > 130) { printf("ERR bad frequency\n"); continue; }
            if (set_freq_mhz(mhz) == 0) {
                set_mute(1);
                set_audmode(audmode);      /* the demod keeps its mode across tunes */
                usleep(250000);
                get_status_line(st, sizeof st);
                printf("OK %s\n", st);
            } else printf("ERR tune failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "mono")) {
            audmode = (n >= 2 && atoi(arg) == 0) ? V4L2_TUNER_MODE_STEREO
                                                 : V4L2_TUNER_MODE_MONO;
            if (set_audmode(audmode) == 0)
                printf("OK audmode=%u\n", audmode);
            else printf("ERR mono failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "deemph") && n >= 2) {
            int v = atoi(arg) ? 1 : 0;
            if (set_deemph(v) == 0) printf("OK deemph=%d\n", v);
            else printf("ERR deemph failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "blend") && n >= 2) {
            int v = (int)strtol(arg, NULL, 0);
            if (set_blend_coeff(v) == 0) printf("OK blend=%d\n", v);
            else printf("ERR blend failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "seek") && n >= 2) {
            struct v4l2_hw_freq_seek s;
            memset(&s, 0, sizeof s);
            s.tuner = 0;
            s.type = V4L2_TUNER_RADIO;
            s.seek_upward = !strcmp(arg, "up");
            s.wrap_around = 1;
            /* the S610 driver rejects rangelow >= rangehigh with EINVAL */
            s.rangelow = 76000;      /* 76.0 MHz */
            s.rangehigh = 108000;    /* 108.0 MHz */
            s.spacing = 50000;       /* 50 kHz */
            /* the S610 driver refuses seek on a non-blocking fd (EAGAIN) */
            int fl = fcntl(g_fd, F_GETFL, 0);
            if (fl >= 0) fcntl(g_fd, F_SETFL, fl & ~O_NONBLOCK);
            int rc = xioctl(g_fd, VIDIOC_S_HW_FREQ_SEEK, &s);
            int se = errno;
            if (fl >= 0) fcntl(g_fd, F_SETFL, fl);
            if (rc < 0) {
                errno = se;
                printf("ERR seek failed errno=%d\n", errno);
                /* fall back: no hardware seek, let the app step manually */
            } else {
                get_status_line(st, sizeof st);
                printf("OK %s\n", st);
            }
        } else if (!strcmp(cmd, "vol") && n >= 2) {
            if (set_volume(atoi(arg)) == 0) printf("OK volume=%d\n", atoi(arg));
            else printf("ERR volume failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "mute") && n >= 2) {
            if (set_mute(atoi(arg)) == 0) printf("OK mute=%d\n", atoi(arg));
            else printf("ERR mute failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "th") && n >= 2) {
            int v = atoi(arg);
            if (set_rssi_th(v) == 0) printf("OK rssi_th=%d\n", v);
            else printf("ERR th failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "rdson") && n >= 2) {
            int v = atoi(arg);
            if (set_ctrl_int(CID_RDS_ON, v) == 0) printf("OK rdson=%d\n", v);
            else printf("ERR rdson failed errno=%d\n", errno);
        } else if (!strcmp(cmd, "rdsdump") && n >= 2) {
            printf("RDS");
            rds_dump(atoi(arg));
            printf("OK rdsdump\n");
        } else if (!strcmp(cmd, "rdshex") && n >= 2) {
            printf("RDSHEX");
            rds_hex(atoi(arg));
            printf("OK rdshex\n");
        } else if (!strcmp(cmd, "sig")) {
            int rssi = -1, snr = -1, a = -1, b = -1;
            get_ctrl_int(CID_RSSI, &rssi);
            get_ctrl_int(CID_SNR, &snr);
            get_ctrl_int(CID_IFC1, &a);
            get_ctrl_int(CID_IFC2, &b);
            printf("OK sig rssi=%d snr=%d ifc1=%d ifc2=%d\n", rssi, snr, a, b);
        } else if (!strcmp(cmd, "get")) {
            get_status_line(st, sizeof st);
            printf("OK %s\n", st);
        } else if (!strcmp(cmd, "info")) {
            print_cap();
            print_state();
            printf("OK info\n");
        } else if (!strcmp(cmd, "off")) {
            set_mute(1);
            printf("OK off\n");
        } else if (!strcmp(cmd, "rds")) {
            int total = 0;
            for (int i = 0; i < 40; i++) {
                struct v4l2_rds_data buf[16];
                ssize_t n = read(g_fd, buf, sizeof buf);
                if (n <= 0) break;
                int cnt = (int)(n / (ssize_t)sizeof(buf[0]));
                total += cnt;
                if (i == 0) printf("RDS");
                for (int j = 0; j < cnt; j++)
                    printf(" %c%02x%02x", buf[j].block, buf[j].msb, buf[j].lsb);
            }
            if (total == 0) printf("OK rds none\n");
            else printf(" blocks=%d\nOK rds\n", total);
        } else {
            printf("ERR unknown command\n");
        }
    }
    printf("BYE\n");
}

int main(int argc, char **argv)
{
    if (argc < 2) {
        fprintf(stderr,
            "usage: %s info | ctrls | get | tune <MHz> [--hold] [--rds] | vol <n> | mute <0|1> | mono [0|1] | deemph <0|1> | blend <coeff> | regr <addr> | regw <addr> <val> | th <dBm> | off | seek up|down | daemon\n",
            argv[0]);
        return 2;
    }
    if (open_dev() < 0) return 1;

    const char *cmd = argv[1];
    int rc = 0;

    if (!strcmp(cmd, "daemon")) {
        daemon_loop();
    } else if (!strcmp(cmd, "ctrls")) {
        list_ctrls();
    } else if (!strcmp(cmd, "info")) {
        print_cap();
        print_state();
    } else if (!strcmp(cmd, "get")) {
        print_state();
    } else if (!strcmp(cmd, "tune")) {
        if (argc < 3) { fprintf(stderr, "tune needs MHz\n"); rc = 2; goto out; }
        double mhz = atof(argv[2]);
        if (mhz < 50 || mhz > 130) { fprintf(stderr, "bad MHz\n"); rc = 2; goto out; }
        if (set_freq_mhz(mhz) == 0) {
            struct v4l2_tuner t;
            set_mute(1);          /* keep the digital output unmuted-but-routed */
            usleep(300000);
            if (get_tuner(&t) == 0)
                printf("tuned %.2f MHz signal=%d subchans=0x%x\n",
                       mhz, t.signal, t.rxsubchans);
            print_state();
        } else rc = 1;
        for (int i = 3; i < argc; i++) {
            if (!strcmp(argv[i], "--hold")) {
                int rds = 0;
                for (int j = 3; j < argc; j++) if (!strcmp(argv[j], "--rds")) rds = 1;
                hold_loop(rds);
            }
        }
    } else if (!strcmp(cmd, "vol")) {
        if (argc < 3) { rc = 2; goto out; }
        rc = set_volume(atoi(argv[2])) == 0 ? 0 : 1;
        print_state();
    } else if (!strcmp(cmd, "mute")) {
        if (argc < 3) { rc = 2; goto out; }
        rc = set_mute(atoi(argv[2])) == 0 ? 0 : 1;
    } else if (!strcmp(cmd, "mono")) {
        int want = (argc >= 3 && atoi(argv[2]) == 0) ? V4L2_TUNER_MODE_STEREO
                                                     : V4L2_TUNER_MODE_MONO;
        rc = set_audmode(want) == 0 ? 0 : 1;
        struct v4l2_tuner t;
        if (get_tuner(&t) == 0)
            printf("audmode=%u%s\n", t.audmode,
                   t.audmode == V4L2_TUNER_MODE_MONO ? " MONO" : " STEREO");
    } else if (!strcmp(cmd, "deemph")) {
        if (argc < 3) { rc = 2; goto out; }
        int want = atoi(argv[2]) ? 1 : 0;
        rc = set_deemph(want) == 0 ? 0 : 1;
        if (rc == 0) printf("deemph=%d\n", want);
    } else if (!strcmp(cmd, "blend")) {
        if (argc < 3) { rc = 2; goto out; }
        int v = (int)strtol(argv[2], NULL, 0);
        rc = set_blend_coeff(v) == 0 ? 0 : 1;
        if (rc == 0) printf("blend=%d (0x%04x)\n", v, v);
    } else if (!strcmp(cmd, "regr")) {
        if (argc < 3) { rc = 2; goto out; }
        unsigned int addr = (unsigned int)strtoul(argv[2], NULL, 0);
        int v = -1;
        if (speedy_get(addr, &v) == 0) printf("reg[0x%06x] = 0x%08x\n", addr, v);
        else { printf("read 0x%06x failed: %s\n", addr, strerror(errno)); rc = 1; }
    } else if (!strcmp(cmd, "regw")) {
        if (argc < 4) { rc = 2; goto out; }
        unsigned int addr = (unsigned int)strtoul(argv[2], NULL, 0);
        unsigned int val  = (unsigned int)strtoul(argv[3], NULL, 0);
        rc = speedy_set(addr, val) == 0 ? 0 : 1;
        if (rc == 0) printf("reg[0x%06x] <- 0x%08x\n", addr, val);
        else printf("write 0x%06x failed: %s\n", addr, strerror(errno));
    } else if (!strcmp(cmd, "regscan")) {
        unsigned int lo = argc >= 3 ? (unsigned int)strtoul(argv[2], NULL, 0) : 0;
        unsigned int hi = argc >= 4 ? (unsigned int)strtoul(argv[3], NULL, 0) : 0x1ff;
        speedy_scan(lo, hi);
    } else if (!strcmp(cmd, "th")) {
        if (argc < 3) { rc = 2; goto out; }
        rc = set_rssi_th(atoi(argv[2])) == 0 ? 0 : 1;
    } else if (!strcmp(cmd, "off")) {
        set_mute(1);
        /* closing the fd powers the tuner down on this driver */
        rc = 0;
    } else if (!strcmp(cmd, "seek")) {
        if (argc < 3) { rc = 2; goto out; }
        struct v4l2_hw_freq_seek s;
        memset(&s, 0, sizeof s);
        s.tuner = 0;
        s.type = V4L2_TUNER_RADIO;
        s.seek_upward = !strcmp(argv[2], "up");
        s.wrap_around = 1;
        s.rangelow = 76000;
        s.rangehigh = 108000;
        s.spacing = 50000;
        int fl = fcntl(g_fd, F_GETFL, 0);
        if (fl >= 0) fcntl(g_fd, F_SETFL, fl & ~O_NONBLOCK);
        int sr = xioctl(g_fd, VIDIOC_S_HW_FREQ_SEEK, &s);
        if (fl >= 0) fcntl(g_fd, F_SETFL, fl);
        if (sr < 0) {
            printf("S_HW_FREQ_SEEK failed: %s\n", strerror(errno));
            rc = 1;
        } else {
            print_state();
            for (int i = 3; i < argc; i++)
                if (!strcmp(argv[i], "--hold")) hold_loop(0);
        }
    } else {
        fprintf(stderr, "unknown command %s\n", cmd);
        rc = 2;
    }

out:
    close_dev();
    return rc;
}
