package com.a21s.fm;

import android.content.ContentValues;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * FM radio engine for the Galaxy A21s (SM-A217F).
 *
 * The chip is a RichWave S610 exposed as a V4L2 radio device (/dev/radio0).
 * Tuning needs root, the vendor audio HAL must be told that FM is on, and the
 * demodulated audio is then delivered by the vendor HAL as
 * AUDIO_SOURCE_FM_TUNER (1998) at 44100 Hz / stereo / PCM16.
 *
 * Everything that needs privileges goes through "su"; the audio capture and
 * playback stay inside this (privileged) app process so that volume, audio
 * focus and background playback behave like a normal media app.
 */
public final class Fm {

    // ------------------------------------------------------------ public API

    public interface Listener {
        void onState(State s);
    }

    public static final class State {
        public boolean running;
        public boolean capturing;
        public boolean busy;
        public double freq = 104.0;
        public int gain = 12;
        public int rssi = -1;
        public int snr = -1;
        public int subchans;
        public int rms;
        public int peak;
        public int level;          // 0..100 for the meter
        public float boostDb;      // current automatic boost in dB (for the UI)
        public int dac = 130;      // DAC Gain, 0..234 (analog output stage)
        public String msg = "";
        public String rds = "";
    }

    public static final double MIN_MHZ = 87.5;
    public static final double MAX_MHZ = 108.0;

    private static final String[] BIN_DIRS = {
            "/data/adb/modules/a21s_fm_radio/bin",
            "/data/adb/modules_update/a21s_fm_radio/bin",
            "/data/adb/a21s_fm",
    };

    private static Fm INSTANCE;

    public static synchronized Fm get() {
        if (INSTANCE == null) INSTANCE = new Fm();
        return INSTANCE;
    }

