package cn.smallcircle.recorder;

import android.content.Context;
import android.widget.FrameLayout;
import java.lang.reflect.Field;

/** Exercise the actual preview and overlay settings path without opening an Android camera. */
final class BeautyTest {
    private static Field field(Class<?> type, String name) {
        try {
            Field result = type.getDeclaredField(name);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static final Field WINDOWS = field(CameraGroup.class, "windows");
    private static final Field LEVEL = field(CameraGroup.class, "beauty");
    private static final Field BUBBLE_LEVEL = field(FaceBubble.class, "beauty");
    private static final Field ZOOM = field(FaceBubble.class, "zoom");

    // Examine the value at the point where the first bubble asks for camera
    // permission. A denial then exercises normal teardown without a real window.
    private static final class PermissionGate extends Context {
        FaceBubble[] windows;
        int firstLevel = -1;
        int checks, errors;

        @Override public int checkSelfPermission(String permission) {
            checks++;
            FaceBubble first = windows[0] == null ? windows[1] : windows[0];
            try {
                firstLevel = BUBBLE_LEVEL.getInt(first);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
            return super.checkSelfPermission(permission);
        }
    }

    private static void start(int mode, boolean overlay, int requested, int expected) throws Exception {
        PermissionGate gate = new PermissionGate();
        CameraGroup group = new CameraGroup(gate, mode, null, null,
                null, () -> gate.errors++, null, null, null, null);
        gate.windows = (FaceBubble[]) WINDOWS.get(group);
        assert LEVEL.getInt(group) == 0;
        group.setBeauty(requested);
        assert LEVEL.getInt(group) == expected;
        if (overlay) group.show();
        else group.showIn(new FrameLayout());
        assert gate.checks == 1 && gate.errors == 1;
        assert gate.firstLevel == expected : "Wrong initial filter for camera mode " + mode;
        group.show();
        assert gate.checks == 1 && gate.errors == 1 : "Reopened after permission denial";
    }

    private static void live(int mode) throws Exception {
        Context context = new Context();
        CameraGroup group = new CameraGroup(context, mode, null, null,
                null, null, null, null, null, null);
        FaceBubble[] pair = (FaceBubble[]) WINDOWS.get(group);
        // Bind the selected bubbles without creating Android rendering surfaces.
        for (int i = 0; i < 2; i++) {
            if ((mode & (1 << i)) == 0) continue;
            pair[i] = new FaceBubble(context, 22, () -> {}, () -> {});
            pair[i].bind(group, i);
            pair[i].setPosition(.2f, .8f);
            assert BUBBLE_LEVEL.getInt(pair[i]) == 0;
            pair[i].setBeauty(Integer.MAX_VALUE);
            assert BUBBLE_LEVEL.getInt(pair[i]) == (i == 0 ? 100 : 0);
            pair[i].setBeauty(-1);
            assert BUBBLE_LEVEL.getInt(pair[i]) == 0;
        }
        group.setZoomRatios(new float[]{1.25f, 2.5f});
        int[] edges = {Integer.MIN_VALUE, -1, 0, 1, 40, 100, 101, Integer.MAX_VALUE, 0};
        for (int j = 0; j < 10000; j++) {
            int input = j % 2 == 0 ? edges[j % edges.length] : j % 101;
            int expected = (mode & 1) == 0 ? 0 : Math.max(0, Math.min(100, input));
            group.setBeauty(input);
            assert LEVEL.getInt(group) == expected;
            if (pair[0] != null) assert BUBBLE_LEVEL.getInt(pair[0]) == expected;
            if (pair[1] != null) assert BUBBLE_LEVEL.getInt(pair[1]) == 0 : "Rear camera altered";
        }
        group.setBeauty(0);
        for (int i = 0; i < 2; i++) {
            if (pair[i] == null) continue;
            assert BUBBLE_LEVEL.getInt(pair[i]) == 0;
            assert ZOOM.getFloat(pair[i]) == (i == 0 ? 1.25f : 2.5f);
            assert pair[i].getU() == .2f && pair[i].getV() == .8f;
        }
        group.setBeauty(40);
        FaceBubble front = pair[0];
        group.close();
        group.close();
        int stopped = LEVEL.getInt(group);
        int last = front == null ? 0 : BUBBLE_LEVEL.getInt(front);
        group.setBeauty(87);
        assert LEVEL.getInt(group) == stopped : "Closed group accepted stale settings";
        if (front != null) {
            front.setBeauty(75);
            assert BUBBLE_LEVEL.getInt(front) == last : "Closed bubble accepted stale settings";
        }
    }

    public static void main(String[] args) throws Exception {
        for (int mode = 1; mode <= 3; mode++) {
            for (boolean overlay : new boolean[]{false, true}) {
                start(mode, overlay, -19, 0);
                start(mode, overlay, 40, mode == 2 ? 0 : 40);
                start(mode, overlay, 130, mode == 2 ? 0 : 100);
            }
            live(mode);
        }
        System.out.println("Front beauty routing, 18 permission-denied starts and 30000 mock updates passed");
    }
}
