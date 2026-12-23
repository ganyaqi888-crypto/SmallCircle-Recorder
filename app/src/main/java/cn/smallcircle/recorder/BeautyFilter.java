package cn.smallcircle.recorder;

import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.util.Log;
import android.view.TextureView;
import android.view.View;

/** UI thread only. Operates on the front camera's own cropped view in both windows. */
final class BeautyFilter {
    private final View feed;
    private final TextureView preview;
    private int lastAmount;
    private float lastRadius;
    private boolean toneOnly;
    private Softener softener;

    BeautyFilter(View feed, TextureView preview) {
        this.feed = feed;
        this.preview = preview;
        toneOnly = Build.VERSION.SDK_INT < 33;
    }

    void apply(int amount, int diameter) {
        // Quantize to quarter pixels so moving a window never recreates a filter.
        float radius = Math.max(1f, Math.min(3f, Math.round(diameter / 50f) * .25f));
        if (amount == lastAmount && (amount == 0 || toneOnly || lastRadius == radius)) return;
        lastAmount = amount;
        lastRadius = radius;
        if (amount == 0) {
            if (Build.VERSION.SDK_INT >= 33 && softener != null) feed.setRenderEffect(null);
            if (toneOnly) preview.setLayerPaint(null);
            return;
        }
        float t = amount / 100f;
        if (Build.VERSION.SDK_INT >= 33 && !toneOnly) {
            try {
                if (softener == null) softener = new Softener();
                softener.apply(feed, t, radius);
                return;
            } catch (RuntimeException e) {
                // A rejected shader must not interrupt preview, either camera or a recording.
                Log.w("SmallCircle", "Using the compatibility tone filter", e);
                if (softener != null) feed.setRenderEffect(null);
                softener = null;
                toneOnly = true;
            }
        }
        // Android 10–12: TextureView composites this paint without a CPU frame copy.
        // Keep highlights near their original value while lifting dim midtones.
        float slope = 1f - .077f * t;
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(new float[] {
                slope, 0, 0, 0, 23f*t,
                0, slope, 0, 0, 21f*t,
                0, 0, slope, 0, 20f*t,
                0, 0, 0, 1, 0
        }));
        preview.setLayerPaint(paint);
    }

    private static final class Softener {
        private RuntimeShader shader;

        void apply(View feed, float strength, float radius) {
            if (Build.VERSION.SDK_INT < 33) throw new UnsupportedOperationException();
            if (shader == null) shader = new RuntimeShader(SOURCE);
            shader.setFloatUniform("strength", strength);
            shader.setFloatUniform("radius", radius);
            // RenderEffect captures the uniform values at creation, not on every frame.
            feed.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "camera"));
        }
    }

    // AGSL. The mask is a smooth chroma heuristic, not a face detector. Normalized
    // differences give dark and light tones a useful range. Work in opaque camera
    // RGB; transparent samples outside the layer never darken its edges.
    static final String SOURCE = """
            uniform shader camera;
            uniform float strength;
            uniform float radius;

            float4 tap(float2 p, float3 center) {
                float4 sampleColor = camera.eval(p);
                float3 rgb = sampleColor.rgb / max(sampleColor.a, 0.001);
                float3 delta = rgb - center;
                float distance2 = dot(delta, delta);
                float w = sampleColor.a * (1.0 - smoothstep(0.002, 0.041, distance2));
                return float4(rgb * w, w);
            }

            half4 main(float2 p) {
                float4 original = camera.eval(p);
                if (original.a < 0.001 || strength <= 0.0) return half4(original);
                float3 c = original.rgb / original.a;
                float y = dot(c, float3(0.299, 0.587, 0.114));
                float scale = 0.42 + 0.75 * y;
                float red = (c.r - y) / scale;
                float blue = (y - c.b) / scale;
                float skin = smoothstep(0.003, 0.042, red)
                           * (1.0 - smoothstep(0.25, 0.41, red))
                           * smoothstep(-0.025, 0.043, blue)
                           * (1.0 - smoothstep(0.29, 0.49, blue))
                           * smoothstep(0.035, 0.155, y)
                           * (1.0 - smoothstep(0.86, 0.985, y));

                float2 dx = float2(radius, 0.0);
                float2 dy = dx.yx;
                float4 total = float4(c, 1.0);
                total += tap(p + dx, c) + tap(p - dx, c);
                total += tap(p + dy, c) + tap(p - dy, c);
                total += tap(p + dx + dy, c) + tap(p - dx - dy, c);
                total += tap(p + dx - dy, c) + tap(p - dx + dy, c);
                total += tap(p + 2.0 * dx, c) + tap(p - 2.0 * dx, c);
                total += tap(p + 2.0 * dy, c) + tap(p - 2.0 * dy, c);

                // Similar colors contribute more. High-contrast details stay sharp.
                float soft = skin * strength * 0.91;
                float3 rgb = mix(c, total.rgb / total.a, soft);
                float lift = strength * (0.047 + 0.264 * skin);
                rgb += lift * rgb * (1.0 - rgb) * float3(1.00, 0.96, 0.94);
                return half4(clamp(rgb, 0.0, 1.0) * original.a, original.a);
            }
            """;
}
