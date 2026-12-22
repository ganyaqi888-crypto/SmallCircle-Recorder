package android.graphics;
public class Rect {
    public int w,h;
    public int width() { return w; }
    public int height() { return h; }
    public boolean isEmpty() { return w <= 0 || h <= 0; }
}
