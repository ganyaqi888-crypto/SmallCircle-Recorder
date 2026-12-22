package android.widget;
public class FrameLayout extends android.view.ViewGroup {
   public static class LayoutParams extends android.view.ViewGroup.LayoutParams {
       public LayoutParams(int w,int h,int gravity) { super(w,h); }
   }
   public int width,height,pl,pr,pt,pb,removals;
   public boolean attached = true;
   private android.view.ViewGroup.LayoutParams params = new LayoutParams(0,0,0);
   public android.view.ViewGroup.LayoutParams getLayoutParams() { return params; }
   public void setLayoutParams(android.view.ViewGroup.LayoutParams p) { params = p; }
   public int getWidth() { return width; }
   public int getHeight() { return height; }
   public int getPaddingLeft() { return pl; }
   public int getPaddingRight() { return pr; }
   public int getPaddingTop() { return pt; }
   public int getPaddingBottom() { return pb; }
   public boolean isAttachedToWindow() { return attached; }
   public void getWindowVisibleDisplayFrame(android.graphics.Rect r) { r.w = width; r.h = height; }
   public void removeView(android.view.View child) { removals++; }
   public void removeOnLayoutChangeListener(android.view.View.OnLayoutChangeListener listener) {}
   public boolean blocked;
   public float left, top;
   public void requestDisallowInterceptTouchEvent(boolean b) {blocked=b;}
   public void setTranslationX(float x) {left=x;}
   public void setTranslationY(float y) {top=y;}
}

