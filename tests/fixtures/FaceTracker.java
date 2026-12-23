package cn.smallcircle.recorder;

import android.view.TextureView;
import java.util.function.Consumer;

/** Compile-only substitute for the on-device detector in the JVM settings tests. */
final class FaceTracker {
    FaceTracker(TextureView preview, Consumer<FaceGeometry> callback) {}
    void start() {}
    void stop() {}
    void close() {}
    void reset() {}
    void frame() {}
    void setEnabled(boolean enabled) {}
}
