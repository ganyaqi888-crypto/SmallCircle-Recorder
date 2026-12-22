package cn.smallcircle.recorder;

import java.util.Arrays;
import java.util.Random;

/** Checks the real PCM mixer without a framework or Android API. Run with assertions enabled. */
public final class PcmTest {
    public static void main(String[] args) {
        short[] a = new short[1024], b = a.clone(), out = a.clone();
        PcmMixer mixer = new PcmMixer();
        Arrays.fill(a, (short) 12000);
        mixer.mix(a, 0, b, 0, out, out.length);
        assert !mixer.heardMic && !mixer.heardPlayback;
        for (short x : out) assert x == 0;
        mixer.mix(a, 1024, b, 0, out, 1024);
        for (short x : out) assert x == 12000;
        assert mixer.heardPlayback && !mixer.heardMic;

        Arrays.fill(a, Short.MAX_VALUE);
        Arrays.fill(b, Short.MAX_VALUE);
        mixer.mix(a, 1024, b, 1024, out, out.length);
        assert mixer.heardMic;
        for (short x : out) assert x > 28500 && x < 32767;
        Arrays.fill(a, Short.MIN_VALUE);
        Arrays.fill(b, Short.MIN_VALUE);
        mixer.mix(a, 1024, b, 1024, out, out.length);
        for (short x : out) assert x < -28500 && x > -32768;
        mixer.mix(a, 0, b, 10, out, 1024);
        for (int i = 10; i < 1024; i++) assert out[i] == 0;

        Random rng = new Random(62);
        long count = 0;
        for (int k = 0; k < 20000; k++) {
            for (int i = 0; i < 1024; i++) {
                a[i] = (short) rng.nextInt();
                b[i] = (short) rng.nextInt();
            }
            int an = rng.nextInt(1025), bn = rng.nextInt(1025);
            mixer.mix(a, an, b, bn, out, 1024);
            for (int i = 0; i < 1024; i++) {
                int x = i < an ? a[i] : 0, y = i < bn ? b[i] : 0;
                assert Math.abs((int) out[i]) < 32767;
                if (x >= 0 && y >= 0) assert out[i] >= 0;
                if (x <= 0 && y <= 0) assert out[i] <= 0;
                if (x == 0 && y == 0) assert out[i] == 0;
                count++;
            }
        }
        System.out.println("PASS  PCM random inputs, peaks, silence and short reads (" + count + " samples)");
    }
}
