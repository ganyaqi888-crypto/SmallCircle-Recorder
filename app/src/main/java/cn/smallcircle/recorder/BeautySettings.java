package cn.smallcircle.recorder;

import java.util.Arrays;

/** One immutable snapshot, from the sliders through to the front camera feed. */
final class BeautySettings {
    static final BeautySettings OFF = new BeautySettings(0, 0, 0, 0);
    final int smooth, white, slim, eyes;

    BeautySettings(int smooth, int white, int slim, int eyes) {
        this.smooth = clamp(smooth);
        this.white = clamp(white);
        this.slim = clamp(slim);
        this.eyes = clamp(eyes);
    }

    static BeautySettings natural() { return new BeautySettings(38, 24, 18, 14); }
    static BeautySettings from(int[] values) {
        if (values == null || values.length != 4) return OFF;
        return new BeautySettings(values[0], values[1], values[2], values[3]);
    }
    private static int clamp(int n) { return Math.max(0, Math.min(100, n)); }
    int[] toArray() { return new int[]{smooth, white, slim, eyes}; }
    boolean reshapes() { return slim > 0 || eyes > 0; }
    boolean enabled() { return smooth > 0 || white > 0 || reshapes(); }
    @Override public boolean equals(Object obj) {
        if (!(obj instanceof BeautySettings)) return false;
        BeautySettings s = (BeautySettings) obj;
        return smooth == s.smooth && white == s.white && slim == s.slim && eyes == s.eyes;
    }
    @Override public int hashCode() { return Arrays.hashCode(toArray()); }
}
