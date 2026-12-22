package cn.smallcircle.recorder;

import android.content.Context;
import android.graphics.Insets;
import android.os.Build;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Random;

/**
 * JVM property tests against the app's compiled FaceBubble. Only framework inputs
 * and drawing sinks are mocked. No camera, renderer, or recorder runs here.
 */
final class DragStressTest {
    private static final int DOWN=0, UP=1, MOVE=2, CANCEL=3;
    private static final int[] PERCENT = {22,28,34,12,50,0,99,Integer.MIN_VALUE,Integer.MAX_VALUE};
    private static final float[] DENSITY = {.75f,1f,1.5f,2f,2.625f,3f,3.5f,4f};
    private static final float[] EDGE = {-1,0,1,.5f,-.00001f,1.0001f,Float.NaN,Float.MAX_VALUE,
                                          Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.MIN_VALUE};
    private static Method touch;
    private static long moves, layouts, gestures, switches, rotations, transfers, cancels, checks, extremes;
    private static long seed;
    private static int scenario;
    private static Random rng;

    private static void check(boolean condition,String description) {
        checks++;
        if (!condition) throw new AssertionError(description+"; seed="+seed+" scenario="+scenario+
                " move="+moves+" layout="+layouts+" sdk="+Build.VERSION.SDK_INT);
    }

