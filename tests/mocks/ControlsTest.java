package cn.smallcircle.recorder;

import android.content.Context;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Handler;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;

/** Synthetic events and controlled time. No actual camera or Android window is opened. */
final class ControlsTest {
    private static final CameraManager manager = new CameraManager();
    private static final Context context = new Context() {
        @Override public <T> T getSystemService(Class<T> c) {
            return c==CameraManager.class ? c.cast(manager) : null;
        }
    };

    private static void cameras() throws Exception {
        Build.VERSION.SDK_INT=36;
        assert !CameraGroup.supportsDual(context);
        manager.concurrent.add(new HashSet<>(Arrays.asList("rear0","rear2")));
        manager.concurrent.add(new HashSet<>(Arrays.asList("external","front1")));
        assert !CameraGroup.supportsDual(context);
        manager.concurrent.add(new HashSet<>(Arrays.asList("rear2","front1")));
        assert CameraGroup.supportsDual(context);
        Build.VERSION.SDK_INT=29;
        assert !CameraGroup.supportsDual(context);
        Build.VERSION.SDK_INT=30;
        Method ready=CameraGroup.class.getDeclaredMethod("frameReady",int.class);
        Method failure=CameraGroup.class.getDeclaredMethod("fail");
        ready.setAccessible(true); failure.setAccessible(true);
        for (int mode=1;mode<=3;mode++) for(int first=0;first<=1;first++) {
            StringBuilder events=new StringBuilder();
            CameraGroup g=new CameraGroup(context,mode,null,null,
                    ()->events.append('R'),()->events.append('E'),null,null,null,null);
            if ((mode&1)!=0) assert g.cameraId(manager,0).equals("front1");
            if ((mode&2)!=0) assert g.cameraId(manager,1).equals(mode==3?"rear2":"rear0");
            if(mode==3) {
                g.opened(first,()->events.append('X'));
                assert events.length()==0;
                g.opened(1-first,()->events.append('Y'));
                assert events.toString().equals(first==0?"XY":"YX");
                events.setLength(0);
                ready.invoke(g,first); ready.invoke(g,first);
                assert events.length()==0;
                ready.invoke(g,1-first);
            } else ready.invoke(g,mode-1);
            ready.invoke(g,first);
            assert events.toString().equals("R");
            failure.invoke(g); failure.invoke(g);
            ready.invoke(g,1-first);
            g.opened(first,()->events.append('!'));
            g.close();
            assert events.toString().equals("RE");
        }
    }

    private static void holds() {
        for (boolean paused : new boolean[]{false,true}) {
            for (int elapsed : new int[]{0,1999,2000,2001,2999,3000,3001,9000}) {
                Handler clock=new Handler(null);
                StringBuilder events=new StringBuilder();
                HoldGesture h=new HoldGesture(clock,10,()->events.append('P'),()->events.append('R'),
                        ()->events.append('S'),()->paused);
                h.begin(570);
                assert h.stationary(6,8);
                clock.advance(570+elapsed);
                String before = elapsed<2000?"":paused?"":"P";
                if (elapsed>=3000) before+="S";
                assert events.toString().equals(before);
                h.release(570+elapsed);
                clock.advance(50000);
                String after = before+(paused && elapsed>=2000 && elapsed<3000?"R":"");
                assert events.toString().equals(after);
                events.setLength(0);
                h.begin(60000);
                assert !h.stationary(8,8);
                clock.advance(65000);
                h.release(65000);
                assert events.length()==0;
            }
        }
    }

