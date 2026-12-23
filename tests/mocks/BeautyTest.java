package cn.smallcircle.recorder;

import android.content.Context;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.Arrays;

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
    private static final BeautySettings OFF = BeautySettings.OFF;

    private static void settings() {
        assert !OFF.enabled() && !OFF.reshapes();
        assert BeautySettings.natural().enabled();
        assert OFF.equals(BeautySettings.from(null));
        for (int length : new int[]{0, 1, 2, 3, 5, 6}) {
            int[] bad = new int[length];
            Arrays.fill(bad, 100);
            assert OFF.equals(BeautySettings.from(bad));
        }
        int[] bounds = {Integer.MIN_VALUE, -7, 101, Integer.MAX_VALUE};
        BeautySettings extreme = new BeautySettings(bounds[0], bounds[1], bounds[2], bounds[3]);
        assert extreme.smooth == 0 && extreme.white == 0 && extreme.slim == 100 && extreme.eyes == 100;
        assert extreme.equals(BeautySettings.from(bounds));
        int[] values = {17, 23, 9, 8};
        BeautySettings loaded = BeautySettings.from(values);
        assert loaded.equals(new BeautySettings(17, 23, 9, 8));
        assert !loaded.equals(new BeautySettings(17, 23, 8, 9));
        Arrays.fill(values, 0);
        Arrays.fill(loaded.toArray(), 0);
        assert loaded.smooth == 17 && loaded.white == 23 && loaded.slim == 9 && loaded.eyes == 8;
        for (int index = 0; index < 4; index++) {
            int[] sliders = new int[4];
            for (int level = 0; level <= 100; level++) {
                sliders[index] = level;
                BeautySettings single = BeautySettings.from(sliders);
                assert Arrays.equals(single.toArray(), sliders);
                assert single.smooth == sliders[0] && single.white == sliders[1];
                assert single.slim == sliders[2] && single.eyes == sliders[3];
                assert single.enabled() == (level != 0);
                assert single.reshapes() == (index >= 2 && level != 0);
            }
        }
    }

    // Examine the value at the point where the first bubble asks for camera
    // permission. A denial then exercises normal teardown without a real window.
    private static final class PermissionGate extends Context {
        FaceBubble[] windows;
        BeautySettings firstLevel;
        int checks, errors;

        @Override public int checkSelfPermission(String permission) {
            checks++;
            FaceBubble first = windows[0] == null ? windows[1] : windows[0];
            try {
                firstLevel = (BeautySettings) BUBBLE_LEVEL.get(first);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
            return super.checkSelfPermission(permission);
        }
    }

    private static void start(int mode, boolean overlay, BeautySettings requested) throws Exception {
        BeautySettings expected = mode == 2 || requested == null ? OFF : requested;
        PermissionGate gate = new PermissionGate();
        CameraGroup group = new CameraGroup(gate, mode, null, null,
                null, () -> gate.errors++, null, null, null, null);
        gate.windows = (FaceBubble[]) WINDOWS.get(group);
        assert OFF.equals(LEVEL.get(group));
        group.setBeauty(requested);
        assert expected.equals(LEVEL.get(group));
        if (overlay) group.show();
        else group.showIn(new FrameLayout());
        assert gate.checks == 1 && gate.errors == 1;
        assert expected.equals(gate.firstLevel) : "Wrong initial filter for camera mode " + mode;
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
            assert OFF.equals(BUBBLE_LEVEL.get(pair[i]));
            BeautySettings value = new BeautySettings(45, 30, 12, 17);
            pair[i].setBeauty(value);
            assert (i == 0 ? value : OFF).equals(BUBBLE_LEVEL.get(pair[i]));
            pair[i].setBeauty(null);
            assert OFF.equals(BUBBLE_LEVEL.get(pair[i]));
        }
        group.setZoomRatios(new float[]{1.25f, 2.5f});
        int[] edges = {Integer.MIN_VALUE, -1, 0, 1, 40, 100, 101, Integer.MAX_VALUE, 0};
        for (int j = 0; j < 10000; j++) {
            int[] sliders = {j % 101, (j * 5) % 101, (j * 11) % 101, (j * 19) % 101};
            sliders[j % 4] = edges[j % edges.length];
            BeautySettings input = j % 67 == 0 ? null : BeautySettings.from(sliders);
            BeautySettings expected = mode == 2 || input == null ? OFF : input;
            group.setBeauty(input);
            assert expected.equals(LEVEL.get(group));
            if (pair[0] != null) assert expected.equals(BUBBLE_LEVEL.get(pair[0]));
            if (pair[1] != null) assert OFF.equals(BUBBLE_LEVEL.get(pair[1])) : "Rear camera altered";
        }
        group.setBeauty(OFF);
        for (int i = 0; i < 2; i++) {
            if (pair[i] == null) continue;
            assert OFF.equals(BUBBLE_LEVEL.get(pair[i]));
            assert ZOOM.getFloat(pair[i]) == (i == 0 ? 1.25f : 2.5f);
            assert pair[i].getU() == .2f && pair[i].getV() == .8f;
        }
        group.setBeauty(BeautySettings.natural());
        FaceBubble front = pair[0];
        group.close();
        group.close();
        Object stopped = LEVEL.get(group);
        Object last = front == null ? OFF : BUBBLE_LEVEL.get(front);
        group.setBeauty(new BeautySettings(87, 65, 42, 10));
        assert LEVEL.get(group) == stopped : "Closed group accepted stale settings";
        if (front != null) {
            front.setBeauty(new BeautySettings(75, 39, 2, 8));
            assert BUBBLE_LEVEL.get(front) == last : "Closed bubble accepted stale settings";
        }
    }

    public static void main(String[] args) throws Exception {
        settings();
        CameraGroup screen = new CameraGroup(new Context(), 0, null, null,
                null, null, null, null, null, null);
        screen.setBeauty(BeautySettings.natural());
        assert OFF.equals(LEVEL.get(screen));
        screen.close();
        for (int mode = 1; mode <= 3; mode++) {
            for (boolean overlay : new boolean[]{false, true}) {
                start(mode, overlay, null);
                start(mode, overlay, BeautySettings.natural());
                start(mode, overlay, new BeautySettings(15, 88, 29, 3));
            }
            live(mode);
        }
        System.out.println("Four independent sliders, 18 permission-denied starts and 30000 mock updates passed");
    }
}
