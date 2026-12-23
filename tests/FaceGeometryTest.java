package cn.smallcircle.recorder;

import java.util.Random;

/** JDK-only fixtures and randomized pose checks. No detector or image data required. */
final class FaceGeometryTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static void near(float actual, float expected) {
        check(Math.abs(actual - expected) < .00001f);
    }

    private static void invalid(float... p) {
        check(FaceGeometry.of(p[0], p[1], p[2], p[3], p[4], p[5]) == FaceGeometry.NONE);
    }

    private static void rejection() {
        check(!FaceGeometry.NONE.valid());
        for (int i = 0; i < 6; i++) {
            for (float bad : new float[] {-1, 2, Float.NaN, Float.NEGATIVE_INFINITY,
                    Float.POSITIVE_INFINITY, Float.MAX_VALUE}) {
                float[] p = {.4f, .4f, .6f, .4f, .5f, .6f};
                p[i] = bad;
                invalid(p);
            }
        }
        invalid(.4f, .4f, .4f, .4f, .5f, .6f); // coincident eyes
        invalid(.49f, .4f, .51f, .4f, .5f, .42f); // too small to place a natural warp
        invalid(.15f, .3f, .85f, .3f, .5f, .75f); // extreme crop
        invalid(.5f, .3f, .5f, .5f, .3f, .4f); // vertical eye line
        invalid(.4f, .4f, .6f, .4f, .5f, .2f); // upside down
        invalid(.4f, .4f, .6f, .4f, .5f, .47f); // mouth too high
        invalid(.4f, .4f, .6f, .4f, .5f, .8f); // mouth too low
        invalid(.4f, .4f, .6f, .4f, .58f, .6f); // asymmetric
        invalid(.10f, .2f, .3f, .2f, .2f, .4f); // outside the circular crop
    }

    private static void tracking() {
        FaceGeometry first = FaceGeometry.of(.4f, .4f, .6f, .4f, .5f, .6f);
        FaceGeometry moved = FaceGeometry.of(.62f, .36f, .42f, .36f, .52f, .56f);
        check(first.valid() && moved.valid());
        check(FaceGeometry.NONE.blend(first, .25f) == first);
        check(first.blend(null, .5f) == FaceGeometry.NONE);
        check(first.blend(FaceGeometry.NONE, 0f) == FaceGeometry.NONE);
        check(first.blend(moved, -1f) == first);
        check(first.blend(moved, Float.NaN) == first);
        check(first.blend(moved, 2f) == moved);
        FaceGeometry halfway = first.blend(moved, .5f);
        near(halfway.lx, .41f);
        near(halfway.ly, .38f);
        near(halfway.rx, .61f);
        near(halfway.ry, .38f);
        near(halfway.mx, .51f);
        near(halfway.my, .58f);
        FaceGeometry jumped = FaceGeometry.of(.65f, .4f, .85f, .4f, .75f, .6f);
        FaceGeometry zoom = FaceGeometry.of(.30f, .3f, .70f, .3f, .50f, .70f);
        check(jumped.valid() && zoom.valid());
        check(first.blend(jumped, .2f) == jumped);
        check(first.blend(zoom, .2f) == zoom);
    }

    public static void main(String[] args) {
        rejection();
        tracking();
        Random rng = new Random(90210L);
        FaceGeometry previous = FaceGeometry.NONE;
        for (int i = 0; i < 100000; i++) {
            float x = .45f + rng.nextFloat() * .1f, y = .34f + rng.nextFloat() * .1f;
            double roll = Math.toRadians(rng.nextDouble() * 70 - 35);
            float span = .09f + rng.nextFloat() * .22f;
            float dx = (float) Math.cos(roll) * span, dy = (float) Math.sin(roll) * span;
            float lx = x - dx / 2, ly = y - dy / 2, rx = x + dx / 2, ry = y + dy / 2;
            float down = .7f + rng.nextFloat() * .45f;
            float mx = x - down * dy, my = y + down * dx;
            FaceGeometry pose = FaceGeometry.of(rx, ry, lx, ly, mx, my);
            check(pose.valid());
            near(pose.lx, lx);
            near(pose.ly, ly);
            near(pose.rx, rx);
            near(pose.ry, ry);
            invalid(lx, ly, rx, ry, mx + .4f * dx, my + .4f * dy);
            previous = previous.blend(pose, rng.nextFloat());
            check(previous.valid() && previous.lx < previous.rx);
        }
        System.out.println("PASS: landmark rejection, smoothing and 100000 synthetic rolled poses");
    }
}
