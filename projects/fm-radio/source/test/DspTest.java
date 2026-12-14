package com.a21s.fm;

import java.io.*;
import java.nio.file.*;

public class DspTest {
    public static void main(String[] a) throws Exception {
        String in = a[0], out = a[1];
        int mode = Integer.parseInt(a[2]);
        byte[] raw = Files.readAllBytes(Paths.get(in));
        int frames = raw.length / 4;
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames * 2; i++) {
            pcm[i] = (short) ((raw[2 * i] & 0xff) | ((raw[2 * i + 1] & 0xff) << 8));
        }
        FmDsp dsp = new FmDsp();
        dsp.setMode(mode);
        int block = 1024;
        long t0 = System.nanoTime();
        for (int off = 0; off < frames; off += block) {
            int n = Math.min(block, frames - off);
            short[] slice = new short[n * 2];
            System.arraycopy(pcm, off * 2, slice, 0, n * 2);
            dsp.process(slice, n);
            System.arraycopy(slice, 0, pcm, off * 2, n * 2);
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        byte[] o = new byte[pcm.length * 2];
        for (int i = 0; i < pcm.length; i++) {
            o[2 * i] = (byte) pcm[i];
            o[2 * i + 1] = (byte) (pcm[i] >> 8);
        }
        Files.write(Paths.get(out), o);
        System.out.printf("mode=%d frames=%d processed in %d ms (%.1fx realtime)%n",
                mode, frames, ms, frames / 44.1 / Math.max(ms, 1));
        System.out.printf("  hiGain=%.3f envHi=%.1f envLo=%.1f%n", dsp.hiGain, dsp.envHi, dsp.envLo);
        String stats = "mode=" + mode + " hiGain=" + dsp.hiGain + " envHi=" + dsp.envHi
                + " envLo=" + dsp.envLo + "\n";
        Files.write(Paths.get(out + ".txt"), stats.getBytes("US-ASCII"));
    }
}
