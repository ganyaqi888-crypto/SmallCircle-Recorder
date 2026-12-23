package cn.smallcircle.recorder;

/** Normalized landmarks in the visible square, after cropping and mirroring. */
final class FaceGeometry {
    static final FaceGeometry NONE = new FaceGeometry(0, 0, 0, 0, 0, 0);
    final float lx, ly, rx, ry, mx, my;

    private FaceGeometry(float lx, float ly, float rx, float ry, float mx, float my) {
        this.lx = lx;
        this.ly = ly;
        this.rx = rx;
        this.ry = ry;
        this.mx = mx;
        this.my = my;
    }

    boolean valid() { return this != NONE; }

    private static float squared(float x, float y) { return x * x + y * y; }

    // Keep all three anchors inside the circular clip. This also rejects NaN and infinity.
    private static boolean visible(float x, float y) {
        return squared(x - .5f, y - .5f) <= .48f * .48f;
    }

    static FaceGeometry of(float lx, float ly, float rx, float ry, float mx, float my) {
        if (!visible(lx, ly) || !visible(rx, ry) || !visible(mx, my)) return NONE;
        // The detector can label eyes by anatomical side, including on mirrored frames.
        if (lx > rx) return of(rx, ry, lx, ly, mx, my);
        float dx = rx - lx, dy = ry - ly;
        float span2 = squared(dx, dy);
        if (span2 < .085f * .085f || span2 > .58f * .58f || Math.abs(dy) > .75f * dx)
            return NONE;

        // Project the mouth into axes fixed to the eye line. Use eye spans as units
        // to preserve the same acceptance envelope when the user rolls or zooms.
        float x = mx - (lx + rx) * .5f, y = my - (ly + ry) * .5f;
        float across = (x * dx + y * dy) / span2;
        float down = (y * dx - x * dy) / span2;
        if (Math.abs(across) > .32f || down < .52f || down > 1.58f) return NONE;
        return new FaceGeometry(lx, ly, rx, ry, mx, my);
    }

    /** Smooth small movements. Never leave the old shape on a lost or replaced face. */
    FaceGeometry blend(FaceGeometry next, float amount) {
        if (next == null || !next.valid()) return NONE;
        if (!valid() || amount >= 1f) return next;
        if (!(amount > 0f)) return this;
        float span2 = squared(rx - lx, ry - ly);
        float nextSpan2 = squared(next.rx - next.lx, next.ry - next.ly);
        float smaller = Math.min(span2, nextSpan2);
        if (Math.max(span2, nextSpan2) > 2.25f * smaller
                || squared(next.lx - lx, next.ly - ly) > .49f * smaller
                || squared(next.rx - rx, next.ry - ry) > .49f * smaller) return next;
        FaceGeometry mixed = of(lx + (next.lx - lx) * amount, ly + (next.ly - ly) * amount,
                rx + (next.rx - rx) * amount, ry + (next.ry - ry) * amount,
                mx + (next.mx - mx) * amount, my + (next.my - my) * amount);
        return mixed.valid() ? mixed : next;
    }
}
