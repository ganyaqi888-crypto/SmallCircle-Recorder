package cn.smallcircle.recorder;

import android.os.Handler;
import java.util.function.BooleanSupplier;

/** A hold on a paused session resumes only on release. A three-second hold always stops. */
final class HoldGesture {
    private final Handler handler;
    private final Runnable pause, resume, stop;
    private final BooleanSupplier isPaused;
    private final int slop;
    private final Runnable atTwo = this::pauseIfRunning, atThree = this::finish;
    private boolean armed, pausedAtDown, requestedPause;
    private long down;

    HoldGesture(Handler h,int slop,Runnable pause,Runnable resume,Runnable stop,BooleanSupplier isPaused) {
        handler=h; this.slop=slop;
        this.pause=pause; this.resume=resume; this.stop=stop; this.isPaused=isPaused;
    }

    void begin(long eventTime) {
        cancel();
        down=eventTime;
        pausedAtDown=isPaused.getAsBoolean();
        requestedPause=false;
        armed=true;
        if (!pausedAtDown) handler.postAtTime(atTwo,down+2000L);
        handler.postAtTime(atThree,down+3000L);
    }

    boolean stationary(float dx,float dy) {
        if (armed && dx*dx+dy*dy > slop*slop) cancel();
        return armed;
    }

    private void pauseIfRunning() {
        if (armed && !pausedAtDown && !requestedPause && !isPaused.getAsBoolean()) {
            requestedPause=true;
            pause.run();
        }
    }

    private void finish() {
        if (!armed) return;
        cancel();
        stop.run();
    }

    void release(long eventTime) {
        if (!armed) return;
        long elapsed=eventTime-down;
        if (elapsed>=3000) { finish(); return; }
        boolean shouldResume=pausedAtDown && elapsed>=2000 && isPaused.getAsBoolean();
        if (elapsed>=2000) pauseIfRunning();
        cancel();
        if (shouldResume) resume.run();
    }

    void cancel() {
        if (!armed) return;
        armed=false;
        handler.removeCallbacks(atTwo);
        handler.removeCallbacks(atThree);
    }
}