    private static void dispatch() throws Exception {
        int[] sizes={22,22};
        float[] position={-1,-1,-1,-1};
        CameraGroup g=new CameraGroup(context,3,sizes,position,null,null,null,null,null,null);
        FaceBubble b=new FaceBubble(context,22,()->{},()->{});
        b.bind(g,0);
        FrameLayout image=new FrameLayout(),box=new FrameLayout();
        box.width=1000; box.height=2000;
        Display display=new Display();
        display.width=1000; display.height=2000;
        PositionTest.set(b,"display",display); PositionTest.set(b,"host",box);
        PositionTest.set(b,"bubble",image); PositionTest.set(b,"attached",true);
        b.setPosition(.5f,.5f);
        b.onDisplayChanged(4);
        Method touch=FaceBubble.class.getDeclaredMethod("touch",View.class,MotionEvent.class);
        touch.setAccessible(true);
        touch.invoke(b,image,new MotionEvent(0,120,120));
        touch.invoke(b,image,new MotionEvent(5,120,120).withSecond(220,120));
        for(int i=0;i<10000;i++) {
            int spread=i%300+1;
            touch.invoke(b,image,new MotionEvent(2,120,120).withSecond(120+spread,120));
            int expected=Math.max(12,Math.min(50,(22*spread+50)/100));
            assert sizes[0]==expected && sizes[1]==22;
            assert image.getLayoutParams().width==expected*10;
            assert image.left==500-expected*5 && image.top==1000-expected*5;
            assert position[0]==.5f && position[1]==.5f && position[2]==-1;
        }
        float oldX=image.left,oldY=image.top;
        touch.invoke(b,image,new MotionEvent(0,120,120,320,200));
        touch.invoke(b,image,new MotionEvent(2,320,200));
        assert oldX==image.left && oldY==image.top;
        touch.invoke(b,image,new MotionEvent(1,320,200));
        assert !box.blocked;
        // Simulate the recording controls without a real WindowManager.
        PositionTest.set(b,"host",null);
        Handler clock=new Handler(null);
        Runnable unexpected=()->{throw new AssertionError("Hold fired after cancellation");};
        PositionTest.set(b,"hold",new HoldGesture(clock,10,unexpected,unexpected,unexpected,()->false));
        touch.invoke(b,image,new MotionEvent(0,0,0).at(1));
        touch.invoke(b,image,new MotionEvent(3,0,0).at(1100));
        clock.advance(5000);
        touch.invoke(b,image,new MotionEvent(0,0,0).at(5500));
        touch.invoke(b,image,new MotionEvent(5,0,0).withSecond(10,0));
        clock.advance(9000);
        touch.invoke(b,image,new MotionEvent(0,0,0).at(10000));
        PositionTest.set(b,"attached",false);
        b.close();
        clock.advance(15000);
    }

    private static void separation() throws Exception {
        java.lang.reflect.Field windows=CameraGroup.class.getDeclaredField("windows");
        windows.setAccessible(true);
        for (int[] frame : new int[][]{{1080,2400},{2400,1080},{620,290},{290,620},{200,200}}) {
            for(float start : new float[]{-1f,0,.5f,1}) {
                CameraGroup g=new CameraGroup(context,3,null,null,null,null,null,null,null,null);
                FaceBubble[] pair=(FaceBubble[])windows.get(g);
                FrameLayout[] image={new FrameLayout(),new FrameLayout()};
                FrameLayout box=new FrameLayout();
                box.width=frame[0]; box.height=frame[1];
                Display display=new Display();
                display.width=1080;display.height=2400;
                Handler clock=new Handler(null);
                Runnable unexpected=()->{throw new AssertionError("Overlapping holds fired");};
                for(int i=0;i<2;i++) {
                    FaceBubble b=new FaceBubble(context,50,unexpected,unexpected);
                    pair[i]=b;
                    b.bind(g,i);
                    b.setPosition(start,start);
                    PositionTest.set(b,"display",display); PositionTest.set(b,"host",box);
                    PositionTest.set(b,"bubble",image[i]); PositionTest.set(b,"attached",true);
                    b.onDisplayChanged(4);
                    HoldGesture hold=new HoldGesture(clock,10,unexpected,unexpected,unexpected,()->false);
                    PositionTest.set(b,"hold",hold);
                    if(g.beginTouch(i)) hold.begin(100);
                }
                clock.advance(5000);
                int side=image[0].getLayoutParams().width;
                assert Math.abs(image[0].left-image[1].left)>=side ||
                        Math.abs(image[0].top-image[1].top)>=side;
                g.close();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        cameras(); holds(); dispatch(); separation();
        System.out.println("Mock concurrency, ready/error barriers, hold thresholds and 10000 pinch moves passed");
    }
}
