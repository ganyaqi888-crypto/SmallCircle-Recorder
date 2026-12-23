package cn.smallcircle.recorder;

import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.util.Log;
import android.view.TextureView;
import android.view.View;

/** UI thread only. The shader is scoped to the front camera's inner view. */
final class BeautyFilter {
    private final View feed;
    private final TextureView preview;
    private BeautySettings settings = BeautySettings.OFF;
    private FaceGeometry pose = FaceGeometry.NONE;
    private int side;
    private boolean toneOnly, closed;
    private Softener softener;
    private FaceTracker tracker;

    BeautyFilter(View feed, TextureView preview) {
        this.feed = feed;
        this.preview = preview;
        toneOnly = Build.VERSION.SDK_INT < 33;
    }

    void apply(BeautySettings value, int diameter) {
        if (closed || (settings.equals(value) && side == diameter)) return;
        if (!settings.enabled() && !value.enabled()) return;
        settings = value;
        side = Math.max(1, diameter);
        if (!toneOnly && settings.reshapes()) {
            if (tracker == null) tracker = new FaceTracker(preview, this::landmarks);
            tracker.setEnabled(true);
        } else {
            pose = FaceGeometry.NONE;
            if (tracker != null) tracker.setEnabled(false);
        }
        render();
    }

    void reset() { if (tracker != null) tracker.reset(); }
    void frame() { if (tracker != null) tracker.frame(); }
    boolean trackingFace() { return !closed && pose.valid() && !toneOnly; }
    boolean brightnessOnly() { return toneOnly; }

    private void landmarks(FaceGeometry value) {
        if (closed || toneOnly || !settings.reshapes()) return;
        pose = value;
        render();
    }

    private void render() {
        if (Build.VERSION.SDK_INT >= 33 && !toneOnly) {
            if (!settings.enabled() || (!pose.valid() && settings.smooth == 0 && settings.white == 0)) {
                feed.setRenderEffect(null);
                return;
            }
            try {
                if (softener == null) softener = new Softener();
                softener.apply(feed, settings, pose, side);
                return;
            } catch (RuntimeException e) {
                Log.w("SmallCircle", "Using the compatibility tone filter", e);
                feed.setRenderEffect(null);
                softener = null;
                toneOnly = true;
                if (tracker != null) tracker.close();
                tracker = null;
            }
        }
        if (settings.white == 0) {
            preview.setLayerPaint(null);
            return;
        }
        float t = settings.white / 100f;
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

    void close() {
        if (closed) return;
        closed = true;
        if (tracker != null) tracker.close();
        tracker = null;
        if (Build.VERSION.SDK_INT >= 33 && softener != null) feed.setRenderEffect(null);
        if (toneOnly && settings.white > 0) preview.setLayerPaint(null);
        softener = null;
    }

    private static final class Softener {
        private RuntimeShader shader;
        void apply(View feed, BeautySettings s, FaceGeometry face, int side) {
            if (Build.VERSION.SDK_INT < 33) throw new UnsupportedOperationException();
            if (shader == null) shader = new RuntimeShader(SOURCE);
            shader.setFloatUniform("controls", s.smooth/100f, s.white/100f,
                    face.valid() ? s.slim/100f : 0f, face.valid() ? s.eyes/100f : 0f);
            shader.setFloatUniform("eyeLine", face.lx*side, face.ly*side, face.rx*side, face.ry*side);
            shader.setFloatUniform("mouth", face.mx*side, face.my*side);
            shader.setFloatUniform("side", (float)side);
            shader.setFloatUniform("radius", Math.max(1f, Math.min(3f, Math.round(side / 50f)*.25f)));
            // Android takes a copy of the uniforms when creating the effect.
            feed.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "camera"));
        }
    }

    // controls = smoothing, brightening, cheek narrowing, eye enlargement.
    // Displacements use the local eye line and measured inter-eye distance, not
    // hard-coded positions in the camera bubble. Missing landmarks give identity.
    static final String SOURCE = """
            uniform shader camera;
            uniform float4 controls;
            uniform float4 eyeLine;
            uniform float2 mouth;
            uniform float side;
            uniform float radius;

            float2 reshape(float2 p) {
                if (controls.z + controls.w <= 0.0) return p;
                float2 across = eyeLine.zw - eyeLine.xy;
                float span = length(across);
                if (span < 1.0) return p;
                across = across / span;
                float2 down = float2(-across.y, across.x);
                float2 midpoint = (eyeLine.xy + eyeLine.zw) * 0.5;
                float2 delta = p - midpoint;
                float x = dot(delta, across) / span;
                float y = dot(delta, down) / span;
                float mouthHeight = max(0.52, dot(mouth - midpoint, down) / span);
                float depth = y / mouthHeight;

                // Inverse mapping. Keep the nose, lips and forehead stationary.
                float midShift = dot(mouth - midpoint, across) / span;
                float lateral = x - midShift * clamp(depth, 0.0, 1.0);
                float ax = abs(lateral);
                float cheek = smoothstep(0.34, 0.89, ax) * (1.0 - smoothstep(0.96, 1.48, ax));
                cheek *= smoothstep(0.14, 0.71, depth) * (1.0 - smoothstep(0.83, 1.48, depth));
                float2 offset = across * (sign(lateral) * cheek * span * controls.z * 0.087);

                // Confine each enlargement to a soft ellipse around one eye.
                float2 eye = (x < 0.0) ? eyeLine.xy : eyeLine.zw;
                float2 d = p - eye;
                float2 local = float2(dot(d, across), dot(d, down)) / (span * float2(0.435, 0.32));
                float influence = 1.0 - smoothstep(0.02, 1.0, dot(local, local));
                offset -= d * (influence * controls.w * 0.18);

                float border = length(p / side - float2(0.5));
                return p + offset * (1.0 - smoothstep(0.42, 0.50, border));
            }

            float4 tap(float2 p, float3 center) {
                float4 sampleColor = camera.eval(p);
                float3 rgb = sampleColor.rgb / max(sampleColor.a, 0.001);
                float3 delta = rgb - center;
                float distance2 = dot(delta, delta);
                float w = sampleColor.a * (1.0 - smoothstep(0.002, 0.041, distance2));
                return float4(rgb * w, w);
            }

            half4 main(float2 pixel) {
                float2 p = reshape(pixel);
                float4 original = camera.eval(p);
                if (original.a < 0.001 || controls.x + controls.y <= 0.0) return half4(original);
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
                if (controls.x > 0.0 && skin > 0.0) {
                    total += tap(p + dx, c) + tap(p - dx, c);
                    total += tap(p + dy, c) + tap(p - dy, c);
                    total += tap(p + dx + dy, c) + tap(p - dx - dy, c);
                    total += tap(p + dx - dy, c) + tap(p - dx + dy, c);
                    total += tap(p + 2.0 * dx, c) + tap(p - 2.0 * dx, c);
                    total += tap(p + 2.0 * dy, c) + tap(p - 2.0 * dy, c);

                }
                // Similar colors contribute more. High-contrast details stay sharp.
                float soft = skin * controls.x * 0.91;
                float3 rgb = mix(c, total.rgb / total.a, soft);
                float lift = controls.y * (0.047 + 0.264 * skin);
                rgb += lift * rgb * (1.0 - rgb) * float3(1.00, 0.96, 0.94);
                return half4(clamp(rgb, 0.0, 1.0) * original.a, original.a);
            }
            """;
}
