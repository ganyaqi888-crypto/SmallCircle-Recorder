package cn.smallcircle.recorder;

import java.util.function.Supplier;

/** A hint about the device setting, never a prediction about a particular frame. */
enum PrivacyNotice {
    XIAOMI_ON("防护已开启", "微信等应用在录像里可能模糊。请先试录回看，留意私人消息。"),
    XIAOMI_OFF("防护已关闭", "聊天内容和通知可能入镜。请避开私人信息，录完后建议恢复防护。"),
    XIAOMI_UNKNOWN("状态未知", "无法确认屏幕共享防护状态。微信等页面可能模糊，请避开私人信息并先试录回看。"),
    GENERAL("查看说明", "部分应用可能模糊或黑屏。请避开私人信息，先试录几秒再回看。");

    private final String label, tip;

    PrivacyNotice(String label, String tip) {
        this.label = label;
        this.tip = tip;
    }

    private static boolean xiaomiName(String value) {
        return "Xiaomi".equalsIgnoreCase(value) || "Redmi".equalsIgnoreCase(value)
                || "POCO".equalsIgnoreCase(value);
    }

    static PrivacyNotice detect(String manufacturer, String brand, Supplier<String> readSetting) {
        if (!xiaomiName(manufacturer) && !xiaomiName(brand)) return GENERAL;
        try {
            // The OEM key is optional. Some builds restrict access to system apps.
            String value = readSetting.get();
            if ("1".equals(value)) return XIAOMI_ON;
            if ("0".equals(value)) return XIAOMI_OFF;
        } catch (RuntimeException unavailable) {
            // Failure to read a private setting must never block recording.
        }
        return XIAOMI_UNKNOWN;
    }

    boolean xiaomi() { return this != GENERAL; }
    String summary() { return label; }
    String reminder() { return tip; }
}
