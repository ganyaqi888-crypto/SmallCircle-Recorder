package android.view;
public class WindowInsets {
    public static final class Type {
        public static int systemBars() { return 7; }
        public static int displayCutout() { return 128; }
    }
    public final android.graphics.Insets bars = new android.graphics.Insets();
    public android.graphics.Insets getInsetsIgnoringVisibility(int mask) {
        if (mask != 135) throw new AssertionError("Missing bar or cutout insets");
        return bars;
    }
}
