package cn.smallcircle.recorder;

/** Mono signed 16-bit PCM. Inputs may be absent or shorter than a block. */
final class PcmMixer {
    private float playbackGain = 1;
    private float micGain = 1;
    boolean heardPlayback, heardMic;

    void mix(short[] playback, int pCount, short[] mic, int mCount, short[] out, int count) {
        boolean p = audible(playback, pCount), m = audible(mic, mCount);
        heardPlayback |= p;
        heardMic |= m;
        // Smoothly duck the game/music while speaking. One source keeps full gain.
        float dp = ((m ? .60f : 1f) - playbackGain) / count;
        float dm = ((p ? .86f : 1f) - micGain) / count;
        for (int i = 0; i < count; i++) {
            playbackGain += dp;
            micGain += dm;
            float value = (i < pCount ? playback[i] * playbackGain : 0)
                    + (i < mCount ? mic[i] * micGain : 0);
            // A continuous soft knee at -2.5 dBFS prevents integer wrap on peaks.
            float excess = Math.abs(value) - 24576f;
            if (excess > 0) value = Math.copySign(24576f + 8191f * excess / (8191f + excess), value);
            out[i] = (short) Math.round(value);
        }
    }

    private static boolean audible(short[] pcm, int n) {
        for (int i = 0; i < n; i++) if (Math.abs((int) pcm[i]) > 8) return true;
        return false;
    }
}
