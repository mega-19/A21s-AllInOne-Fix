import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import java.lang.reflect.Method;

public class FmPlayer {
    static void setParam(String k) {
        try {
            Class<?> as = Class.forName("android.media.AudioSystem");
            Method m = as.getMethod("setParameters", String.class);
            System.out.println("setParam " + k + " -> " + m.invoke(null, k));
        } catch (Throwable t) {
            System.out.println("setParam " + k + " FAILED " + t);
        }
    }

    public static void main(String[] a) throws Exception {
        int secs = a.length > 0 ? Integer.parseInt(a[0]) : 10;
        int rate = 44100;
        int chIn = AudioFormat.CHANNEL_IN_STEREO;
        int fmt = AudioFormat.ENCODING_PCM_16BIT;

        setParam("fm_radio_mute=0");
        setParam("fmradio_recoding=on");

        int min = AudioRecord.getMinBufferSize(rate, chIn, fmt);
        AudioRecord r = null;
        for (int i = 0; i < 15; i++) {
            r = new AudioRecord(1998, rate, chIn, fmt, Math.max(min, 4096) * 2);
            if (r.getState() == AudioRecord.STATE_INITIALIZED) break;
            System.out.println("rec init fail try " + i);
            r.release();
            r = null;
            Thread.sleep(200);
        }
        if (r == null) {
            System.out.println("RESULT no-record");
            return;
        }

        int trkBuf = Math.max(min, 4096) * 4;
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(fmt)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setBufferSizeInBytes(trkBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        System.out.println("track state=" + t.getState() + " bufsz=" + trkBuf);

        r.startRecording();
        t.play();
        byte[] b = new byte[4096];
        long total = 0, wrote = 0;
        long t0 = System.currentTimeMillis();
        long end = t0 + secs * 1000L;
        long nextLog = t0 + 1000;
        int reads = 0, reads0 = 0;
        while (System.currentTimeMillis() < end) {
            int n = r.read(b, 0, b.length);
            if (n < 0) {
                System.out.println("read err " + n);
                break;
            }
            if (n == 0) { reads0++; continue; }
            reads++;
            total += n;
            int off = 0;
            while (off < n) {
                int w = t.write(b, off, n - off);
                if (w < 0) { System.out.println("write err " + w); break; }
                off += w;
                wrote += w;
            }
            long now = System.currentTimeMillis();
            if (now >= nextLog) {
                nextLog += 1000;
                System.out.println("t=" + (now - t0) + "ms read=" + total + " wrote=" + wrote
                        + " reads=" + reads + " zero=" + reads0
                        + " trackPlay=" + t.getPlayState());
            }
        }
        r.stop();
        t.stop();
        r.release();
        t.release();
        setParam("fmradio_recoding=off");
        System.out.println("RESULT read=" + total + " wrote=" + wrote + " ms=" + (System.currentTimeMillis() - t0));
    }
}
