package cn.smallcircle.recorder;
import android.content.Context;
import android.widget.FrameLayout;
import android.view.MotionEvent;
import java.lang.reflect.*;
class PositionTest {
    static void set(FaceBubble b, String key, Object value) throws Exception {
        Field f = b.getClass().getDeclaredField(key);
        f.setAccessible(true);
        f.set(b,value);
    }
    public static void main(String[] args) throws Exception {
        FaceBubble b = new FaceBubble(new Context(),22,()->{},()->{});
        assert b.getU()==-1f && b.getV()==-1f;
        b.setPosition(.123f, .856f);
        assert b.getU()==.123f && b.getV()==.856f;
        b.setPosition(-1f, .75f);
        assert b.getU()==-1f && b.getV()==-1f;
        b.setPosition(2f, .04f);
        assert b.getU()==1f && b.getV()==.04f;
        b.setPosition(Float.NaN,Float.POSITIVE_INFINITY);
        assert b.getU()==-1f && b.getV()==-1f;
        Method drag = b.getClass().getDeclaredMethod("touch",android.view.View.class,MotionEvent.class);
        drag.setAccessible(true);
        FrameLayout box = new FrameLayout();
        set(b,"bubble",new FrameLayout());
        set(b,"host",box);
        set(b,"maxX",200);
        set(b,"maxY",400);
        drag.invoke(b,null,new MotionEvent(0,100,200));
        assert box.blocked;
        drag.invoke(b,null,new MotionEvent(2,150,500));
        assert b.getU()==.25f && b.getV()==.75f;
        drag.invoke(b,null,new MotionEvent(2,-1000,1000));
        assert b.getU()==0f && b.getV()==1f;
        drag.invoke(b,null,new MotionEvent(1,-1000,1000));
        assert !box.blocked;
        drag.invoke(b,null,new MotionEvent(0,25,35));
        drag.invoke(b,null,new MotionEvent(2,225,-365));
        assert b.getU()==1f && b.getV()==0f;
        drag.invoke(b,null,new MotionEvent(3,225,-365));
        assert !box.blocked;
        set(b,"maxY",0);
        drag.invoke(b,null,new MotionEvent(0,0,0));
        drag.invoke(b,null,new MotionEvent(2,-100,99));
        assert b.getU()==.5f && b.getV()==0f;
        System.out.println("Position and parent intercept unit tests passed (mock input)");
    }
}
