package cn.smallcircle.recorder;

import java.util.function.Supplier;
import static cn.smallcircle.recorder.PrivacyNotice.*;

/** Simulates the manufacturer, brand and setting without reading any device data. */
final class PrivacyNoticeTest {
    public static void main(String[] args) {
        for (String name : new String[]{"Xiaomi", "REDMI", "pOcO"}) {
            assert detect(name, "other", () -> "1") == XIAOMI_ON : name;
            assert detect("other", name, () -> "0") == XIAOMI_OFF : name;
        }
        Supplier<String> unexpected = () -> { throw new AssertionError("Unexpected settings read"); };
        assert detect("OnePlus", "OnePlus", unexpected) == GENERAL;
        assert detect("Example Xiaomi", "POCO-like", unexpected) == GENERAL;
        assert detect("", "", unexpected) == GENERAL;

        for (String value : new String[]{null, "", " ", "1 ", " 0", "00", "+1", "true", "false", "-1", "2"}) {
            assert detect("Xiaomi", "Xiaomi", () -> value) == XIAOMI_UNKNOWN : value;
        }
        for (RuntimeException error : new RuntimeException[]{new SecurityException(), new IllegalStateException()}) {
            assert detect("Xiaomi", "Xiaomi", () -> { throw error; }) == XIAOMI_UNKNOWN : error;
        }

        // Each check must read the current value, even after a previously successful read.
        String[] current = {"1"};
        Supplier<String> reader = () -> current[0];
        assert detect("Xiaomi", "Xiaomi", reader) == XIAOMI_ON;
        current[0] = "0";
        assert detect("Xiaomi", "Xiaomi", reader) == XIAOMI_OFF;
        current[0] = null;
        assert detect("Xiaomi", "Xiaomi", reader) == XIAOMI_UNKNOWN;
        current[0] = "1";
        assert detect("Xiaomi", "Xiaomi", reader) == XIAOMI_ON;

        for (PrivacyNotice notice : PrivacyNotice.values()) {
            assert notice.xiaomi() == (notice != GENERAL) : notice;
            for (String text : new String[]{notice.summary(), notice.reminder()}) {
                assert text != null && !text.isBlank() : notice;
                if (notice == XIAOMI_UNKNOWN || notice == GENERAL) {
                    assert !text.contains("已开启") && !text.contains("已启用") && !text.contains("已关闭")
                            && !text.contains("未开启") && !text.contains("已停用") : text;
                }
            }
        }
        assert XIAOMI_ON.summary().contains("已开启") && XIAOMI_ON.reminder().contains("模糊");
        assert XIAOMI_OFF.summary().contains("已关闭") && XIAOMI_OFF.reminder().contains("通知");
        System.out.println("PASS: privacy notice brand selection, strict settings, read failures and state refresh");
    }
}
