package android.view;
public class Display {
    public int width, height;
    public void getRealSize(android.graphics.Point p) { p.x = width; p.y = height; }
    public int getDisplayId() { return 4; }
}
