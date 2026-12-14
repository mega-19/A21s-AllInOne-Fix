package com.a21s.fmtest;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.util.Log;
import java.io.File;
import java.io.FileWriter;

public class MainActivity extends Activity {
    static final String TAG = "FMTest";
    final StringBuilder sb = new StringBuilder();
    volatile boolean ran = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 1);
        } else {
            start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        start();
    }

    void start() {
        if (ran) return;
        ran = true;
        new Thread(this::run).start();
    }

    void log(String s) {
        Log.i(TAG, s);
        sb.append(s).append("\n");
    }

    void save() {
        try {
            File d = getExternalFilesDir(null);
            File f = new File(d, "result.txt");
            FileWriter w = new FileWriter(f);
            w.write(sb.toString());
            w.close();
            log("saved " + f);
        } catch (Throwable t) {
            log("save err " + t);
        }
    }

    void run() {
        try {
            try {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                java.lang.reflect.Method m = AudioManager.class.getDeclaredMethod("setParameters", String.class);
                m.setAccessible(true);
                log("setParameters(fm_radio=on) -> " + m.invoke(am, "fm_radio=on"));
                log("getParameters(fm_radio) -> " + m.invoke(am, "fm_radio"));
            } catch (Throwable t) {
                log("params access failed: " + t);
            }
            int[] srcs = {1998, 1};
            int[] rates = {48000, 40000};
            for (int src : srcs) {
                for (int rate : rates) {
                    recordTest(src, rate);
                }
            }
        } catch (Throwable t) {
            log("fatal " + Log.getStackTraceString(t));
        }
        save();
    }

    void recordTest(int src, int rate) {
        int ch = AudioFormat.CHANNEL_IN_STEREO;
        int fmt = AudioFormat.ENCODING_PCM_16BIT;
        int min = AudioRecord.getMinBufferSize(rate, ch, fmt);
        int buf = min > 0 ? min * 4 : 65536;
        AudioRecord r = null;
        try {
            r = new AudioRecord(src, rate, ch, fmt, buf);
            log("src=" + src + " rate=" + rate + " state=" + r.getState() + " min=" + min);
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                r.release();
                return;
            }
            r.startRecording();
            short[] data = new short[rate];
            int total = 0, peak = 0;
            long nz = 0;
            long t0 = System.currentTimeMillis();
            while (System.currentTimeMillis() - t0 < 1500) {
                int n = r.read(data, 0, data.length);
                if (n < 0) {
                    log("  read err " + n);
                    break;
                }
                total += n;
                for (int i = 0; i < n; i++) {
                    int v = Math.abs(data[i]);
                    if (v > peak) peak = v;
                    if (v != 0) nz++;
                }
            }
            long el = System.currentTimeMillis() - t0;
            try { r.stop(); } catch (Throwable ignored) {}
            log("  frames=" + total + " peak=" + peak + " nz=" + nz + " ms=" + el);
            if (total > 0 && peak > 50) {
                playBuf(data, total, rate);
            }
        } catch (Throwable t) {
            log("  ex " + Log.getStackTraceString(t));
        } finally {
            if (r != null) try { r.release(); } catch (Throwable ignored) {}
        }
    }

    void playBuf(short[] data, int n, int rate) {
        AudioTrack t = null;
        try {
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16384), AudioTrack.MODE_STREAM);
            t.play();
            t.write(data, 0, n);
            Thread.sleep(300);
            t.stop();
            log("  playback done");
        } catch (Throwable e) {
            log("  play ex " + e);
        } finally {
            if (t != null) try { t.release(); } catch (Throwable ignored) {}
        }
    }
}
