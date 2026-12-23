package cn.smallcircle.recorder;

import android.graphics.Bitmap;
import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.TextureView;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;
import java.util.List;
import java.util.function.Consumer;

/**
 * Samples only the visible selfie texture, before its parent's RenderEffect.
 * All state and ML Kit result callbacks run on main. Detection itself is asynchronous.
 * There is one in-flight inference at most, never a queue of stale frames.
 */
final class FaceTracker {
    private static final int SIZE = 384;
    private static final int PERIOD_MS = 92, EXPIRY_MS = 280;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextureView preview;
    private final SelfieSample crop = new SelfieSample();
    private final Consumer<FaceGeometry> listener;
    private FaceDetector detector;
    private Bitmap input;
    private FaceGeometry pose = FaceGeometry.NONE;
    private boolean enabled, busy, scheduled, closed;
    private long next, generation;
    private final Runnable sample = this::sample;
    private final Runnable expire = () -> publish(FaceGeometry.NONE);

    FaceTracker(TextureView preview, Consumer<FaceGeometry> listener) {
        this.preview = preview;
        this.listener = listener;
    }

    void setEnabled(boolean value) {
        if (closed || value == enabled) return;
        enabled = value;
        reset();
        if (!enabled && !busy) release();
    }

    void reset() {
        ++generation;
        main.removeCallbacks(sample);
        main.removeCallbacks(expire);
        scheduled = false;
        next = 0;
        publish(FaceGeometry.NONE);
    }

    void frame() {
        if (!enabled || closed || busy || scheduled || SystemClock.uptimeMillis() < next) return;
        scheduled = true;
        // Do not read back pixels inside TextureView's draw traversal.
        main.post(sample);
    }

    private void sample() {
        scheduled = false;
        if (!enabled || closed || busy || !preview.isAvailable()) return;
        long stamp = generation;
        long at = SystemClock.uptimeMillis();
        next = at + PERIOD_MS;
        try {
            if (detector == null) {
                FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .setMinFaceSize(.22f).build();
                detector = FaceDetection.getClient(options);
            }
            if (input == null) input = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            busy = true;
            if (crop.read(preview, input) == null) {
                busy = false;
                publish(FaceGeometry.NONE);
                return;
            }
            detector.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener(task -> {
                busy = false;
                if (!closed && enabled && stamp == generation) {
                    if (task.isSuccessful()) {
                        long age = SystemClock.uptimeMillis() - at;
                        FaceGeometry measured = age < EXPIRY_MS ? landmarks(task.getResult()) : FaceGeometry.NONE;
                        publish(pose.blend(measured, .72f));
                        main.removeCallbacks(expire);
                        if (pose.valid()) main.postDelayed(expire, EXPIRY_MS - age);
                    } else {
                        next = SystemClock.uptimeMillis() + 1200;
                        publish(FaceGeometry.NONE);
                    }
                }
                if (closed || !enabled) release();
            });
        } catch (RuntimeException | LinkageError e) {
            busy = false;
            next = SystemClock.uptimeMillis() + 3000;
            Log.w("SmallCircle", "Face tracking temporarily unavailable", e);
            publish(FaceGeometry.NONE);
            release();
        }
    }

    private static PointF point(Face face, int type) {
        FaceLandmark landmark = face.getLandmark(type);
        return landmark == null ? null : landmark.getPosition();
    }

    private static FaceGeometry landmarks(List<Face> faces) {
        if (faces == null || faces.size() != 1) return FaceGeometry.NONE;
        Face f = faces.get(0);
        if (Math.abs(f.getHeadEulerAngleY()) > 27f || Math.abs(f.getHeadEulerAngleX()) > 29f)
            return FaceGeometry.NONE;
        PointF a = point(f, FaceLandmark.LEFT_EYE), b = point(f, FaceLandmark.RIGHT_EYE);
        PointF left = point(f, FaceLandmark.MOUTH_LEFT), right = point(f, FaceLandmark.MOUTH_RIGHT);
        if (a == null || b == null || left == null || right == null) return FaceGeometry.NONE;
        return FaceGeometry.of(a.x/SIZE, a.y/SIZE, b.x/SIZE, b.y/SIZE,
                (left.x + right.x) / (2*SIZE), (left.y + right.y) / (2*SIZE));
    }

    private void publish(FaceGeometry value) {
        if (pose == value) return;
        pose = value;
        if (!closed) listener.accept(value);
    }

    void close() {
        closed = true;
        enabled = false;
        reset();
        if (!busy) release();
    }

    private void release() {
        crop.release();
        if (detector != null) {
            try { detector.close(); } catch (RuntimeException | LinkageError ignored) {}
            detector = null;
        }
        if (input != null) {
            input.recycle();
            input = null;
        }
    }
}
