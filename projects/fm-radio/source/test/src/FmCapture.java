import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.Process;
import java.io.FileOutputStream;

public class FmCapture {
    public static void main(String[] a) {
        try {
            int src = a.length > 1 ? Integer.parseInt(a[1]) : 1998;
            int rate = a.length > 2 ? Integer.parseInt(a[2]) : 44100;
            String path = a.length > 3 ? a[3] : "/data/local/tmp/fmcap.raw";
            int msWanted = a.length > 0 ? Integer.parseInt(a[0]) : 4000;
            int ch = AudioFormat.CHANNEL_IN_STEREO;
            int fmt = AudioFormat.ENCODING_PCM_16BIT;
            int min = AudioRecord.getMinBufferSize(rate, ch, fmt);
            System.out.println("uid=" + Process.myUid() + " min=" + min + " src=" + src + " rate=" + rate);
            AudioRecord r = null;
            for (int i = 0; i < 10; i++) {
                try {
                    r = new AudioRecord(src, rate, ch, fmt, Math.max(min, 4096) * 2);
                } catch (Throwable t) {
                    System.out.println("ctor ex " + t);
                    r = null;
                }
                if (r != null && r.getState() == AudioRecord.STATE_INITIALIZED) break;
                System.out.println("init fail try " + i + " state " + (r == null ? "-" : r.getState()));
                if (r != null) r.release();
                r = null;
                Thread.sleep(200);
            }
            if (r == null) {
                System.out.println("RESULT no-record");
                return;
            }
            r.startRecording();
            byte[] b = new byte[4096];
            long total = 0, nz = 0;
            int peak = 0;
            double sumsq = 0;
            long nsamp = 0;
            long t0 = System.currentTimeMillis();
            long end = t0 + msWanted;
            FileOutputStream fo = new FileOutputStream(path);
            while (System.currentTimeMillis() < end) {
                int n = r.read(b, 0, b.length);
                if (n < 0) {
                    System.out.println("read err " + n);
                    break;
                }
                fo.write(b, 0, n);
                total += n;
                for (int i = 0; i + 1 < n; i += 2) {
                    int v = (short) ((b[i] & 0xff) | ((b[i + 1] & 0xff) << 8));
                    int av = Math.abs(v);
                    if (av > peak) peak = av;
                    if (v != 0) nz++;
                    sumsq += (double) v * v;
                    nsamp++;
                }
            }
            fo.close();
            long ms = System.currentTimeMillis() - t0;
            r.stop();
            r.release();
            int rms = nsamp > 0 ? (int) Math.sqrt(sumsq / nsamp) : 0;
            System.out.println("RESULT bytes=" + total + " frames=" + (total / 4) + " peak=" + peak
                    + " rms=" + rms + " nz=" + nz + " ms=" + ms);
        } catch (Throwable t) {
            t.printStackTrace();
            System.out.println("RESULT exception " + t);
        }
    }
}
