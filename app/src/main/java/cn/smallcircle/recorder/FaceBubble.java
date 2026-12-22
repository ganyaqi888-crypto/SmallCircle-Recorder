package cn.smallcircle.recorder;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Size;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;

import java.util.Collections;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One main-thread instance per preview or recording. close() is terminal and idempotent. */
// Coordinates are always physical pixels from the left, including in RTL locales.
@android.annotation.SuppressLint("RtlHardcoded")
@SuppressWarnings("deprecation")
final class FaceBubble implements TextureView.SurfaceTextureListener, DisplayManager.DisplayListener {
    // Serialize camera teardown and setup, including the handoff from the Activity to the Service.
    private static final Executor CAMERA = new ThreadPoolExecutor(0, 1, 10L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), r -> new Thread(r, "FaceBubble-Camera"));
    private static final int TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final DisplayManager displays;
    private final int percent;
    private final Runnable onReady, onError;
    private final Runnable timeout = this::fail;
    private final View.OnLayoutChangeListener resize = (v,l,t,r,b,ol,ot,or,ob) -> layout();
    private WindowManager wm;
    private WindowManager.LayoutParams overlay;
    private Display display;
    private FrameLayout host, bubble;
    private TextureView preview;
    private Stream stream;
    private boolean ready, closed, attached;
    private int side, maxX, maxY, x, y, startX, startY;
    private float downX, downY;
    private float u = -1f, v = -1f;

    FaceBubble(Context context, int sizePercent, Runnable onReady, Runnable onError) {
        this.context = context;
        displays = context.getSystemService(DisplayManager.class);
        percent = Math.max(12, Math.min(50, sizePercent));
        this.onReady = onReady;
        this.onError = onError;
    }

    void show() { mount(null); }

    void showIn(FrameLayout box) { mount(box); }

    // Store fractions of the available travel, not pixels in the smaller preview.
    // A negative coordinate keeps the default top-right inset on both axes.
    void setPosition(float u, float v) {
        if (u >= 0f && v >= 0f) {
            this.u = Math.min(1f, u);
            this.v = Math.min(1f, v);
        } else {
            this.u = this.v = -1f;
        }
    }

    float getU() { return u; }
    float getV() { return v; }

    private void mount(FrameLayout box) {
        if (closed || bubble != null) return;
        try {
            if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || (box == null && !Settings.canDrawOverlays(context))) {
                fail();
                return;
            }
            host = box;
            display = (box != null && box.getDisplay() != null) ? box.getDisplay()
                    : displays.getDisplay(Display.DEFAULT_DISPLAY);
            Context ui = host != null ? host.getContext() : context;
            if (box == null && Build.VERSION.SDK_INT >= 30)
                ui = context.createDisplayContext(display).createWindowContext(TYPE, null);
            wm = ui.getSystemService(WindowManager.class);
            bubble = new FrameLayout(ui) {
                @Override public boolean performClick() {
                    super.performClick();
                    if (closed) return false;
                    // Offer a discrete move for users navigating by accessibility actions.
                    boolean right = x > maxX / 2, bottom = y > maxY / 2;
                    u = bottom ? 0f : 1f;
                    v = right ? 1f : 0f;
                    FaceBubble.this.layout();
                    return true;
                }
                // Touch input only drags. Reserve discrete activation for accessibility
                // services, so a tap at the end of a drag can never move the circle again.
                @android.annotation.SuppressLint("ClickableViewAccessibility")
                @Override public boolean onTouchEvent(MotionEvent e) {
                    return touch(this,e);
                }
            };
            bubble.setContentDescription("前置摄像头，按住拖动");
            bubble.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    o.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            });
            bubble.setClipToOutline(true);
            bubble.setBackgroundColor(0xFF29323E);
            GradientDrawable rim = new GradientDrawable();
            rim.setShape(GradientDrawable.OVAL);
            rim.setColor(Color.TRANSPARENT);
            rim.setStroke(dp(2), Color.WHITE);
            bubble.setForeground(rim);
            preview = new TextureView(ui);
            preview.setSurfaceTextureListener(this);
            bubble.addView(preview, new FrameLayout.LayoutParams(-1, -1));
            bubble.setClickable(true);
            main.postDelayed(timeout, 8000);
            displays.registerDisplayListener(this, main);
            if (host != null) {
                host.addOnLayoutChangeListener(resize);
                bubble.setElevation(dp(3));
                layout();
                host.addView(bubble, new FrameLayout.LayoutParams(side, side, Gravity.LEFT | Gravity.TOP));
            } else {
                int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
                overlay = new WindowManager.LayoutParams(1, 1, TYPE, flags, PixelFormat.TRANSLUCENT);
                overlay.gravity = Gravity.TOP | Gravity.LEFT;
                overlay.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
                if (Build.VERSION.SDK_INT >= 30) {
                    overlay.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    overlay.setFitInsetsIgnoringVisibility(true);
                }
                layout();
                wm.addView(bubble, overlay);
            }
            attached = true;
            bubble.post(this::layout);
        } catch (RuntimeException e) { fail(); }
    }

    private int dp(int n) {
        return Math.round(n * context.getResources().getDisplayMetrics().density);
    }

    static int diameter(int shortSide, int percent, int minTouch, int width, int height) {
        int wanted = Math.max(minTouch, Math.round(shortSide * percent / 100f));
        // A preview container may not have received its first layout yet.
        return (width > 0 && height > 0) ? Math.min(wanted, Math.min(width, height)) : wanted;
    }

    static int clamp(int position, int maximum) {
        return Math.max(0, Math.min(position, maximum));
    }

    // TOP | LEFT positions are relative to the usable frame, not the whole display.
    private void layout() {
        if (closed || bubble == null) return;
        Point screen = new Point();
        display.getRealSize(screen);
        int width, height;
        if (host != null) {
            width = host.getWidth() - host.getPaddingLeft() - host.getPaddingRight();
            height = host.getHeight() - host.getPaddingTop() - host.getPaddingBottom();
        } else if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = wm.getCurrentWindowMetrics();
            Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            width = metrics.getBounds().width() - bars.left - bars.right;
            height = metrics.getBounds().height() - bars.top - bars.bottom;
        } else {
            Rect frame = new Rect();
            if (bubble.isAttachedToWindow()) bubble.getWindowVisibleDisplayFrame(frame);
            width = frame.isEmpty() ? screen.x : frame.width();
            height = frame.isEmpty() ? screen.y - dp(72) : frame.height();
        }
        side = diameter(Math.min(screen.x, screen.y), percent, dp(48), width, height);
        maxX = Math.max(0, width - side);
        maxY = Math.max(0, height - side);
        if (overlay != null) {
            overlay.width = overlay.height = side;
        } else if (attached && bubble.getLayoutParams().width != side) {
            bubble.setLayoutParams(new FrameLayout.LayoutParams(side, side, Gravity.LEFT | Gravity.TOP));
        }
        place(u < 0f ? maxX - dp(14) : Math.round(u * maxX),
                v < 0f ? Math.min(maxY / 2, dp(14)) : Math.round(v * maxY));
        transform();
    }

    private boolean touch(View view, MotionEvent e) {
        if (closed) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (host != null) host.requestDisallowInterceptTouchEvent(true);
                downX = e.getRawX(); downY = e.getRawY();
                startX = x; startY = y;
                break;
            case MotionEvent.ACTION_MOVE:
                int oldX = x, oldY = y;
                place(startX + Math.round(e.getRawX() - downX), startY + Math.round(e.getRawY() - downY));
                if (x != oldX || y != oldY) {
                    // A tight preview can leave no travel on one axis. Preserve any
                    // existing choice on that axis until the next size change.
                    u = maxX > 0 ? (float) x / maxX : (u < 0f ? 1f : u);
                    v = maxY > 0 ? (float) y / maxY : (v < 0f ? 0f : v);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getActionIndex() == 0 && e.getPointerCount() > 1) {
                    downX = e.getRawX(1); downY = e.getRawY(1);
                    startX = x; startY = y;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (host != null) host.requestDisallowInterceptTouchEvent(false);
                break;
        }
        return true;
    }

    private void place(int left, int top) {
        x = clamp(left, maxX);
        y = clamp(top, maxY);
        if (host != null) {
            bubble.setTranslationX(x);
            bubble.setTranslationY(y);
        } else {
            overlay.x = x; overlay.y = y;
            if (attached) {
                try { wm.updateViewLayout(bubble, overlay); }
                catch (RuntimeException e) { main.post(this::fail); }
            }
        }
    }

    @Override public void onDisplayChanged(int id) {
        if (!closed && id == display.getDisplayId()) layout();
    }
    @Override public void onDisplayRemoved(int id) {
        if (!closed && id == display.getDisplayId()) fail();
    }
    @Override public void onDisplayAdded(int id) {}

    private void transform() {
        if (closed || stream == null || stream.size == null) return;
        // Camera2 applies the sensor transform and the default front-camera mirror to
        // SurfaceTexture. Restore its aspect ratio before compensating for display rotation.
        boolean swap = stream.sensor % 180 != 0;
        Size size = stream.size;
        float w = swap ? size.getHeight() : size.getWidth();
        float h = swap ? size.getWidth() : size.getHeight();
        float center = side / 2f;
        Matrix matrix = new Matrix();
        matrix.setScale(w / Math.min(w,h), h / Math.min(w,h), center, center);
        matrix.postRotate(-90f * display.getRotation(), center, center);
        preview.setTransform(matrix);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        if (closed) return;
        stopStream();
        stream = new Stream(texture);
        CAMERA.execute(stream::open);
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        if (stream != null && stream.texture == texture) {
            stream.resetBufferSize();
            transform();
        }
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        if (closed || stream == null || stream.texture != texture || stream.started
                || texture.getTimestamp() <= 0) return;
        stream.started = true;
        main.removeCallbacks(timeout);
        if (!ready) {
            ready = true;
            // Never remove a window in the middle of TextureView's draw traversal.
            main.post(() -> { if (!closed) onReady.run(); });
        }
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        if (stream != null && stream.texture == texture) {
            stopStream();
            if (!closed) {
                main.removeCallbacks(timeout);
                main.postDelayed(timeout, 8000);
            }
        }
        // Let the serial camera queue finish releasing its Surface first.
        CAMERA.execute(texture::release);
        return false;
    }

    private void stopStream() {
        if (stream == null) return;
        stream.stopped = true;
        CAMERA.execute(stream::release);
        stream = null;
    }

    private void fail() {
        if (closed) return;
        close();
        onError.run();
    }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        stopStream();
        if (displays != null) displays.unregisterDisplayListener(this);
        if (host != null) {
            host.requestDisallowInterceptTouchEvent(false);
            host.removeOnLayoutChangeListener(resize);
        }
        if (attached) {
            attached = false;
            if (host != null) host.removeView(bubble);
            else try { wm.removeView(bubble); } catch (IllegalArgumentException ignored) {}
        }
    }

    private static Size chooseSize(Size[] sizes) {
        // A small live circle does not need a full-resolution photo stream.
        Size best = null;
        long penalty = Long.MAX_VALUE;
        if (sizes != null) for (Size s : sizes) {
            long score = Math.abs(s.getWidth() - 640L) + Math.abs(s.getHeight() - 480L) * 2;
            if (score < penalty) { best = s; penalty = score; }
        }
        return best;
    }

    private final class Stream extends CameraDevice.StateCallback {
        final SurfaceTexture texture;
        private volatile boolean stopped;
        private volatile Size size;
        private int sensor;
        private boolean started;
        private CameraDevice device;
        private CameraCaptureSession session;
        private Surface target;

        Stream(SurfaceTexture texture) { this.texture = texture; }

        private void error() {
            main.post(() -> { if (stream == this) fail(); });
        }

        private void resetBufferSize() {
            Size s = size;
            if (s != null && !stopped) texture.setDefaultBufferSize(s.getWidth(), s.getHeight());
        }

        void open() {
            if (stopped) return;
            try {
                CameraManager manager = context.getSystemService(CameraManager.class);
                for (String id : manager.getCameraIdList()) {
                    CameraCharacteristics c = manager.getCameraCharacteristics(id);
                    if (!Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT)
                            .equals(c.get(CameraCharacteristics.LENS_FACING))) continue;
                    StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if (map == null) continue;
                    Integer angle = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensor = angle == null ? 0 : angle;
                    size = chooseSize(map.getOutputSizes(SurfaceTexture.class));
                    if (size == null) continue;
                    if (stopped) return;
                    resetBufferSize();
                    target = new Surface(texture);
                    main.post(() -> { if (stream == this) transform(); });
                    if (!stopped && context.checkSelfPermission(Manifest.permission.CAMERA)
                            == PackageManager.PERMISSION_GRANTED) {
                        manager.openCamera(id, CAMERA, this);
                        return;
                    }
                    break;
                }
            } catch (CameraAccessException | RuntimeException ignored) {}
            error();
        }

        @Override public void onOpened(CameraDevice camera) {
            if (stopped) { camera.close(); return; }
            device = camera;
            try {
                OutputConfiguration output = new OutputConfiguration(target);
                if (Build.VERSION.SDK_INT >= 33) output.setMirrorMode(OutputConfiguration.MIRROR_MODE_AUTO);
                camera.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                        Collections.singletonList(output), CAMERA, new CameraCaptureSession.StateCallback() {
                    @Override public void onConfigured(CameraCaptureSession s) {
                        if (stopped) { s.close(); return; }
                        session = s;
                        try {
                            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                            req.addTarget(target);
                            s.setRepeatingRequest(req.build(), null, main);
                        } catch (CameraAccessException | RuntimeException e) { error(); }
                    }
                    @Override public void onConfigureFailed(CameraCaptureSession s) { error(); }
                }));
            } catch (CameraAccessException | RuntimeException e) { error(); }
        }
        @Override public void onDisconnected(CameraDevice camera) { camera.close(); error(); }
        @Override public void onError(CameraDevice camera, int code) { camera.close(); error(); }
        void release() {
            try { if (session != null) session.close(); } catch (RuntimeException ignored) {}
            try { if (device != null) device.close(); } catch (RuntimeException ignored) {}
            if (target != null) target.release();
        }
    }
}
