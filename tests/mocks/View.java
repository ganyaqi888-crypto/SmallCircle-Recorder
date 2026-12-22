package android.view;
public class View {
    public interface OnLayoutChangeListener {
        void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int orr,int ob);
    }
}
