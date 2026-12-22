package android.view;
public interface WindowManager {
    class LayoutParams extends ViewGroup.LayoutParams {
        public int x, y;
        public LayoutParams() { super(0,0); }
    }
    WindowMetrics getCurrentWindowMetrics();
    void updateViewLayout(View v,ViewGroup.LayoutParams p);
    void removeView(View v);
}