    private static final class Windows implements WindowManager {
        final WindowMetrics metrics = new WindowMetrics();
        int x,y,width,height,updates,removals;
        public WindowMetrics getCurrentWindowMetrics() { return metrics; }
        public void updateViewLayout(View view,ViewGroup.LayoutParams params) {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams)params;
            x=p.x; y=p.y; width=p.width; height=p.height; updates++;
        }
        public void removeView(View view) { removals++; }
    }

    // Install a mock display and either an embedded panel or an overlay. Leave all
    // positions and dimensions untouched so FaceBubble has to calculate them.
    private static final class Fixture {
        final FaceBubble subject;
        final Display display = new Display();
        final FrameLayout box, image = new FrameLayout();
        final Windows wm = new Windows();
        final float density;
        final int pct;
        int mx,my,x,y;
        float u=-1, v=-1;

        Fixture(boolean embedded, int percent, float density) throws Exception {
            Context context = new Context();
            context.getResources().getDisplayMetrics().density = density;
            this.density=density;
            pct=percent<12 ? 12 : percent>50 ? 50 : percent;
            Runnable unexpected=() -> {throw new AssertionError("Unexpected camera callback");};
            subject=new FaceBubble(context,percent,unexpected,unexpected);
            box=embedded ? new FrameLayout() : null;
            PositionTest.set(subject,"display",display);
            PositionTest.set(subject,"bubble",image);
            PositionTest.set(subject,"attached",true);
            if (embedded) PositionTest.set(subject,"host",box);
            else {
                PositionTest.set(subject,"wm",wm);
                PositionTest.set(subject,"overlay",new WindowManager.LayoutParams());
            }
        }

        void set(float a,float b) {
            subject.setPosition(a,b);
            if (a<0 || b<0 || Float.isNaN(a) || Float.isNaN(b)) u=v=-1;
            else { u=a>1?1:a; v=b>1?1:b; }
            verifyAnchor();
        }

        void transfer(Fixture source) {
            source.verifyAnchor();
            subject.setPosition(source.subject.getU(),source.subject.getV());
            u=source.u; v=source.v;
            verifyAnchor();
            transfers++;
        }

        void verifyAnchor() {
            check(subject.getU()==u && subject.getV()==v,"Normalized position");
        }

        int drawnX() {return box==null ? wm.x : (int)image.left;}
        int drawnY() {return box==null ? wm.y : (int)image.top;}

        // Simulate screen, content area, padding and insets independently.
        void layout(int sw,int sh,int width,int height) {
            layouts++;
            display.width=sw; display.height=sh;
            if (box!=null) {
                box.pl=rng.nextInt(41); box.pr=rng.nextInt(41);
                box.pt=rng.nextInt(41); box.pb=rng.nextInt(41);
                box.width=width+box.pl+box.pr; box.height=height+box.pt+box.pb;
            } else {
                image.width=width; image.height=height;
                wm.metrics.getBounds().w=sw; wm.metrics.getBounds().h=sh;
                Insets bars=wm.metrics.getWindowInsets().bars;
                bars.left=rng.nextInt(sw-width+1); bars.right=sw-width-bars.left;
                bars.top=rng.nextInt(sh-height+1); bars.bottom=sh-height-bars.top;
            }
            int updates=wm.updates;
            subject.onDisplayChanged(7);
            check(wm.updates==updates,"Wrong display accepted");
            subject.onDisplayChanged(display.getDisplayId());
            if (box==null) check(wm.updates==updates+1,"Missing overlay layout");
            // Use an exact integer percentage oracle independent of the app's float arithmetic.
            int desired=(Math.min(sw,sh)*pct+50)/100;
            int diameter=Math.max((int)Math.floor(48.0*density+.5),desired);
            if (width>0 && height>0) diameter=Math.min(diameter,Math.min(width,height));
            int drawnW=box==null ? wm.width : image.getLayoutParams().width;
            int drawnH=box==null ? wm.height : image.getLayoutParams().height;
            check(drawnW==diameter && drawnH==diameter,"Incorrect circle size");
            mx=Math.max(0,width-diameter); my=Math.max(0,height-diameter);
            x=drawnX(); y=drawnY();
            check(x>=0 && x<=mx && y>=0 && y<=my,"Layout outside frame");
            if (u<0) {
                int margin=(int)Math.floor(14.0*density+.5);
                check(x==Math.max(0,mx-margin) && y==Math.min(my/2,margin),"Default inset");
            } else {
                // The nearest pixel may lie either side of a half-pixel float tie.
                check(Math.abs(x-(double)u*mx)<=.5003 && Math.abs(y-(double)v*my)<=.5003,
                        "Lost relative position on resize");
            }
            verifyAnchor();
        }

        void send(MotionEvent input) throws Exception {
            check((boolean)touch.invoke(subject,image,input),"Event rejected");
        }

        void drag(int steps) throws Exception {
            gestures++;
            int dx=rng.nextInt(4096),dy=rng.nextInt(4096),originX=x,originY=y;
            send(new MotionEvent(DOWN,dx,dy));
            if (box!=null) check(box.blocked,"Scroll not blocked on down");
            for(int step=0;step<steps;step++) {
                if(step==steps/2 && rng.nextBoolean()) {
                    boolean first=rng.nextBoolean();
                    int extraX=rng.nextInt(4096),extraY=rng.nextInt(4096);
                    send(new MotionEvent(first?0:1,dx,dy,extraX,extraY));
                    if(first) {dx=extraX;dy=extraY;originX=x;originY=y;}
                    switches++;
                }
                // Quarter-pixel motion checks negative rounding, return trips,
                // out-of-frame drags and a stationary finger after a pointer swap.
                int qx=rng.nextInt(8*mx+9)-4*mx-4, qy=rng.nextInt(8*my+9)-4*my-4;
                if (step==steps/2) qx=qy=0;
                else if ((step&15)==0) {
                    qx=rng.nextBoolean()?4000000:-4000000;
                    qy=rng.nextBoolean()?4000000:-4000000;
                    extremes++;
                }
                int updates=wm.updates;
                send(new MotionEvent(MOVE,dx+qx/4f,dy+qy/4f));
                moves++;
                int tx=originX+Math.floorDiv(qx+2,4),ty=originY+Math.floorDiv(qy+2,4);
                int ex=tx<0?0:tx>mx?mx:tx, ey=ty<0?0:ty>my?my:ty;
                if (box!=null) {
                    check(box.blocked,"Parent scroll interrupted drag");
                    check(image.left==ex && image.top==ey,"Preview translation");
                } else {
                    check(wm.updates==updates+1,"Missing overlay update");
                    check(wm.x==ex && wm.y==ey,"Overlay position");
                }
                if (x!=ex || y!=ey) {
                    if (mx>0) u=(float)((double)ex/mx);
                    else if(u<0) u=1;
                    if (my>0) v=(float)((double)ey/my);
                    else if(v<0) v=0;
                }
                x=ex; y=ey;
                verifyAnchor();
            }
            boolean cancel=rng.nextInt(4)==0;
            if(cancel) cancels++;
            send(new MotionEvent(cancel?CANCEL:UP,dx,dy));
            if(box!=null) check(!box.blocked,"Scroll not restored");
            check(drawnX()==x && drawnY()==y,"Jump on release");
            verifyAnchor();
        }

        void close() throws Exception {
            send(new MotionEvent(DOWN,5,7));
            subject.close();
            subject.close();
            check(box==null ? wm.removals==1 : box.removals==1 && !box.blocked,"Close during drag");
            check(!(boolean)touch.invoke(subject,image,new MotionEvent(MOVE,888,777)),"Late move accepted");
            verifyAnchor();
        }
    }

    static float coord() {
        return rng.nextBoolean()?EDGE[rng.nextInt(EDGE.length)] : rng.nextFloat()*2f-.5f;
    }
    static void runCase(int steps) throws Exception {
        Build.VERSION.SDK_INT=new int[]{29,30,33,35,36}[scenario%5];
        int w=320+rng.nextInt(2100),h=w+100+rng.nextInt(w+1);
        float d=DENSITY[rng.nextInt(DENSITY.length)];
        Fixture panel=new Fixture(true,PERCENT[rng.nextInt(PERCENT.length)],d);
        panel.set(coord(),coord());
        panel.layout(w,h,0,0); // An unmeasured preview must not destroy an incoming position.
        int pw=1+rng.nextInt(w),ph=1+rng.nextInt(h);
        panel.layout(w,h,pw,ph);
        panel.drag(steps);
        panel.layout(w,h,1,1);
        panel.layout(w,h,pw,ph);
        Fixture overlay=new Fixture(false,PERCENT[rng.nextInt(3)],d);
        overlay.transfer(panel);
        panel.close();
        int aw=w-rng.nextInt(72),ah=h-rng.nextInt(172);
        overlay.layout(w,h,aw,ah);
        overlay.drag(steps);
        int x=overlay.x,y=overlay.y;
        overlay.layout(h,w,ah,aw);
        overlay.layout(w,h,aw,ah);
        check(overlay.x==x && overlay.y==y,"Round trip orientation drift");
        overlay.layout(h,w,ah,aw);
        rotations+=3;
        overlay.drag(steps);
        Fixture resized=new Fixture(true,PERCENT[rng.nextInt(PERCENT.length)],d);
        resized.transfer(overlay);
        overlay.close();
        resized.layout(h,w,h-120,w-100);
        resized.drag(steps);
        resized.close();
    }
    public static void main(String[] args) throws Exception {
        seed=Long.parseLong(args[0]);
        int count=Integer.parseInt(args[1]),steps=Integer.parseInt(args[2]);
        rng=new Random(seed);
        touch=FaceBubble.class.getDeclaredMethod("touch",View.class,MotionEvent.class);
        touch.setAccessible(true);
        long start=System.nanoTime();
        for(scenario=0;scenario<count;scenario++) runCase(steps);
        System.out.printf(Locale.ROOT,
                "JVM mock stress PASS seed=%d cases=%d steps=%d moves=%d gestures=%d outliers=%d "+
                "pointerUps=%d cancels=%d layouts=%d rotations=%d transfers=%d checks=%d elapsed=%.3fs%n",
                seed,count,steps,moves,gestures,extremes,switches,cancels,layouts,rotations,transfers,
                checks,(System.nanoTime()-start)/1e9);
    }
}
