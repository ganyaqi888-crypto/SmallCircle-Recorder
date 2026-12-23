package cn.smallcircle.recorder;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.widget.FrameLayout;

import java.util.Set;
import java.util.function.BooleanSupplier;

/** One preview or recording. Lens indices are always front=0, rear=1. */
final class CameraGroup {
    private final Context context;
    private final int mode;
    private final int[] sizes;
    private final float[] positions;
    private final Runnable ready, error, pause, resume, stop;
    private final BooleanSupplier isPaused;
    private final FaceBubble[] windows = new FaceBubble[2];
    private final float[] zoom = {1f, 1f};
    private BeautySettings beauty = BeautySettings.OFF;
    private int readyMask, touchedMask;
    private boolean calledReady, mounted, positioned;
    private volatile boolean closed;
    private Runnable resize;

    // Accessed only on FaceBubble's serial camera executor.
    private String[] ids;
    private final Runnable[] configure = new Runnable[2];

    CameraGroup(Context c, int mode, int[] sizes, float[] positions, Runnable ready,
                Runnable error, Runnable pause, Runnable resume, Runnable stop, BooleanSupplier isPaused) {
        this.context = c;
        this.mode = mode;
        this.sizes = sizes == null || sizes.length < 2 ? new int[]{22,22} : sizes;
        this.positions = positions == null || positions.length < 4 ? new float[]{-1,-1,-1,-1} : positions;
        this.ready = ready;
        this.error = error;
        this.pause = pause;
        this.resume = resume;
        this.stop = stop;
        this.isPaused = isPaused;
    }

    static boolean supportsDual(Context c) {
        if (Build.VERSION.SDK_INT < 30) return false;
        try { return select(c.getSystemService(CameraManager.class),3) != null; }
        catch (CameraAccessException | RuntimeException ignored) { return false; }
    }

    private static String[] select(CameraManager manager, int mode) throws CameraAccessException {
        if (mode == 3 && Build.VERSION.SDK_INT < 30) return null;
        String[] available = manager.getCameraIdList();
        if (mode != 3) return pair(manager, available, null, mode);
        if (Build.VERSION.SDK_INT >= 30) {
            for (Set<String> combination : manager.getConcurrentCameraIds()) {
                String[] selected = pair(manager, available, combination, mode);
                if (selected != null) return selected;
            }
        }
        return null;
    }

    private static String[] pair(CameraManager manager, String[] available, Set<String> permitted,
                                 int mode) throws CameraAccessException {
        String[] result = new String[2];
        int found = 0;
        for (String id : available) {
            if (permitted != null && !permitted.contains(id)) continue;
            Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing == null) continue;
            int i;
            if (facing == CameraCharacteristics.LENS_FACING_FRONT) i = 0;
            else if (facing == CameraCharacteristics.LENS_FACING_BACK) i = 1;
            else continue;
            int bit = 1 << i;
            if ((bit & mode) != 0 && result[i] == null) {
                result[i] = id;
                found |= bit;
                if (found == mode) return result;
            }
        }
        return null;
    }

    String cameraId(CameraManager manager, int index) throws CameraAccessException {
        if (closed) return null;
        if (ids == null) ids = select(manager,mode);
        return ids == null ? null : ids[index];
    }

    // Concurrent cameras must both be open BEFORE creating either capture session.
    void opened(int index, Runnable start) {
        if (closed) return;
        if (!dual()) { start.run(); return; }
        configure[index] = start;
        if (configure[0] == null || configure[1] == null) return;
        Runnable front = configure[0], rear = configure[1];
        configure[0] = configure[1] = null;
        front.run();
        if (!closed) rear.run();
    }

    boolean dual() { return mode == 3; }
    boolean trackingFace() { return !closed && windows[0] != null && windows[0].trackingFace(); }
    boolean brightnessOnly() { return !closed && windows[0] != null && windows[0].brightnessOnly(); }

    void setSizePreset(int percent) {
        if(closed)return;
        for(FaceBubble window:windows) if(window!=null) window.setPercent(percent);
        positioned=false;
        initialLayout();
    }

    void indicatePaused(boolean paused) {
        boolean first=true;
        for(FaceBubble window:windows) if(window!=null) {
            window.indicatePaused(paused,first);
            first=false;
        }
    }

    void setResizeListener(Runnable listener) {resize=listener;}
    void onPreviewResize() {if(!closed && resize!=null)resize.run();}

    // Keep the value even while the camera service is waiting for its first surface.
    void setBeauty(BeautySettings settings) {
        if (closed || (mode != 1 && mode != 3)) return;
        beauty = settings == null ? BeautySettings.OFF : settings;
        if (windows[0] != null) windows[0].setBeauty(beauty);
    }

    void setZoomRatios(float[] ratios) {
        if (closed || ratios == null) return;
        for (int i=0;i<2 && i<ratios.length;i++) {
            zoom[i] = ratios[i] >= 1f ? Math.min(3f,ratios[i]) : 1f;
            if (windows[i] != null) windows[i].setZoomRatio(zoom[i]);
        }
    }

    void show() { mount(null); }
    void showIn(FrameLayout box) {
        if (box == null) { fail(); return; }
        mount(box);
    }

    private void mount(FrameLayout box) {
        if (mounted || closed) return;
        mounted = true;
        if (mode < 1 || mode > 3 || (dual() && Build.VERSION.SDK_INT < 30)) {
            fail();
            return;
        }
        for (int i=0;i<2 && !closed;i++) {
            final int index = i;
            if ((mode & (1 << i)) == 0) continue;
            FaceBubble b = new FaceBubble(context,sizes[i] > 0 ? sizes[i] : 22,
                    () -> frameReady(index),this::fail);
            windows[i] = b;
            b.bind(this,i);
            b.setPosition(positions[i*2],positions[i*2+1]);
            b.setZoomRatio(zoom[i]);
            if (i == 0) b.setBeauty(beauty);
            if (box == null) {
                b.show();
                if (!closed && pause != null && resume != null && stop != null && isPaused != null)
                    b.controls(pause,resume,stop,isPaused);
            } else b.showIn(box);
        }
    }

    void changed(int i, int percent, float u, float v) {
        sizes[i] = percent;
        positions[2*i] = u;
        positions[2*i+1] = v;
    }

    // Some devices split a two-finger touch across two overlay windows.
    boolean beginTouch(int i) {
        touchedMask |= 1 << i;
        if (touchedMask != 3) return true;
        for (FaceBubble b : windows) if (b != null) b.cancelHold();
        return false;
    }

    void endTouch(int i) { touchedMask &= ~(1 << i); }

    void initialLayout() {
        if (!dual() || positioned || closed || windows[0]==null || windows[1]==null
                || !windows[0].measured() || !windows[1].measured()) return;
        positioned = true;
        windows[1].separateFrom(windows[0]);
    }

    private void frameReady(int i) {
        if (closed || calledReady) return;
        readyMask |= 1 << i;
        if (readyMask == mode) {
            calledReady = true;
            if (ready != null) ready.run();
        }
    }

    private void fail() {
        if (closed) return;
        close();
        if (error != null) error.run();
    }

    void close() {
        if (closed) return;
        closed = true;
        for (FaceBubble b : windows) if (b != null) b.close();
    }
}
