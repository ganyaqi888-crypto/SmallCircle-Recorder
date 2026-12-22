package android.hardware.camera2;

import java.util.LinkedHashSet;
import java.util.Set;

public class CameraManager {
    public final Set<Set<String>> concurrent = new LinkedHashSet<>();
    public String[] getCameraIdList() { return new String[]{"rear0","external","front1","rear2"}; }
    public Set<Set<String>> getConcurrentCameraIds() { return concurrent; }
    public CameraCharacteristics getCameraCharacteristics(String id) {
        if(id.startsWith("front")) return new CameraCharacteristics(0);
        if(id.startsWith("rear")) return new CameraCharacteristics(1);
        return new CameraCharacteristics(2);
    }
}
