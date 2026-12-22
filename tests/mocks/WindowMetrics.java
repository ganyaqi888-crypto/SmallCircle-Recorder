package android.view;
public class WindowMetrics {
    private final android.graphics.Rect bounds = new android.graphics.Rect();
    private final WindowInsets insets = new WindowInsets();
    public android.graphics.Rect getBounds() { return bounds; }
    public WindowInsets getWindowInsets() { return insets; }
}
