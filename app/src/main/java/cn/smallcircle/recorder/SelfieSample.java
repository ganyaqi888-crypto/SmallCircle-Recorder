package cn.smallcircle.recorder;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.TextureView;

/**
 * HWUI readback applies the sensor/window transform but skips the TextureView layer
 * transform. Reproduce the preview's crop, display rotation and zoom on a square
 * sample before detecting faces. Leave the original sensor mirroring intact.
 */
final class SelfieSample {
    private final Matrix crop = new Matrix();
    private final Paint bilinear = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap raw;

    Bitmap read(TextureView preview, Bitmap input) {
        int w = preview.getWidth(), h = preview.getHeight();
        if (w <= 0 || h <= 0) return null;
        int target = input.getWidth();
        if (raw == null) raw = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888);
        // With an unavailable buffer getBitmap may leave the previous pixels untouched.
        raw.eraseColor(0);
        if (preview.getBitmap(raw) == null) return null;
        preview.getTransform(crop);
        crop.preScale(w / (float) target, h / (float) target);
        crop.postScale(target / (float) w, target / (float) h);
        input.eraseColor(0);
        Canvas canvas = new Canvas(input);
        canvas.drawBitmap(raw, crop, bilinear);
        canvas.setBitmap(null);
        return input;
    }

    void release() {
        if (raw != null) raw.recycle();
        raw = null;
    }
}
