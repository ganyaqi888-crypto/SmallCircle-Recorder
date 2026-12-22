package cn.smallcircle.recorder;

import android.content.Context;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaMuxer;
import android.media.projection.MediaProjection;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

/** Real capture loop and service calls on the JVM, with synthetic Android API doubles. */
public final class ThreadTest {
    public static void main(String[] args) throws Exception {
        for (String mode : new String[]{"normal", "playbackOnly", "micFail", "died",
                "silent", "initFail", "stall", "normal"}) {
            runCase(mode);
            System.out.println("PASS  " + mode);
        }
    }

    private static void runCase(String mode) throws Exception {
        AudioRecord.mode = mode;
        boolean single = mode.equals("playbackOnly"), stall = mode.equals("stall");
        RecorderAudio audio = new RecorderAudio(new Context(), new MediaProjection(), !single);
        try {
            try {
                audio.prepare();
                assert !mode.equals("initFail") : "Refused mic accepted";
            } catch (IOException expected) {
                if (!mode.equals("initFail")) throw expected;
                return;
            }
            assert AudioRecord.opened == (single ? 1 : 2);
            long start = System.nanoTime();
            audio.start();
            if (mode.equals("micFail")) assert !audio.startWarning().isEmpty();
            Thread.sleep(120);
            audio.pause();
            audio.pause();
            long elapsed = System.nanoTime() - start;
            Thread.sleep(100);
            if (!stall) {
                long deadline = System.nanoTime() + 1_000_000_000L;
                while (AudioRecord.started != 0 && System.nanoTime() < deadline) Thread.sleep(10);
                assert AudioRecord.started == 0 : "Input still active on pause";
            }
            start = System.nanoTime();
            audio.resume();
            audio.resume();
            Thread.sleep(130);
            elapsed += System.nanoTime() - start;
            audio.finish();
            audio.finish();
            boolean ok = audio.mux(new File("fake.mp4"), new ParcelFileDescriptor());
            if (stall) assert !ok : "Codec stalled but mux succeeded";
            else {
                assert ok;
                // The video is 100 ms and the synthetic audio 200 ms.
                assert MediaMuxer.videos == 3 && MediaMuxer.audios == 5;
                long expected = elapsed / 1000 * 48000 / 1_000_000;
                assert Math.abs(MediaCodec.samples - expected) < 960 : MediaCodec.samples;
            }
            assert (mode.equals("normal") || single) == audio.warning().isEmpty() : audio.warning();
        } finally {
            audio.close();
            audio.close();
            assert AudioRecord.opened == 0 && AudioRecord.started == 0;
            File[] files = new File(".").listFiles(f -> f.getName().endsWith(".m4a"));
            assert files != null && files.length == 0;
        }
    }
}
