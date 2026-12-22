package android.hardware.camera2;

public class CameraCharacteristics {
    public static final class Key<T> {}
    public static final Key<Integer> LENS_FACING = new Key<>();
    private final int facing;
    public CameraCharacteristics(int facing) {this.facing=facing;}
    @SuppressWarnings("unchecked") public <T> T get(Key<T> key) {
        if (key!=LENS_FACING) throw new AssertionError("Unexpected queried key");
        return (T) Integer.valueOf(facing);
    }
}
