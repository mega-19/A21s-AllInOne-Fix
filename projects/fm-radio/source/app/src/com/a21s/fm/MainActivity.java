package com.a21s.fm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.widget.ImageView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements Fm.Listener {

    private static final String PREFS = "fm";
    private static final String KEY_FAVS = "favs";
    private static final String KEY_ALL = "all_stations";

    private TextView freqView, statusView, rdsView, rdsRtView, infoView, gainLabel, dacLabel;
    private TextView tabFav, tabAll, stationHint, badgeStereo;
    private View tabFavLine, tabAllLine;
    private LinearLayout stationList;
    private ProgressBar meter;
    private SeekBar seek, dacSeek;
    private Button powerBtn, outputBtn, btnAudio, btnRecList;

    private final BroadcastReceiver closeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { closeApp(false); }
    };
    private View audioPanel;
    private ScrollView scrollView;
    private ImageButton favBtn, btnSleep, btnPowerTop, btnRecord;
    private AudioManager am;
    private boolean userSeeking;
    private boolean showFavs = true;
    private int powerIconState = -1;
    private boolean recIconOn;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Handler dacHandler = new Handler(Looper.getMainLooper());
    private Runnable sleepRunnable;
    private int sleepMinutes = 0;

    private final Runnable dacApply = () -> {
        int v = dacSeek.getProgress();
        Fm.get().setDacGain(v);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("dac", v).apply();
        renderDac();
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        am = getSystemService(AudioManager.class);

        freqView = findViewById(R.id.freq);
        statusView = findViewById(R.id.status);
        rdsView = findViewById(R.id.rds);
        rdsRtView = findViewById(R.id.rdsRt);
        infoView = findViewById(R.id.info);
        meter = findViewById(R.id.meter);
        seek = findViewById(R.id.seek);
        powerBtn = findViewById(R.id.power);
        outputBtn = findViewById(R.id.output);
        gainLabel = findViewById(R.id.gainLabel);
        dacSeek = findViewById(R.id.dacSeek);
        dacLabel = findViewById(R.id.dacLabel);
        tabFav = findViewById(R.id.tabFav);
        tabAll = findViewById(R.id.tabAll);
        tabFavLine = findViewById(R.id.tabFavLine);
        tabAllLine = findViewById(R.id.tabAllLine);
        stationList = findViewById(R.id.stationList);
        stationHint = findViewById(R.id.stationHint);
        favBtn = findViewById(R.id.favBtn);
        badgeStereo = findViewById(R.id.badgeStereo);
        btnSleep = findViewById(R.id.btnSleep);
        btnPowerTop = findViewById(R.id.btnPowerTop);
        btnRecord = findViewById(R.id.btnRecord);
        Fm.get().setRecordContext(this);
        btnRecord.setOnClickListener(v -> toggleRecord());
        btnRecList = findViewById(R.id.btnRecList);
        btnRecList.setOnClickListener(v -> showRecordingsDialog());
        try {
            registerReceiver(closeReceiver, new IntentFilter(FmService.ACTION_CLOSE),
                    Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable ignored) { }
        btnAudio = findViewById(R.id.btnAudio);
        audioPanel = findViewById(R.id.audioPanel);
        scrollView = findViewById(R.id.scroll);
        boolean audioOpen = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("audio_open", false);
        audioPanel.setVisibility(audioOpen ? View.VISIBLE : View.GONE);
        btnAudio.setOnClickListener(v -> {
            boolean show = audioPanel.getVisibility() != View.VISIBLE;
            audioPanel.setVisibility(show ? View.VISIBLE : View.GONE);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("audio_open", show).apply();
            if (show) scrollView.post(() -> scrollView.smoothScrollTo(0, Math.max(0, audioPanel.getTop() - dp(8))));
        });

        Fm.get().setOutputDevice("headset");
        renderOutput();

        int gain = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("gain", 15);
        gain = clamp(gain, 0, 15);
        Fm.get().setGain(gain);
        renderGain();

        findViewById(R.id.gainUp).setOnClickListener(v -> {
            int g = Math.min(15, Fm.get().snapshot().gain + 1);
            Fm.get().setGain(g);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("gain", g).apply();
            renderGain();
        });
        findViewById(R.id.gainDown).setOnClickListener(v -> {
            int g = Math.max(0, Fm.get().snapshot().gain - 1);
            Fm.get().setGain(g);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("gain", g).apply();
            renderGain();
        });

        int dac = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("dac", 130);
        dac = clamp(dac, 0, 234);
        Fm.get().setDacGain(dac);
        dacSeek.setProgress(dac);
        renderDac();
        dacSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                dacLabel.setText(dacText(p));
                dacHandler.removeCallbacks(dacApply);
                dacHandler.postDelayed(dacApply, 250);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { dacHandler.removeCallbacks(dacApply); }
            @Override public void onStopTrackingTouch(SeekBar sb) { dacHandler.removeCallbacks(dacApply); dacApply.run(); }
        });

        outputBtn.setOnClickListener(v -> {
            boolean speaker = "speaker".equals(Fm.get().outputDevice());
            String next = speaker ? "headset" : "speaker";
            Fm.get().setOutputDevice(next);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("out", next).apply();
            renderOutput();
        });

        seek.setMax((int) Math.round((Fm.MAX_MHZ - Fm.MIN_MHZ) * 10));
        findViewById(R.id.next).setOnClickListener(v -> {
            if (Fm.get().scanning()) Fm.get().cancelScan(); else Fm.get().scan(true);
        });
        findViewById(R.id.prev).setOnClickListener(v -> {
            if (Fm.get().scanning()) Fm.get().cancelScan(); else Fm.get().scan(false);
        });

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { userSeeking = true; showFreq(Fm.MIN_MHZ + p / 10.0); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                Fm.get().tune(Fm.MIN_MHZ + sb.getProgress() / 10.0);
            }
        });

        powerBtn.setOnClickListener(v -> togglePower());
        btnPowerTop.setOnClickListener(v -> closeApp(true));

        favBtn.setOnClickListener(v -> toggleFavorite());
        findViewById(R.id.freqBox).setOnClickListener(v -> showManualFreqDialog());
        btnSleep.setOnClickListener(v -> showSleepDialog());
        tabFav.setOnClickListener(v -> { showFavs = true; renderTabs(); renderStations(); });
        tabAll.setOnClickListener(v -> { showFavs = false; renderTabs(); renderStations(); });

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        double extra = getIntent().getDoubleExtra("freq", 0);
        double saved = getSharedPreferences(PREFS, MODE_PRIVATE).getFloat("freq", 104.0f);
        if (extra > 0) Fm.get().preset(extra);
        else Fm.get().preset(saved);
        double f = Fm.get().snapshot().freq;
        seek.setProgress((int) Math.round((f - Fm.MIN_MHZ) * 10));
        freqView.setText(fmtNum(f));

        renderTabs();
        renderStations();
        renderFavIcon();
        Fm.get().addListener(this);
        render(Fm.get().snapshot());
    }

    /** close the app completely: finalize any recording, stop radio + service, finish UI */
    private void closeApp(boolean stopServiceToo) {
        try {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putFloat("freq", (float) Fm.get().snapshot().freq).apply();
        } catch (Throwable ignored) { }
        if (Fm.get().isRecording()) {
            String name = Fm.get().stopRecording();
            if (name != null) Toast.makeText(this, "تم حفظ التسجيل: " + name, Toast.LENGTH_LONG).show();
        }
        cancelSleepSilent();
        Fm.get().stop();
        if (stopServiceToo) FmService.stop(this);
        finish();
    }

    private void cancelSleepSilent() {
        if (sleepRunnable != null) ui.removeCallbacks(sleepRunnable);
        sleepRunnable = null;
        sleepMinutes = 0;
    }

    private void toggleRecord() {
        if (Fm.get().isRecording()) {
            String name = Fm.get().stopRecording();
            renderRecordIcon();
            Toast.makeText(this, name != null ? "تم حفظ التسجيل: " + name
                    : "وقف التسجيل", Toast.LENGTH_LONG).show();
            return;
        }
        Fm.State s = Fm.get().snapshot();
        if (!s.running) {
            Toast.makeText(this, "شغّل الراديو الأول", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Fm.get().scanning()) {
            Toast.makeText(this, "استنى لما البحث يخلص الأول", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Fm.get().startRecording()) {
            renderRecordIcon();
            Toast.makeText(this, "بدأ التسجيل… " + fmt(s.freq), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "مقدرتش أبدأ التسجيل", Toast.LENGTH_SHORT).show();
        }
    }

    private void renderRecordIcon() {
        boolean on = Fm.get().isRecording();
        if (on == recIconOn && btnRecord.getTag() != null) return;
        recIconOn = on;
        btnRecord.setTag(on ? "on" : "off");
        btnRecord.setImageResource(on ? R.drawable.ic_stop : R.drawable.ic_record);
        btnRecord.setColorFilter(on ? 0xFFFF8A80 : 0xFF93A0AC);
    }

    private void togglePower() {
        Fm.State s = Fm.get().snapshot();
        if (s.running || s.busy) {
            Fm.get().stop();
            FmService.stop(this);
        } else {
            FmService.start(this);
            Fm.get().start(s.freq);
        }
    }

    private void showFreq(double mhz) {
        freqView.setText(fmtNum(mhz));
        renderFavIconFor(mhz);
    }

    private void renderOutput() {
        boolean speaker = "speaker".equals(Fm.get().outputDevice());
        outputBtn.setText(speaker ? "سماعة الأذن" : "السماعة الخارجية");
    }

    private void renderGain() {
        int g = Fm.get().snapshot().gain;
        gainLabel.setText(g == 0 ? "التكبير التلقائي: مقفول (خام)" : "التكبير التلقائي " + g + "/15");
    }

    private void renderDac() { dacLabel.setText(dacText(Fm.get().snapshot().dac)); }

    private static String dacText(int v) {
        if (v <= 0) return "DAC Gain 0 · صامت";
        double db = 20.0 * Math.log10(v / 130.0);
        return String.format(Locale.US, "DAC Gain %d · %+.1f dB من الستوك", v, db);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    @Override
    protected void onResume() {
        super.onResume();
        Fm.get().addListener(this);
        renderTabs();
        renderStations();
        renderFavIcon();
    }

    @Override
    protected void onPause() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putFloat("freq", (float) Fm.get().snapshot().freq).apply();
        Fm.get().removeListener(this);
        super.onPause();
    }

    private static String fmtNum(double mhz) { return String.format(Locale.US, "%.1f", mhz); }
    private static String fmt(double mhz) { return String.format(Locale.US, "%.1f MHz", mhz); }

    @Override
    public void onState(Fm.State s) { runOnUiThread(() -> render(s)); }

    private void render(Fm.State s) {
        if (!userSeeking) {
            freqView.setText(fmtNum(s.freq));
            seek.setProgress((int) Math.round((s.freq - Fm.MIN_MHZ) * 10));
            renderFavIconFor(s.freq);
        }

        if (s.busy && !s.running) powerBtn.setText("إلغاء");
        else if (s.running || s.busy) powerBtn.setText("إيقاف");
        else powerBtn.setText("تشغيل");
        int iconState = s.running ? 1 : (s.busy ? 2 : 0);
        if (iconState != powerIconState) {
            powerIconState = iconState;
            int res = iconState == 1 ? R.drawable.ic_pause
                    : iconState == 2 ? R.drawable.ic_stop : R.drawable.ic_play;
            Drawable d = getDrawable(res);
            if (d != null) {
                d.setTint(getResources().getColor(R.color.onPrimary, getTheme()));
                powerBtn.setCompoundDrawablePadding(dp(8));
                powerBtn.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
            }
        }
        btnPowerTop.setColorFilter(s.running ? 0xFF9CC7FF : 0xFF93A0AC);
        renderRecordIcon();

        meter.setProgress(s.level);

        boolean stereo = (s.subchans & 0x02) != 0;
        boolean rds = (s.subchans & 0x10) != 0;
        badgeStereo.setVisibility(s.running ? View.VISIBLE : View.GONE);
        badgeStereo.setText(stereo ? "STEREO" : "MONO");
        badgeStereo.setTextColor(stereo ? 0xFF9CC7FF : 0xFF93A0AC);

        String ps = Fm.get().rdsPs();
        String rt = Fm.get().rdsRt();
        rdsView.setText((ps != null && !ps.isEmpty()) ? ps : (rds ? "RDS" : ""));
        rdsRtView.setText((rt != null) ? rt : "");

        String state;
        if (s.msg != null && !s.msg.isEmpty()) state = s.msg;
        else if (!s.running && !s.busy) state = "متوقف";
        else state = "شغّال";
        StringBuilder sb = new StringBuilder(state);
        if (sleepMinutes > 0) sb.append(" · مؤقت ").append(sleepMinutes).append(" د");
        if (s.running) {
            if (s.rssi >= 0) sb.append(" · إشارة ").append(s.rssi);
            if (s.snr >= 0) sb.append(" · SNR ").append(s.snr);
        }
        statusView.setText(sb.toString());

        int v = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int vmax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        infoView.setText(String.format(Locale.US, "الصوت %d/%d · تكبير %+.1f dB · rms %d · peak %d", v, vmax, s.boostDb, s.rms, s.peak));
        renderGain();
        btnSleep.setColorFilter(sleepMinutes > 0 ? 0xFF9CC7FF : 0xFF93A0AC);
    }

    // ------------------------------------------------------------- stations

    private static final class Station {
        final double freq;
        String name;
        Station(double f, String n) { freq = f; name = n == null ? "" : n; }
        int tenth() { return (int) Math.round(freq * 10); }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private List<Station> loadStations(String key) {
        List<Station> out = new ArrayList<>();
        String raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString(key, null);
        if (raw == null) return out;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                double f = o.optDouble("f", 0);
                if (f >= Fm.MIN_MHZ && f <= Fm.MAX_MHZ) out.add(new Station(f, o.optString("n", "")));
            }
        } catch (Throwable ignored) { }
        Collections.sort(out, Comparator.comparingInt(Station::tenth));
        return out;
    }

    private void saveStations(String key, List<Station> list) {
        JSONArray a = new JSONArray();
        for (Station s : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("f", s.freq);
                o.put("n", s.name);
                a.put(o);
            } catch (Throwable ignored) { }
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(key, a.toString()).apply();
    }

    private static Station findStation(List<Station> list, int tenth) {
        for (Station s : list) if (s.tenth() == tenth) return s;
        return null;
    }

    private double currentDisplayedFreq() {
        try {
            return Double.parseDouble(freqView.getText().toString().trim().replace(",", "."));
        } catch (Throwable ignored) {
            return Fm.get().snapshot().freq;
        }
    }

    private String currentPsName() {
        String ps = Fm.get().rdsPs();
        return ps == null ? "" : ps.trim();
    }

    private void toggleFavorite() { toggleFavFor(currentDisplayedFreq()); }

    private void toggleFavFor(double freq) {
        int t = (int) Math.round(freq * 10);
        double f = t / 10.0;
        List<Station> favs = loadStations(KEY_FAVS);
        Station ex = findStation(favs, t);
        if (ex != null) {
            favs.remove(ex);
            saveStations(KEY_FAVS, favs);
            Toast.makeText(this, "اتشالت من المفضلة", Toast.LENGTH_SHORT).show();
        } else {
            String name = ((int) Math.round(currentDisplayedFreq() * 10) == t) ? currentPsName() : "";
            favs.add(new Station(f, name));
            saveStations(KEY_FAVS, favs);
            if (findStation(loadStations(KEY_ALL), t) == null) {
                List<Station> all = loadStations(KEY_ALL);
                all.add(new Station(f, name));
                saveStations(KEY_ALL, all);
            }
            Toast.makeText(this, "اتحفظت في المفضلة: " + fmt(f), Toast.LENGTH_SHORT).show();
        }
        renderFavIconFor(currentDisplayedFreq());
        renderStations();
    }

    private void renderFavIcon() { renderFavIconFor(Fm.get().snapshot().freq); }

    private void renderFavIconFor(double mhz) {
        int t = (int) Math.round(mhz * 10);
        boolean fav = findStation(loadStations(KEY_FAVS), t) != null;
        favBtn.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_border);
    }

    private void renderTabs() {
        int prim = getResources().getColor(R.color.primary, getTheme());
        int muted = getResources().getColor(R.color.muted, getTheme());
        int outline = getResources().getColor(R.color.outline, getTheme());
        tabFav.setTextColor(showFavs ? prim : muted);
        tabAll.setTextColor(showFavs ? muted : prim);
        tabFavLine.setBackgroundColor(showFavs ? prim : outline);
        tabAllLine.setBackgroundColor(showFavs ? outline : prim);
    }

    private void renderStations() {
        stationList.removeAllViews();
        List<Station> list = loadStations(showFavs ? KEY_FAVS : KEY_ALL);
        if (!showFavs) stationList.addView(buildScanActionsRow());
        if (list.isEmpty()) {
            stationHint.setVisibility(View.VISIBLE);
            stationHint.setText(showFavs
                    ? "اضغط ★ عشان تحفظ المحطة الحالية في المفضلة"
                    : "لسه مفيش محطات محفوظة — اعمل بحث تلقائي أو ضيف المحطة الحالية");
            return;
        }
        stationHint.setVisibility(View.GONE);
        int curTenth = (int) Math.round(Fm.get().snapshot().freq * 10);
        for (Station s : list) stationList.addView(buildStationRow(s, s.tenth() == curTenth));
    }

    private Button makePillButton(String text) {
        Button b = new Button(this);
        b.setBackgroundResource(R.drawable.bg_pill);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(getResources().getColor(R.color.text, getTheme()));
        b.setTextSize(14);
        return b;
    }

    private View buildScanActionsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(8);
        row.setLayoutParams(rp);

        Button auto = makePillButton("بحث تلقائي");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp1.setMarginEnd(dp(6));
        auto.setLayoutParams(lp1);
        auto.setOnClickListener(v -> startAutoScan());
        row.addView(auto);

        Button add = makePillButton("إضافة الحالية");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp2.setMarginStart(dp(6));
        add.setLayoutParams(lp2);
        add.setOnClickListener(v -> addCurrentToAll());
        row.addView(add);
        return row;
    }

    private void addCurrentToAll() {
        double f = Math.round(currentDisplayedFreq() * 10) / 10.0;
        int t = (int) Math.round(f * 10);
        List<Station> all = loadStations(KEY_ALL);
        if (findStation(all, t) != null) {
            Toast.makeText(this, "المحطة موجودة أصلاً", Toast.LENGTH_SHORT).show();
            return;
        }
        all.add(new Station(f, currentPsName()));
        saveStations(KEY_ALL, all);
        Toast.makeText(this, "اتضافت: " + fmt(f), Toast.LENGTH_SHORT).show();
        renderStations();
    }

    private void startAutoScan() {
        if (!Fm.get().snapshot().running) {
            Toast.makeText(this, "شغّل الراديو الأول", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Fm.get().scanning()) {
            Fm.get().cancelScan();
            Toast.makeText(this, "اتلغى البحث", Toast.LENGTH_SHORT).show();
            return;
        }
        showFavs = false;
        renderTabs();
        renderStations();
        Toast.makeText(this, "البحث التلقائي شغال… ممكن ياخد حوالي دقيقتين", Toast.LENGTH_LONG).show();
        Fm.get().scanAllStations(freqs -> {
            List<Station> all = loadStations(KEY_ALL);
            int added = 0;
            for (double f : freqs) {
                int t = (int) Math.round(f * 10);
                if (findStation(all, t) == null) { all.add(new Station(f, "")); added++; }
            }
            saveStations(KEY_ALL, all);
            renderStations();
            Toast.makeText(this, "البحث التلقائي: لقينا " + freqs.size() + " محطة (" + added + " جديدة)",
                    Toast.LENGTH_LONG).show();
        });
    }

    private View buildStationRow(final Station s, boolean current) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(6);
        row.setLayoutParams(rp);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> playStation(s.freq));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView nameView = new TextView(this);
        String title = (s.name != null && !s.name.trim().isEmpty()) ? s.name.trim() : ("FM " + fmtNum(s.freq));
        nameView.setText(title);
        nameView.setTextColor(getResources().getColor(current ? R.color.primary : R.color.text, getTheme()));
        nameView.setTextSize(15);
        col.addView(nameView);

        TextView sub = new TextView(this);
        sub.setText(fmt(s.freq) + (current ? "  ·  المحطة الحالية" : ""));
        sub.setTextColor(getResources().getColor(R.color.muted, getTheme()));
        sub.setTextSize(12);
        col.addView(sub);
        row.addView(col);

        boolean fav = findStation(loadStations(KEY_FAVS), s.tenth()) != null;
        ImageButton star = iconButton(fav ? R.drawable.ic_star : R.drawable.ic_star_border, R.color.primary);
        star.setOnClickListener(v -> toggleFavFor(s.freq));
        row.addView(star);

        ImageButton edit = iconButton(R.drawable.ic_edit, R.color.muted);
        edit.setOnClickListener(v -> showRenameDialog(s));
        row.addView(edit);

        ImageButton del = iconButton(R.drawable.ic_delete, R.color.danger);
        del.setOnClickListener(v -> confirmDelete(s));
        row.addView(del);
        return row;
    }

    private ImageButton iconButton(int res, int colorRes) {
        ImageButton b = new ImageButton(this);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setImageResource(res);
        b.setColorFilter(getResources().getColor(colorRes, getTheme()));
        return b;
    }

    private void playStation(double freq) {
        double f = Math.round(freq * 10) / 10.0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat("freq", (float) f).apply();
        Fm.State s = Fm.get().snapshot();
        if (s.running) {
            Fm.get().tune(f);
        } else if (!s.busy) {
            FmService.start(this);
            Fm.get().start(f);
        }
        showFreq(f);
        renderStations();
    }

    private LinearLayout dialogContent(EditText edit) {
        edit.setTextColor(getResources().getColor(R.color.text, getTheme()));
        edit.setHintTextColor(getResources().getColor(R.color.muted, getTheme()));
        edit.setTextSize(18);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(edit);
        return box;
    }

    private void showRenameDialog(final Station s) {
        EditText edit = new EditText(this);
        edit.setText(s.name == null ? "" : s.name);
        edit.setHint(fmt(s.freq));
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setSelection(edit.getText().length());
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("اسم المحطة")
                .setView(dialogContent(edit))
                .setPositiveButton("حفظ", (d, w) -> {
                    String name = edit.getText().toString().trim();
                    for (String key : new String[]{KEY_FAVS, KEY_ALL}) {
                        List<Station> list = loadStations(key);
                        Station hit = findStation(list, s.tenth());
                        if (hit != null) { hit.name = name; saveStations(key, list); }
                    }
                    renderStations();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void confirmDelete(final Station s) {
        String label = fmt(s.freq) + ((s.name != null && !s.name.trim().isEmpty()) ? " · " + s.name.trim() : "");
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("حذف المحطة؟")
                .setMessage(label)
                .setPositiveButton("حذف", (d, w) -> {
                    for (String key : new String[]{KEY_FAVS, KEY_ALL}) {
                        List<Station> list = loadStations(key);
                        Station hit = findStation(list, s.tenth());
                        if (hit != null) { list.remove(hit); saveStations(key, list); }
                    }
                    renderFavIconFor(currentDisplayedFreq());
                    renderStations();
                    Toast.makeText(this, "اتحذفت: " + fmt(s.freq), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void showManualFreqDialog() {
        EditText edit = new EditText(this);
        edit.setText(fmtNum(currentDisplayedFreq()));
        edit.setHint("89.8");
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        edit.setSelection(edit.getText().length());
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("دخول التردد (MHz)")
                .setView(dialogContent(edit))
                .setPositiveButton("توليف", (d, w) -> {
                    try {
                        double v = Double.parseDouble(edit.getText().toString().trim().replace(",", "."));
                        if (v < Fm.MIN_MHZ || v > Fm.MAX_MHZ) throw new NumberFormatException();
                        double f = Math.round(v * 10) / 10.0;
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putFloat("freq", (float) f).apply();
                        if (Fm.get().snapshot().running) Fm.get().tune(f);
                        else Fm.get().preset(f);
                        showFreq(f);
                        renderStations();
                    } catch (Throwable ignored) {
                        Toast.makeText(this, "تردد غير صحيح (87.5 - 108.0)", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void cancelSleep() {
        if (sleepRunnable != null) ui.removeCallbacks(sleepRunnable);
        sleepRunnable = null;
        sleepMinutes = 0;
        btnSleep.setColorFilter(0xFF93A0AC);
    }

    private void showSleepDialog() {
        final int[] mins = {15, 30, 60};
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("مؤقت النوم")
                .setItems(new String[]{"15 دقيقة", "30 دقيقة", "60 دقيقة", "إلغاء المؤقت"}, (d, which) -> {
                    if (which >= mins.length) {
                        cancelSleep();
                        render(Fm.get().snapshot());
                        Toast.makeText(this, "اتلغى مؤقت النوم", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    cancelSleep();
                    sleepMinutes = mins[which];
                    btnSleep.setColorFilter(0xFF9CC7FF);
                    sleepRunnable = () -> {
                        sleepMinutes = 0;
                        Fm.get().stop();
                        FmService.stop(this);
                        Toast.makeText(this, "مؤقت النوم: اتقفل الراديو", Toast.LENGTH_SHORT).show();
                    };
                    ui.postDelayed(sleepRunnable, sleepMinutes * 60_000L);
                    render(Fm.get().snapshot());
                    Toast.makeText(this, "الراديو هيقفل بعد " + sleepMinutes + " دقيقة", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    // ------------------------------------------------------------- recordings

    private static final int REQ_PICK_FOLDER = 42;

    private static final class RecEntry {
        String name;
        Uri uri;
        File file;
    }

    private List<RecEntry> loadRecordings() {
        List<RecEntry> out = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        // 1) public Music location via MediaStore
        try {
            String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME};
            Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.RELATIVE_PATH + " LIKE ?",
                    new String[]{"%FM Radio%"},
                    MediaStore.Audio.Media.DATE_ADDED + " DESC");
            if (c != null) {
                int idIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int nameIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME);
                while (c.moveToNext()) {
                    String name = c.getString(nameIdx);
                    if (name == null || !seen.add(name)) continue;
                    RecEntry e = new RecEntry();
                    e.name = name;
                    e.uri = android.content.ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(idIdx));
                    out.add(e);
                }
                c.close();
            }
        } catch (Throwable ignored) { }
        // 2) app files dir
        try {
            File dir = getExternalFilesDir(null);
            if (dir != null) {
                File sub = new File(dir, "FM Radio");
                File[] files = sub.listFiles();
                if (files != null) {
                    java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (File f : files) {
                        if (!f.getName().endsWith(".wav") || !seen.add(f.getName())) continue;
                        RecEntry e = new RecEntry();
                        e.name = f.getName();
                        e.file = f;
                        out.add(e);
                    }
                }
            }
        } catch (Throwable ignored) { }
        // 3) custom SAF folder
        try {
            String tree = getSharedPreferences(PREFS, MODE_PRIVATE).getString("rec_tree", null);
            if (tree != null) {
                Uri treeUri = Uri.parse(tree);
                Uri parent = DocumentsContract.buildDocumentUriUsingTree(treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri));
                Cursor c = getContentResolver().query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(treeUri,
                                DocumentsContract.getTreeDocumentId(treeUri)),
                        new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
                if (c != null) {
                    int idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                    int nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                    while (c.moveToNext()) {
                        String name = c.getString(nameIdx);
                        if (name == null || !seen.add(name)) continue;
                        RecEntry e = new RecEntry();
                        e.name = name;
                        e.uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(idIdx));
                        out.add(e);
                    }
                    c.close();
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private void showRecordingsDialog() {
        final List<RecEntry> recs = loadRecordings();
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("التسجيلات");
        if (recs.isEmpty()) {
            b.setMessage("لسه مفيش تسجيلات — دوس على زر التسجيل الأحمر فوق أثناء التشغيل")
                    .setNeutralButton("مكان الحفظ", (d, w) -> showRecLocationDialog())
                    .setPositiveButton("تمام", null)
                    .show();
            return;
        }
        String[] labels = new String[recs.size()];
        for (int i = 0; i < recs.size(); i++) labels[i] = recs.get(i).name;
        b.setItems(labels, (d, which) -> openRecording(recs.get(which)))
                .setNeutralButton("مكان الحفظ", (dd, w) -> showRecLocationDialog())
                .setPositiveButton("إغلاق", null)
                .show();
        // long-press a row to delete: rebuild with a long-click via list view is
        // not exposed pre-show; deletion lives in the confirm below (tap = play).
    }

    private void openRecording(final RecEntry e) {
        if (e.uri != null) {
            playUri(e.uri);
            return;
        }
        if (e.file != null) {
            MediaScannerConnection.scanFile(this, new String[]{e.file.getAbsolutePath()},
                    new String[]{"audio/wav"}, (path, uri) -> {
                        if (uri != null) playUri(uri);
                        else Toast.makeText(this, path, Toast.LENGTH_LONG).show();
                    });
            return;
        }
        Toast.makeText(this, e.name, Toast.LENGTH_SHORT).show();
    }

    private void playUri(Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "audio/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "تشغيل التسجيل"));
        } catch (Throwable t) {
            Toast.makeText(this, "مفيش مشغّل صوت للملف ده", Toast.LENGTH_SHORT).show();
        }
    }

    private void showRecLocationDialog() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String cur = p.getString("rec_loc", "music");
        String[] labels = {
                "الموسيقى (Music/FM Radio)",
                "ملفات التطبيق",
                "مجلد من اختياري…",
        };
        int checked = "app".equals(cur) ? 1 : "custom".equals(cur) ? 2 : 0;
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("مكان حفظ التسجيلات")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    if (which == 2) {
                        try {
                            startActivityForResult(
                                    new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_PICK_FOLDER);
                        } catch (Throwable t) {
                            Toast.makeText(this, "منتقي المجلد مش متاح", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        String mode = which == 1 ? "app" : "music";
                        p.edit().putString("rec_loc", mode).apply();
                        Toast.makeText(this, "مكان الحفظ: " + labels[which], Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_FOLDER || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Throwable ignored) { }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("rec_tree", uri.toString())
                .putString("rec_loc", "custom")
                .apply();
        Toast.makeText(this, "مكان الحفظ اتغير لمجلد مختار", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(closeReceiver); } catch (Throwable ignored) { }
        ui.removeCallbacksAndMessages(null);
        dacHandler.removeCallbacksAndMessages(null);
        if (sleepRunnable != null) ui.removeCallbacks(sleepRunnable);
        Fm.get().removeListener(this);
        super.onDestroy();
    }
}
