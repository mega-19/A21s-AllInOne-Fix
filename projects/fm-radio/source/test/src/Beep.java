import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

public class Beep {
    public static void main(String[] a) throws Exception {
        int secs = a.length > 0 ? Integer.parseInt(a[0]) : 6;
        int rate = 44100;
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(rate * 4)
                .setTransferMode(AudioTrack.MODE_STREAM).build();
        t.play();
        short[] buf = new short[4096];
        long end = System.currentTimeMillis() + secs * 1000L;
        double ph = 0;
        while (System.currentTimeMillis() < end) {
            for (int i = 0; i < buf.length; i += 2) {
                short v = (short) (Math.sin(ph) * 12000);
                buf[i] = v;
                buf[i + 1] = v;
                ph += 2 * Math.PI * 1000 / rate;
                if (ph > 2 * Math.PI) ph -= 2 * Math.PI;
            }
            t.write(buf, 0, buf.length);
        }
        t.stop();
        t.release();
        System.out.println("beep done, state=" + t.getState());
    }
}