    public static boolean hasRoot() {
        try {
            Process p = new ProcessBuilder("su", "-c", "id -u").redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l = r.readLine();
            p.waitFor(8, TimeUnit.SECONDS);
            return l != null && l.trim().equals("0");
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------- internals

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor();
    private final State st = new State();

    private String binDir;
    private volatile boolean wanted;      // user wants radio on
    private Process daemon;
    private BufferedWriter daemonIn;
    private volatile AudioRecord rec;
    private volatile AudioTrack trk;
    private Thread audioThread;
    private volatile boolean daemonReady;
    /** "headset" (wired) or "speaker" (loudspeaker); drives fm_route_on.sh. */
    private volatile String outputDevice = "headset";
    private final java.util.concurrent.atomic.AtomicBoolean stopping =
            new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean scanAbort;
    private volatile String rdsPs = "";
    private volatile String rdsRt = "";
    private final RdsDecoder rdsDec = new RdsDecoder();
    private volatile boolean pollingStarted;
    private final java.io.ByteArrayOutputStream evPending = new java.io.ByteArrayOutputStream();
    private int rdsPi = -1;

    // recording: writes the exact samples being played (post auto-boost) to WAV
    private volatile boolean recording;
    private volatile OutputStream recOut;
    private volatile long recBytes;
    private volatile String recName = "";
    private volatile Uri recUri;
    private volatile boolean recViaPublic;
    private Context recCtx;

    public interface ScanAllCallback {
        void onDone(List<Double> freqs);
    }

    private volatile ScanAllCallback scanAllCallback;
    private Thread scanAllThread;

    private Fm() {
    }

    public String binDir() {
        if (binDir == null) {
            for (String d : BIN_DIRS) {
                if (testBin(d)) { binDir = d; break; }
            }
            if (binDir == null) binDir = BIN_DIRS[BIN_DIRS.length - 1];
        }
        return binDir;
    }

    /** /data/adb is root-only, so probe as root instead of using File.exists(). */
    private static boolean testBin(String d) {
        try {
            Process p = new ProcessBuilder("su", "-c",
                    "test -x " + d + "/fmctl && test -f " + d + "/fm_on.sh && echo YES")
                    .redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            boolean ok = false;
            while ((l = r.readLine()) != null) {
                if ("YES".equals(l.trim())) ok = true;
            }
            p.waitFor(6, TimeUnit.SECONDS);
            return ok;
        } catch (Throwable t) {
            return false;
        }
    }

    public void addListener(Listener l) {
        synchronized (listeners) { if (!listeners.contains(l)) listeners.add(l); }
        l.onState(snapshot());
    }

    public void removeListener(Listener l) {
        synchronized (listeners) { listeners.remove(l); }
    }

    public State snapshot() {
        State c = new State();
        synchronized (st) {
            c.running = st.running; c.capturing = st.capturing; c.busy = st.busy;
            c.freq = st.freq; c.gain = st.gain; c.rssi = st.rssi; c.snr = st.snr;
            c.subchans = st.subchans; c.rms = st.rms; c.peak = st.peak; c.level = st.level;
            c.boostDb = st.boostDb; c.dac = st.dac;
            c.msg = st.msg; c.rds = st.rds;
        }
        return c;
    }

    private void update(String msg) {
        final State snap;
        synchronized (st) {
            if (msg != null) {
                st.msg = msg;
                if (!msg.startsWith("بحث")) android.util.Log.i("FmRadio", "msg: " + msg);
            }
            snap = snapshot();
        }
        ui.post(() -> {
            List<Listener> copy;
            synchronized (listeners) { copy = new ArrayList<>(listeners); }
            for (Listener l : copy) l.onState(snap);
        });
    }

    // ------------------------------------------------------------- lifecycle

    public void start(final double freq) {
        if (st.running || st.busy || stopping.get()) return;
        wanted = true;
        synchronized (st) { st.busy = true; st.freq = clamp(freq); }
        update("جاري التشغيل…");
        new Thread(this::startBlocking, "fm-start").start();
    }

    public void stop() {
        if (stopping.getAndSet(true)) return;
        wanted = false;
        synchronized (st) { st.busy = true; }
        update("جاري الإيقاف…");
        new Thread(() -> {
            try {
                stopBlocking();
            } finally {
                stopping.set(false);
            }
        }, "fm-stop").start();
    }

    public void tune(double mhz) {
        final double f = clamp(Math.round(mhz * 10) / 10.0);
        if (!st.running) { preset(f); return; }
        synchronized (st) { st.freq = f; }
        resetRds();
        new Thread(() -> {
            send("tune " + String.format(Locale.US, "%.1f", f));
            send("rdson 5");
            update(null);
        }, "fm-tune").start();
    }

    /** select the frequency used by the next start (no daemon command) */
    public void preset(double mhz) {
        if (st.running || st.busy) return;
        synchronized (st) { st.freq = clamp(Math.round(mhz * 10) / 10.0); }
        resetRds();
        update(null);
    }

    public void nudge(double d) { tune(st.freq + d); }

    /**
     * 0..15 = maximum automatic boost level.  0 disables it (raw pass-through).
     * The chip volume stays at its maximum (15) because that is the cleanest
     * point of the demodulator; loudness is handled by the level boost below.
     */
    public void setGain(int g) {
        if (g < 0) g = 0;
        if (g > 15) g = 15;
        synchronized (st) { st.gain = g; }
        update(null);
    }

    /**
     * Analog output level of the codec (DAC Gain, 0..234).  Stock FM uses 130;
     * the slider lets the user raise it live.  Applied immediately while the
     * radio is running and re-applied after every route (re)program.
     */
    public void setDacGain(int v) {
        if (v < 0) v = 0;
        if (v > 234) v = 234;
        boolean run;
        synchronized (st) { st.dac = v; run = st.running; }
        update(null);
        if (run) new Thread(this::applyDac, "fm-dac").start();
    }

    private void applyDac() {
        int v;
        synchronized (st) { v = st.dac; }
        suBlocking("tinymix 'DAC Gain' " + v + " " + v
                + "; tinymix 'DAC Center Gain' 0", 8000);
    }

    public void cancelScan() { scanAbort = true; }

    public String outputDevice() { return outputDevice; }

    public String rdsPs() { return rdsPs; }
    public String rdsRt() { return rdsRt; }

    public void setRecordContext(Context c) {
        if (c != null) recCtx = c.getApplicationContext();
    }

    public boolean isRecording() { return recording; }

    /**
     * Start recording the played samples as WAV.
     * Save location (pref "rec_loc"): "music" = Music/FM Radio (MediaStore),
     * "app" = app external files dir, "custom" = user-picked SAF tree (pref "rec_tree").
     * Falls back to the app dir if the chosen location fails.
     */
    public synchronized boolean startRecording() {
        if (recording || !st.running || scanning()) return false;
        String name = "FM_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".wav";
        OutputStream out = null;
        Uri uri = null;
        boolean pub = false;
        try {
            String mode = recCtx != null
                    ? recCtx.getSharedPreferences("fm", Context.MODE_PRIVATE).getString("rec_loc", "music")
                    : "music";
            if ("custom".equals(mode) && recCtx != null) {
                String tree = recCtx.getSharedPreferences("fm", Context.MODE_PRIVATE)
                        .getString("rec_tree", null);
                if (tree != null) {
                    try {
                        Uri treeUri = Uri.parse(tree);
                        Uri parent = DocumentsContract.buildDocumentUriUsingTree(treeUri,
                                DocumentsContract.getTreeDocumentId(treeUri));
                        uri = DocumentsContract.createDocument(
                                recCtx.getContentResolver(), parent, "audio/wav", name);
                        if (uri != null) out = recCtx.getContentResolver().openOutputStream(uri, "w");
                        pub = false;
                    } catch (Throwable ignored) {
                        out = null;
                        uri = null;
                    }
                }
            }
            if (out == null && "music".equals(mode) && recCtx != null && Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav");
                v.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/FM Radio");
                v.put(MediaStore.Audio.Media.IS_PENDING, 1);
                uri = recCtx.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v);
                if (uri != null) {
                    out = recCtx.getContentResolver().openOutputStream(uri, "w");
                    pub = out != null;
                }
            }
            if (out == null && recCtx != null) {
                File dir = recCtx.getExternalFilesDir(null);
                if (dir != null) {
                    File sub = new File(dir, "FM Radio");
                    sub.mkdirs();
                    out = new FileOutputStream(new File(sub, name));
                    uri = null;
                    pub = false;
                }
            }
            if (out == null) return false;
            recUri = uri;
            recViaPublic = pub;
            recName = name;
            recBytes = 0;
            out.write(new byte[44]);           // placeholder header, rewritten on stop
            recOut = out;
            recording = true;
            return true;
        } catch (Throwable t) {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            recOut = null;
            recording = false;
            return false;
        }
    }

    /** stop recording, finalize the WAV header; returns the saved file name or null */
    public synchronized String stopRecording() {
        if (!recording && recOut == null) return null;
        recording = false;
        OutputStream out = recOut;
        recOut = null;
        String name = recName;
        try {
            if (out instanceof FileOutputStream) {
                FileOutputStream fos = (FileOutputStream) out;
                try {
                    fos.getChannel().position(0);
                    fos.write(wavHeader(recBytes));
                } catch (Throwable ignored) { }
            }
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
        }
        if (recViaPublic && recUri != null && recCtx != null) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.IS_PENDING, 0);
                recCtx.getContentResolver().update(recUri, v, null, null);
            } catch (Throwable ignored) { }
        }
        recUri = null;
        recViaPublic = false;
        return name == null || name.isEmpty() ? null : name;
    }

    private static byte[] wavHeader(long dataBytes) {
        byte[] h = new byte[44];
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'});
        b.putInt((int) (36 + dataBytes));
        b.put(new byte[]{'W', 'A', 'V', 'E'});
        b.put(new byte[]{'f', 'm', 't', ' '});
        b.putInt(16);
        b.putShort((short) 1);                 // PCM
        b.putShort((short) 2);                 // stereo
        b.putInt(44100);
        b.putInt(44100 * 2 * 2);               // byte rate
        b.putShort((short) 4);                 // block align
        b.putShort((short) 16);                // bits per sample
        b.put(new byte[]{'d', 'a', 't', 'a'});
        b.putInt((int) dataBytes);
        return h;
    }

    public void resetRds() {
        synchronized (rdsDec) { rdsDec.reset(); }
        synchronized (evPending) { evPending.reset(); rdsPi = -1; }
        rdsPs = "";
        rdsRt = "";
    }

    /**
     * Kernel RDS parser events (enabled with rdson 5 = RDS_ON | RDS_PARSER_ENABLE).
     * Stream format: [type][len][payload]; 1=PI, 2=PS, 3=AF, 4=RT, 5=ECC, 6=RTP, 7=PTY.
     * Records may be split across reads, so leftovers stay buffered.
     */
    private boolean feedRdsHex(String line) {
        String hex = line.substring(6).trim();
        if ((hex.length() & 1) == 1) hex = hex.substring(0, hex.length() - 1);
        if (hex.isEmpty()) return false;
        boolean changed = false;
        synchronized (evPending) {
            try {
                for (int i = 0; i + 1 < hex.length(); i += 2) {
                    evPending.write(Integer.parseInt(hex.substring(i, i + 2), 16));
                }
            } catch (Throwable ignored) {
                return false;
            }
            byte[] b = evPending.toByteArray();
            int i = 0;
            while (b.length - i >= 2) {
                int type = b[i] & 0xFF;
                int len = b[i + 1] & 0xFF;
                if (type < 1 || type > 7 || len > 64) { i++; continue; }
                if (b.length - i - 2 < len) break;
                if (type == 1 && len >= 2) {
                    int pi = (b[i + 2] & 0xFF) | ((b[i + 3] & 0xFF) << 8);
                    if (rdsPi >= 0 && pi != rdsPi) { rdsPs = ""; rdsRt = ""; changed = true; }
                    rdsPi = pi;
                } else if (type == 2 || type == 4) {
                    String txt = cleanRdsText(new String(b, i + 2, len,
                            java.nio.charset.StandardCharsets.ISO_8859_1));
                    if (!txt.isEmpty()) {
                        if (type == 2 && !txt.equals(rdsPs)) { rdsPs = txt; changed = true; }
                        if (type == 4 && !txt.equals(rdsRt)) { rdsRt = txt; changed = true; }
                    }
                }
                i += 2 + len;
            }
            if (i > 0) {
                byte[] rest = java.util.Arrays.copyOfRange(b, i, b.length);
                evPending.reset();
                evPending.write(rest, 0, rest.length);
            }
        }
        return changed;
    }

    private static String cleanRdsText(String s) {
        int end = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r' || c == 0 || c < 0x20 || c == 0x7F) { end = i; break; }
        }
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        int start = 0;
        while (start < end && s.charAt(start) == ' ') start++;
        return s.substring(start, end);
    }

    private void feedRdsBlock(int status, int word) {
        synchronized (rdsDec) {
            rdsDec.feed(status, word);
            if (rdsDec.ps != null && !rdsDec.ps.equals(rdsPs)) rdsPs = rdsDec.ps;
            if (rdsDec.rt != null && !rdsDec.rt.equals(rdsRt)) rdsRt = rdsDec.rt;
            if (rdsDec.cleared) { rdsPs = ""; rdsRt = ""; rdsDec.cleared = false; }
        }
    }

    /** switch between the wired headset and the loudspeaker (re-applies routing if live) */
    public void setOutputDevice(final String dev) {
        final String d = "speaker".equals(dev) ? "speaker" : "headset";
        outputDevice = d;
        if (st.running) {
            new Thread(() -> {
                route(true);
                update("الصوت: " + ("speaker".equals(d) ? "السماعة الخارجية" : "سماعة الأذن"));
            }, "fm-outdev").start();
        }
    }

    public boolean scanning() {
        return st.running && ((scanThread != null && scanThread.isAlive())
                || (scanAllThread != null && scanAllThread.isAlive()));
    }

    private Thread scanThread;

    /** software scan: step through the band and keep the frequency with the most audio energy */
    public void scan(final boolean up) {
        if (!st.running || scanThread != null || scanAllThread != null) return;
        scanAbort = false;
        scanThread = new Thread(() -> {
            try {
                doScan(up);
            } catch (Throwable t) {
                update("فشل البحث: " + t);
            } finally {
                scanThread = null;
                update(null);
            }
        }, "fm-scan");
        scanThread.start();
    }

    /** full-band auto scan used to fill the Stations list (stock behaviour) */
    public void scanAllStations(final ScanAllCallback cb) {
        if (!st.running || scanning()) {
            if (cb != null) cb.onDone(new ArrayList<Double>());
            return;
        }
        scanAllCallback = cb;
        scanAbort = false;
        scanAllThread = new Thread(() -> {
            List<Double> res = new ArrayList<>();
            try {
                res = doScanAll();
            } catch (Throwable t) {
                update("فشل البحث التلقائي: " + t);
            } finally {
                scanAllThread = null;
                ScanAllCallback c = scanAllCallback;
                scanAllCallback = null;
                if (c != null) {
                    final List<Double> r = res;
                    ui.post(() -> c.onDone(r));
                }
                update(null);
            }
        }, "fm-scanall");
        scanAllThread.start();
    }

    private List<Double> doScanAll() throws InterruptedException {
        final double start = st.freq;
        final int total = (int) Math.round((MAX_MHZ - MIN_MHZ) * 10) + 1;
        final int stepIdx = 1;                                        // 0.1 MHz grid
        final int steps = (total + stepIdx - 1) / stepIdx + 1;
        int[] levels = new int[total];
        java.util.Arrays.fill(levels, -1);
        int done = 0;

        mutePlayback(true);
        try {
            for (int idx = 0; idx < total; idx += stepIdx) {
                if (scanAbort || !wanted) { mutePlayback(false); tuneBack(start); resetRds(); return new ArrayList<Double>(); }
                double ff = MIN_MHZ + idx / 10.0;
                step(ff);
                levels[idx] = measure();
                done++;
                update("بحث تلقائي " + (done * 100 / steps) + "% · " + String.format(Locale.US, "%.1f", ff) + " MHz");
            }
        } finally {
            mutePlayback(false);
        }

        // candidate peaks on the 0.1 MHz grid, strongest first
        List<Integer> cand = new ArrayList<>();
        for (int idx = 0; idx < total; idx += stepIdx) {
            int lvl = levels[idx];
            if (lvl < SCAN_MIN_LEVEL) continue;
            int left = idx - stepIdx >= 0 ? levels[idx - stepIdx] : -1;
            int right = idx + stepIdx < total ? levels[idx + stepIdx] : -1;
            if (lvl < left || lvl < right) continue;
            if (lvl == left || lvl == right) continue;   // plateau: keep only the true peak
            cand.add(idx);
        }
        Collections.sort(cand, (a, b) -> Integer.compare(levels[b], levels[a]));

        List<Double> out = new ArrayList<>();
        for (int idx : cand) {
            if (scanAbort || !wanted) break;
            // on a 0.1 MHz grid the peak itself is already the best point
            double centre = MIN_MHZ + idx / 10.0;
            double bestF = centre;
            int bestL = levels[idx];
            for (double off : new double[0]) {
                double ff = Math.round((centre + off) * 10) / 10.0;
                if (ff < MIN_MHZ || ff > MAX_MHZ) continue;
                step(ff);
                int v = measure();
                if (v > bestL) { bestL = v; bestF = ff; }
            }
            if (bestL < SCAN_MIN_LEVEL) continue;
            if (confirm(bestF, bestL)) out.add(bestF);
        }

        tuneBack(start);
        resetRds();
        Collections.sort(out);
        if (!wanted) return new ArrayList<Double>();
        update("بحث تلقائي: وُجدت " + out.size() + " محطة");
        return out;
    }

    /** minimum RMS that can ever count as a station (weak-signal floor) */
    private static final int SCAN_MIN_LEVEL = 850;

    /**
     * Directional scan: walk the band in 0.2 MHz steps from the current frequency,
     * stop at the first frequency whose demodulated audio stands out from the noise
     * floor, then fine tune around it in 0.1 MHz steps.
     *
     * The S610 hardware seek is unusable here: it ignores the RSSI threshold and
     * reports noise as a station, so audio energy is the only reliable metric.
     * The threshold is adaptive because reception depends a lot on the headset
     * cable used as antenna: the noise floor is learned from every step visited.
     */
    private void doScan(boolean up) throws InterruptedException {
        double start = st.freq;
        int total = (int) Math.round((MAX_MHZ - MIN_MHZ) * 10) + 1;   // 0.1 MHz grid
        int startIdx = (int) Math.round((start - MIN_MHZ) * 10);
        final int stepIdx = 1;                                        // 0.1 MHz
        final int steps = total / stepIdx;
        int[] levels = new int[total];
        java.util.Arrays.fill(levels, -1);

        // sweep the whole band, remembering the audio energy at every stop.
        // a single measurement is too unreliable when the signal fades, so the
        // winner is chosen from the complete picture instead of the first hit.
        mutePlayback(true);
        try {
            for (int k = 1; k <= steps; k++) {
                if (scanAbort || !wanted) { mutePlayback(false); tuneBack(start); return; }
                int idx = ((startIdx + (up ? k : -k) * stepIdx) % total + total) % total;
                if (levels[idx] >= 0) continue;
                double ff = MIN_MHZ + idx / 10.0;
                step(ff);
                levels[idx] = measure();
                update("بحث " + (k * 100 / steps) + "% · " + String.format(Locale.US, "%.1f", ff) + " MHz");
            }
        } finally {
            mutePlayback(false);
        }

        // pick the strongest peak that is clearly narrower than its surroundings
        double found = Double.NaN;
        int bestLevel = 0;
        for (int pass = 0; pass < 2 && Double.isNaN(found); pass++) {
            int bestIdx = -1;
            for (int i = 0; i < total; i++) {
                if (levels[i] < SCAN_MIN_LEVEL) continue;
                int left = levels[((i - stepIdx) % total + total) % total];
                int right = levels[(i + stepIdx) % total];
                int edge = Math.max(left, right);
                if (edge >= 0 && levels[i] < edge * 1.2) continue;
                if (levels[i] > bestLevel) { bestLevel = levels[i]; bestIdx = i; }
            }
            if (bestIdx < 0) break;
            // confirm it survived the trip back (a fading spike does not)
            double ff = MIN_MHZ + bestIdx / 10.0;
            if (confirm(ff, bestLevel)) found = ff;
            else levels[bestIdx] = -1;                       // try the runner-up
        }

        if (Double.isNaN(found)) {
            tuneBack(start);
            update("مفيش محطة واضحة");
            return;
        }
        send("tune " + String.format(Locale.US, "%.1f", found));
        synchronized (st) { st.freq = found; st.busy = false; }
        update("محطة: " + String.format(Locale.US, "%.1f", found) + " MHz");
    }

    private void mutePlayback(boolean mute) {
        AudioTrack t = trk;
        if (t != null) {
            try { t.setVolume(mute ? 0f : 1f); } catch (Throwable ignored) { }
        }
    }

    private static int median(java.util.List<Integer> v) {
        if (v.isEmpty()) return 0;
        java.util.ArrayList<Integer> c = new java.util.ArrayList<>(v);
        java.util.Collections.sort(c);
        return c.get(c.size() / 2);
    }

    private void rawTune(double f) {
        send("tune " + String.format(Locale.US, "%.1f", f));
    }

    private void tuneBack(double f) {
        send("tune " + String.format(Locale.US, "%.1f", f));
        synchronized (st) { st.freq = f; st.busy = false; }
        update(null);
    }

    private void step(double ff) {
        send("tune " + String.format(Locale.US, "%.1f", ff));
        synchronized (st) { st.freq = ff; st.busy = true; }
        update("بحث… " + String.format(Locale.US, "%.1f", ff) + " MHz");
    }

    /**
     * Median RMS of the demodulated audio after the tuner has switched: the first
     * ~160 ms are dropped because the capture pipeline still delivers the tail of
     * the previous station.  Median (not max) ignores single spikes.
     */
    private int measure() throws InterruptedException {
        Thread.sleep(550);
        Thread.sleep(150);
        java.util.ArrayList<Integer> v = new java.util.ArrayList<>();
        long end = System.currentTimeMillis() + 320;
        do {
            int x;
            synchronized (st) { x = st.rms; }
            if (x > 0) v.add(x);
            Thread.sleep(40);
        } while (System.currentTimeMillis() < end);
        return median(v);
    }

    /** retune away and back so the audio pipeline flushes, then look again */
    private boolean confirm(double ff, int lvl) throws InterruptedException {
        if (scanAbort || !wanted) return false;
        double away = ff - 0.3 < MIN_MHZ ? ff + 0.3 : ff - 0.3;
        rawTune(away);
        Thread.sleep(300);
        rawTune(ff);
        int v = measure();
        return v >= SCAN_MIN_LEVEL && v >= lvl * 8 / 10;
    }

    // ---------------------------------------------------------------- start

    private void startBlocking() {
        try {
            if (!hasRoot()) { fail("محتاج صلاحية root (Magisk)"); return; }
            android.util.Log.i("FmRadio", "bin dir = " + binDir());

            FileNames fn = new FileNames(binDir());

            // 0. clean slate: a previous session may have died without cleanup
            update("تهيئة…");
            suBlocking("sh " + fn.stop, 20000);

            // 1. HAL FM_ON, then the tuner daemon (script exec's fmctl, so the
            //    daemon owns our stdin/stdout pipes)
            update("تشغيل مسار الصوت…");
            Process p = new ProcessBuilder("su", "-c", "sh " + fn.on)
                    .redirectErrorStream(true).start();
            daemon = p;
            daemonIn = new BufferedWriter(new OutputStreamWriter(p.getOutputStream()));
            final BufferedReader out = new BufferedReader(new InputStreamReader(p.getInputStream()));
            Thread rd = new Thread(() -> {
                try {
                    String line;
                    while ((line = out.readLine()) != null) handleDaemonLine(line);
                } catch (Throwable ignored) { }
            }, "fm-daemon");
            rd.setDaemon(true);
            rd.start();

            Thread.sleep(350);
            long until = System.currentTimeMillis() + 5000;
            while (!daemonReady && System.currentTimeMillis() < until) Thread.sleep(100);
            if (!daemonReady) {
                fail("الـtuner مفتوحش — اتأكد إن التطبيق واخد root");
                return;
            }
            send("vol 15");
            // IMPORTANT: V4L2_CID_AUDIO_MUTE must be 1.  With 0 the S610 mutes the
            // digital (SPDY) output and the capture stream returns pure zeros.
            send("mute 1");
            send("rdson 5");
            resetRds();
            send("tune " + String.format(Locale.US, "%.1f", st.freq));
            Thread.sleep(500);

            // 3. route the chip output into the ABOX capture path
            update("توجيه المسار…");
            route(true);

            // 4. start the audio pipeline
            update("فتح مسار الالتقاط…");
            if (!openAudio()) { fail("فشل فتح مسار الصوت"); return; }

            // 4b. the HAL skips playback routing while FM is on, so re-assert the
            //     full fm_radio-headset/speaker route now that the streams exist.
            route(true);
            Thread.sleep(120);

            synchronized (st) { st.running = true; st.busy = false; }
            update("شغّال");
            startPolling();
        } catch (Throwable t) {
            fail("خطأ: " + t);
        }
    }

    private void fail(String m) {
        synchronized (st) { st.running = false; st.busy = false; st.capturing = false; }
        update(m);
        closeAudio();
        killDaemon();
        try {
            suBlocking("sh " + new FileNames(binDir()).stop, 20000);
        } catch (Throwable ignored) { }
    }

    private static final class FileNames {
        final String dir, fmctl, dex, on, stop, routeOn, routeOff;
        FileNames(String d) {
            dir = d;
            fmctl = d + "/fmctl";
            dex = d + "/fm.dex";
            on = d + "/fm_on.sh";
            stop = d + "/fm_stop.sh";
            routeOn = d + "/fm_route_on.sh";
            routeOff = d + "/fm_route_off.sh";
        }
    }

    private void route(boolean on) {
        if (!hasRoot()) return;
        FileNames fn = new FileNames(binDir());
        String cmd = on ? ("sh " + fn.routeOn + " " + outputDevice) : ("sh " + fn.routeOff);
        try {
            suBlocking(cmd, 15000);
        } catch (Throwable ignored) { }
        // fm_route_on.sh always starts from the stock 130; re-apply the level
        // chosen on the DAC slider afterwards.
        if (on) applyDac();
    }

    private void stopBlocking() {
        wanted = false;
        if (recording) {
            String savedName = stopRecording();
            if (savedName != null && recCtx != null) {
                final String n = savedName;
                ui.post(() -> android.widget.Toast.makeText(recCtx,
                        "تم حفظ التسجيل: " + n, android.widget.Toast.LENGTH_LONG).show());
            }
        }
        resetRds();
        closeAudio();
        send("off");
        send("quit");
        try { if (daemonIn != null) daemonIn.close(); } catch (Throwable ignored) { }
        try { if (daemon != null) daemon.waitFor(2, TimeUnit.SECONDS); } catch (Throwable ignored) { }
        killDaemon();
        route(false);
        FileNames fn = new FileNames(binDir());
        suBlocking("sh " + fn.stop, 20000);
        synchronized (st) {
            st.running = false; st.busy = false; st.capturing = false;
            st.rms = 0; st.peak = 0; st.level = 0; st.rssi = -1; st.snr = -1;
        }
        update("متوقف");
    }

    private void killDaemon() {
        try {
            suBlocking("killall fmctl 2>/dev/null", 6000);
        } catch (Throwable ignored) { }
        daemon = null;
        daemonIn = null;
    }

    // ---------------------------------------------------------------- audio

    private boolean openAudio() {
        closeAudio();
        int min = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(min, 7056) * 2;
        AudioRecord r = null;
        for (int i = 0; i < 25; i++) {
            try {
                r = new AudioRecord(1998, 44100, AudioFormat.CHANNEL_IN_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT, buf);
                if (r.getState() == AudioRecord.STATE_INITIALIZED) break;
                r.release();
            } catch (Throwable ignored) { }
            r = null;
            try { Thread.sleep(60); } catch (InterruptedException ignored) { }
        }
        if (r == null) return false;
        rec = r;

        int trkBuf = Math.max(min, 8192);
        AudioTrack t;
        try {
            t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(44100)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(trkBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
        } catch (Throwable e) {
            rec.release();
            rec = null;
            return false;
        }
        trk = t;
        r.startRecording();
        t.play();
        synchronized (st) { st.capturing = true; }

        audioThread = new Thread(this::audioLoop, "fm-audio");
        audioThread.start();
        return true;
    }

    /**
     * Raw demodulated audio in, same audio out with an automatic level boost.
     * This is a pure gain stage: no filtering, no EQ, no noise reduction, the
     * spectrum is untouched.  Strong stations get ~0 dB of boost, weak ones are
     * lifted until the peak sits just under full scale - exactly what every
     * other FM radio does (AGC).
     */
    private void audioLoop() {
        final short[] in = new short[2048];      // 1024 stereo frames
        final short[] out = new short[2048];
        final byte[] recBuf = new byte[4096];
        long nextStat = 0, nextUi = 0;
        int peakAcc = 0, outPeak = 0;
        long sumAcc = 0;
        int nAcc = 0;
        float gain = 1f;                         // target linear gain
        float ramp = 1f;                         // gain actually in use

        while (wanted && rec != null && trk != null) {
            int n;
            try {
                n = rec.read(in, 0, in.length);
            } catch (Throwable e) {
                break;
            }
            if (n <= 0) continue;
            if (n < 2) continue;

            int boost, blockPeak = 0;
            synchronized (st) { boost = st.gain; }
            float maxGain = 1f + boost * 0.5f;   // 0 = off, 15 = 8.5x (+18.6 dB)

            for (int i = 0; i < n; i++) {
                short v = in[i];
                int av = v < 0 ? -v : v;
                if (av > blockPeak) blockPeak = av;
                if (av > peakAcc) peakAcc = av;
                sumAcc += (long) v * v;
                nAcc++;
            }

            float desired = gain;
            if (blockPeak >= 200) {                       // ignore near-silence
                desired = 28000f / blockPeak;
                if (desired < 1f) desired = 1f;
                if (desired > maxGain) desired = maxGain;
            }
            if (desired < gain) gain = desired;           // fast attack (no clipping)
            else gain = Math.min(desired, gain * 1.03f);  // slow release (~8 dB/s)

            float g = ramp;
            float dg = (gain - g) / n;                    // ramp inside the block
            for (int i = 0; i < n; i++) {
                int s = (int) (in[i] * g);
                if (s > 32767) s = 32767;
                else if (s < -32768) s = -32768;
                out[i] = (short) s;
                int av = s < 0 ? -s : s;
                if (av > outPeak) outPeak = av;
                g += dg;
            }
            ramp = gain;

            int off = 0;
            while (off < n) {
                int w;
                try {
                    w = trk.write(out, off, n - off);
                } catch (Throwable e) {
                    w = -1;
                }
                if (w <= 0) break;
                off += w;
            }

            if (recording) {
                OutputStream ro = recOut;
                if (ro != null) {
                    try {
                        for (int i = 0; i < n; i++) {
                            int v = out[i];
                            recBuf[i * 2] = (byte) v;
                            recBuf[i * 2 + 1] = (byte) (v >> 8);
                        }
                        ro.write(recBuf, 0, n * 2);
                        recBytes += n * 2;
                    } catch (Throwable e) {
                        recording = false;
                    }
                }
            }

            long now = System.currentTimeMillis();
            if (now >= nextStat) {
                nextStat = now + 120;          // fine grained: used by the scanner
                int peak = peakAcc;
                int oPeak = outPeak;
                int rms = nAcc > 0 ? (int) Math.sqrt((double) sumAcc / nAcc) : 0;
                int pct = Math.min(100, rms * 100 / 9000);
                float db = (float) (20.0 * Math.log10(Math.max(ramp, 0.001f)));
                synchronized (st) {
                    st.rms = rms;
                    st.peak = peak;
                    st.level = pct;
                    st.boostDb = db;
                    if (st.running) st.capturing = true;
                }
                peakAcc = 0;
                outPeak = 0;
                sumAcc = 0;
                nAcc = 0;
                if (now >= nextUi) {
                    nextUi = now + 400;        // UI / log refresh
                    android.util.Log.i("FmRadio", "audio rms=" + rms + " peak=" + peak
                            + " pct=" + pct + " boost=" + String.format(Locale.US, "%.1f", db)
                            + "dB out=" + oPeak);
                    update(null);
                }
            }
        }
    }

    private void closeAudio() {
        AudioRecord r = rec;
        AudioTrack t = trk;
        rec = null;
        trk = null;
        Thread th = audioThread;
        audioThread = null;
        if (th != null) {
            try { th.join(700); } catch (InterruptedException ignored) { }
        }
        try { if (r != null) { r.stop(); r.release(); } } catch (Throwable ignored) { }
        try { if (t != null) { t.stop(); t.release(); } } catch (Throwable ignored) { }
        synchronized (st) { st.capturing = false; st.rms = 0; st.level = 0; }
    }

    // --------------------------------------------------------------- daemon

    private void send(String cmd) {
        BufferedWriter w = daemonIn;
        if (w == null) return;
        try {
            w.write(cmd);
            w.write('\n');
            w.flush();
        } catch (Throwable ignored) { }
    }

    private void handleDaemonLine(String line) {
        if (line.startsWith("RDSHEX")) {
            if (feedRdsHex(line)) update(null);
            return;
        }
        if (line.startsWith("RDS")) {
            int fed = 0;
            for (String tok : line.trim().split("\\s+")) {
                if (tok.length() != 5) continue;
                try {
                    int status = tok.charAt(0) & 0xFF;
                    int msb = Integer.parseInt(tok.substring(1, 3), 16);
                    int lsb = Integer.parseInt(tok.substring(3, 5), 16);
                    feedRdsBlock(status, (msb << 8) | lsb);
                    fed++;
                } catch (Throwable ignored) { }
            }
            if (fed > 0) update(null);
            return;
        }
        android.util.Log.i("FmRadio", "daemon: " + line);
        boolean ready = line.startsWith("READY");
        if (ready) daemonReady = true;
        if (line.startsWith("STATUS")) line = line.substring(6);
        boolean dirty = false;
        for (String tok : line.trim().split("\\s+")) {
            int eq = tok.indexOf('=');
            if (eq <= 0) continue;
            String k = tok.substring(0, eq), v = tok.substring(eq + 1);
            try {
                switch (k) {
                    case "freq": {
                        if (ready) break;                 // READY reports the boot default 87.5
                        double f = Double.parseDouble(v);
                        if (f >= MIN_MHZ && f <= MAX_MHZ) { synchronized (st) { st.freq = f; } dirty = true; }
                        break;
                    }
                    case "rssi": synchronized (st) { st.rssi = Integer.parseInt(v); } dirty = true; break;
                    case "snr": synchronized (st) { st.snr = Integer.parseInt(v); } dirty = true; break;
                    case "subchans": synchronized (st) { st.subchans = Integer.decode(v); } dirty = true; break;
                    default: break;
                }
            } catch (Throwable ignored) { }
        }
        if (dirty && !scanning()) update(null);
    }

    private void startPolling() {
        if (pollingStarted) return;
        pollingStarted = true;
        poller.scheduleWithFixedDelay(() -> {
            if (st.running) {
                send("get");
                if (!scanning()) send("rdshex 900");
            }
        }, 1, 2, TimeUnit.SECONDS);
    }

    // ---------------------------------------------------------------- RDS

    /**
     * Defensive RDS group decoder for the S610 raw blocks.
     *
     * The driver hands us 3-byte records {lsb, msb, status}; the block type is
     * the low 3 bits of the status byte (A=0 B=1 C=2 D=3, C' aliases to C).
     * Words are (msb<<8)|lsb.  Group type is (B>>11)&0x1F (0A=0, 0B=1, 2A=4,
     * 2B=5).  PS (group 0) comes from D blocks, RT (group 2) from C/D blocks
     * (2A) or D blocks only (2B).  Text is only published once repeated cycles
     * agree (majority over the last three cycles), mirroring the kernel parser,
     * so a noisy capture shows nothing instead of garbage.
     */
    private static final class RdsDecoder {
        String ps = "";
        String rt = "";
        boolean cleared;

        private int expected = -1;          // next block type 0..3, -1 = unsynced
        private int grp = -1;

        private int piPrev = -1;
        private int piCode = -1;

        // PS state: current cycle + history of completed cycles
        private final char[][] psHist = new char[3][8];
        private final boolean[][] psHistGot = new boolean[3][8];
        private int psHistNext;
        private int psHistFilled;
        private final char[] psCur = new char[8];
        private final boolean[] psGot = new boolean[4];
        private int psSeg = -1;

        // RT state
        private static final int MAX_RT = 64;
        private final char[][] rtHist = new char[3][MAX_RT];
        private final boolean[][] rtHistGot = new boolean[3][MAX_RT];
        private final int[] rtHistLen = new int[3];
        private int rtHistNext;
        private int rtHistFilled;
        private final char[] rtCur = new char[MAX_RT];
        private final boolean[] rtGot = new boolean[MAX_RT];
        private int rtLen;
        private int rtSeg = -1;
        private int rtToggle = -1;
        private boolean rtStarted;

        void reset() {
            expected = -1;
            grp = -1;
            piPrev = -1;
            piCode = -1;
            psSeg = -1;
            java.util.Arrays.fill(psGot, false);
            psHistNext = 0;
            psHistFilled = 0;
            rtSeg = -1;
            rtToggle = -1;
            rtStarted = false;
            rtLen = 0;
            java.util.Arrays.fill(rtGot, false);
            rtHistNext = 0;
            rtHistFilled = 0;
            cleared = true;
        }

        void feed(int status, int word) {
            int raw = status & 0x07;
            if (raw > 4) { expected = -1; return; }        // 5,6,7 invalid
            int blk = raw == 4 ? 2 : raw;                    // C' -> C
            if (expected < 0) {
                if (blk == 0) { expected = 1; onA(word); }
                return;
            }
            if (blk != expected) {
                if (blk == 0) { expected = 1; onA(word); } else expected = -1;
                return;
            }
            expected = blk == 3 ? 0 : blk + 1;
            switch (blk) {
                case 0: onA(word); break;
                case 1: onB(word); break;
                case 2: onC(word); break;
                case 3: onD(word); break;
                default: break;
            }
        }

        private void onA(int word) {
            if (word == piPrev) {
                if (piCode >= 0 && word != piCode) {
                    // a new PI locked twice: previous PS/RT belong to another station
                    ps = "";
                    rt = "";
                    cleared = true;
                    psSeg = -1;
                    java.util.Arrays.fill(psGot, false);
                    psHistFilled = 0;
                    psHistNext = 0;
                    rtSeg = -1;
                    rtToggle = -1;
                    rtStarted = false;
                    rtLen = 0;
                    java.util.Arrays.fill(rtGot, false);
                    rtHistFilled = 0;
                    rtHistNext = 0;
                }
                piCode = word;
            }
            piPrev = word;
        }

        private void onB(int word) {
            grp = (word >> 11) & 0x1F;
            if (grp == 0 || grp == 1) {                      // 0A / 0B -> PS
                int seg = word & 0x03;
                if (seg == 0 && psSeg >= 0) finishPsCycle();
                if (seg == 0 && psSeg == -1) { /* first cycle */ }
                psSeg = seg;
            } else if (grp == 4 || grp == 5) {               // 2A / 2B -> RT
                int seg = word & 0x0F;
                int toggle = grp == 4 ? (word >> 4) & 0x01 : -1;
                boolean newCycle = rtStarted && (seg == 0 && rtSeg != 0
                        || (toggle >= 0 && rtToggle >= 0 && toggle != rtToggle));
                if (newCycle) finishRtCycle();
                rtSeg = seg;
                if (toggle >= 0) rtToggle = toggle;
                rtStarted = true;
            }
        }

        private void onC(int word) {
            if (grp == 4 && rtSeg >= 0) {                    // 2A: RT chars 0,1 of segment
                putRt(rtSeg * 4, (char) ((word >> 8) & 0xFF));
                putRt(rtSeg * 4 + 1, (char) (word & 0xFF));
            }
            // 0A: AF; 0B/2B: PI; others: ignored
        }

        private void onD(int word) {
            if ((grp == 0 || grp == 1) && psSeg >= 0) {      // PS
                psCur[psSeg * 2] = (char) ((word >> 8) & 0xFF);
                psCur[psSeg * 2 + 1] = (char) (word & 0xFF);
                psGot[psSeg] = true;
            } else if (grp == 4 && rtSeg >= 0) {             // 2A: RT chars 2,3
                putRt(rtSeg * 4 + 2, (char) ((word >> 8) & 0xFF));
                putRt(rtSeg * 4 + 3, (char) (word & 0xFF));
            } else if (grp == 5 && rtSeg >= 0) {             // 2B: RT in D only
                putRt(rtSeg * 2, (char) ((word >> 8) & 0xFF));
                putRt(rtSeg * 2 + 1, (char) (word & 0xFF));
            }
        }

        private void putRt(int pos, char c) {
            if (pos < 0 || pos >= MAX_RT) return;
            rtCur[pos] = c;
            rtGot[pos] = true;
            if (pos + 1 > rtLen) rtLen = pos + 1;
        }

        private void finishPsCycle() {
            if (!(psGot[0] && psGot[1] && psGot[2] && psGot[3])) {
                java.util.Arrays.fill(psGot, false);
                return;
            }
            int slot = psHistNext % 3;
            System.arraycopy(psCur, 0, psHist[slot], 0, 8);
            java.util.Arrays.fill(psHistGot[slot], true);
            psHistNext++;
            if (psHistFilled < 3) psHistFilled++;
            java.util.Arrays.fill(psGot, false);
            publishPs();
        }

        private void publishPs() {
            if (psHistFilled < 2) return;
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                char best = 0;
                int bestN = 0;
                boolean tie = false;
                for (int s = 0; s < psHistFilled; s++) {
                    int slot = (psHistNext - 1 - s) % 3;
                    if (slot < 0) slot += 3;
                    char c = psHist[slot][i];
                    int n = 0;
                    for (int s2 = 0; s2 < psHistFilled; s2++) {
                        int slot2 = (psHistNext - 1 - s2) % 3;
                        if (slot2 < 0) slot2 += 3;
                        if (psHist[slot2][i] == c) n++;
                    }
                    if (n > bestN) { bestN = n; best = c; tie = false; }
                    else if (n == bestN && c != best) tie = true;
                    break;
                }
                if (tie || bestN < 2 || !printable(best)) return;
                sb.append(best);
            }
            String out = trimEndSpaces(sb.toString());
            if (!out.isEmpty()) ps = out;
        }

        private void finishRtCycle() {
            if (rtLen <= 0) return;
            int slot = rtHistNext % 3;
            System.arraycopy(rtCur, 0, rtHist[slot], 0, MAX_RT);
            System.arraycopy(rtGot, 0, rtHistGot[slot], 0, MAX_RT);
            rtHistLen[slot] = rtLen;
            rtHistNext++;
            if (rtHistFilled < 3) rtHistFilled++;
            java.util.Arrays.fill(rtCur, (char) 0);
            java.util.Arrays.fill(rtGot, false);
            rtLen = 0;
            publishRt();
        }

        private void publishRt() {
            if (rtHistFilled < 1) return;
            int latest = (rtHistNext - 1) % 3;
            if (latest < 0) latest += 3;
            int len = rtHistLen[latest];
            if (len <= 0) return;
            StringBuilder sb = new StringBuilder(len);
            int bad = 0;
            for (int i = 0; i < len; i++) {
                char best = 0;
                int bestN = 0;
                for (int s = 0; s < rtHistFilled; s++) {
                    int slot = (rtHistNext - 1 - s) % 3;
                    if (slot < 0) slot += 3;
                    if (!rtHistGot[slot][i] || i >= rtHistLen[slot]) continue;
                    char c = rtHist[slot][i];
                    int n = 0;
                    for (int s2 = 0; s2 < rtHistFilled; s2++) {
                        int slot2 = (rtHistNext - 1 - s2) % 3;
                        if (slot2 < 0) slot2 += 3;
                        if (rtHistGot[slot2][i] && i < rtHistLen[slot2] && rtHist[slot2][i] == c) n++;
                    }
                    if (n > bestN) { bestN = n; best = c; }
                }
                if (rtHistFilled >= 2 && bestN < 2) {
                    // disagreement: fall back to the latest cycle's character
                    best = rtHistGot[latest][i] ? rtHist[latest][i] : ' ';
                }
                if (!printable(best) && best != '\r' && best != 0) bad++;
                sb.append(best);
            }
            if (bad > len / 3) return;
            String out = sb.toString();
            int cut = out.indexOf('\r');
            if (cut >= 0) out = out.substring(0, cut);
            int nul = out.indexOf(0);
            if (nul >= 0) out = out.substring(0, nul);
            out = trimEndSpaces(out);
            if (!out.isEmpty()) rt = out;
        }

        private static boolean printable(char c) { return c >= 0x20 && c != 0x7F; }

        private static String trimEndSpaces(String s) {
            int end = s.length();
            while (end > 0 && s.charAt(end - 1) == ' ') end--;
            return s.substring(0, end);
        }
    }

    // ---------------------------------------------------------------- utils

    private static double clamp(double f) {
        if (f < MIN_MHZ) return MIN_MHZ;
        if (f > MAX_MHZ) return MAX_MHZ;
        return Math.round(f * 10) / 10.0;
    }

    private static String suBlocking(String cmd, long ms) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null) {
                if (sb.length() < 400) sb.append(l).append('\n');
            }
            p.waitFor(ms, TimeUnit.MILLISECONDS);
            android.util.Log.i("FmRadio", "su: " + cmd + " -> " + sb.toString().replace('\n', '|'));
            return sb.toString();
        } catch (Throwable t) {
            android.util.Log.w("FmRadio", "su failed: " + cmd, t);
            return "EXC " + t;
        }
    }
}
