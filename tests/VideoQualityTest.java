package cn.smallcircle.recorder;

import java.util.List;
import java.util.Random;

/** JVM tests with synthetic encoder capabilities. Run with java -ea. */
final class VideoQualityTest {
    private static List<VideoQuality.Option> unrestricted(int w, int h, boolean nativeQuality) {
        VideoQuality selection = new VideoQuality(w, h, nativeQuality);
        selection.consider(2, 2, 1, 50_000_000, (x, y) -> true);
        return selection.attempts();
    }

    private static void check(VideoQuality.Option option, int w, int h, int rate) {
        assert option.width == w && option.height == h && option.bitRate == rate
                : option.width + "x" + option.height + " @ " + option.bitRate;
    }

    public static void main(String[] args) {
        List<VideoQuality.Option> hd = unrestricted(1440, 3168, false);
        assert hd.size() == 3;
        check(hd.get(0), 1080, 2376, 15_396_480);
        check(hd.get(1), 1080, 2376, 10_000_000);
        check(hd.get(2), 720, 1584, 4_561_920);
        List<VideoQuality.Option> high = unrestricted(3168, 1440, true);
        assert high.size() == 3;
        check(high.get(0), 3168, 1440, 26_000_000);
        check(high.get(1), 2376, 1080, 10_000_000);
        check(unrestricted(1080, 1920, true).get(0), 1080, 1920, 14_515_200);
        check(unrestricted(1080, 1920, false).get(0), 1080, 1920, 12_441_600);
        check(unrestricted(720, 1280, true).get(0), 720, 1280, 6_451_200);

        VideoQuality capped = new VideoQuality(1440, 3168, true);
        capped.consider(2, 2, 1, 3_000_000, (w, h) -> w <= 1080);
        assert capped.attempts().size() == 2;
        check(capped.attempts().get(0), 1080, 2376, 3_000_000);
        check(capped.attempts().get(1), 720, 1584, 3_000_000);
        capped.consider(8, 16, 1, 50_000_000, (w, h) -> w <= 1200);
        check(capped.attempts().get(0), 1200, 2640, 22_176_000);
        capped.consider(2, 2, 1, 50_000_000, (w, h) -> w <= 720);
        check(capped.attempts().get(0), 1200, 2640, 22_176_000);

        VideoQuality unknown = new VideoQuality(1440, 3168, true);
        unknown.consider(2, 2, 1, 50_000_000, (w, h) -> false);
        assert unknown.attempts().size() == 2;
        check(unknown.attempts().get(0), 720, 1584, 4_561_920);
        check(unknown.attempts().get(1), 480, 1056, 2_027_520);

        Random random = new Random(7927);
        for (int i = 0; i < 10000; i++) {
            int sw = 480 + random.nextInt(2000), sh = 480 + random.nextInt(3500);
            int aw = 2 << random.nextInt(4), ah = 2 << random.nextInt(4);
            int limit = 720 + random.nextInt(1000);
            boolean original = random.nextBoolean();
            VideoQuality selection = new VideoQuality(sw, sh, original);
            selection.consider(aw, ah, 1, 40_000_000, (w, h) -> Math.min(w, h) <= limit);
            List<VideoQuality.Option> choices = selection.attempts();
            assert !choices.isEmpty() && choices.size() <= 3;
            VideoQuality.Option first = choices.get(0);
            assert first.width % aw == 0 && first.height % ah == 0;
            assert Math.min(first.width, first.height) <= Math.min(original ? 1440 : 1080, limit);
            long area = Long.MAX_VALUE;
            int rate = 26_000_000;
            for (VideoQuality.Option option : choices) {
                assert option.width > 0 && option.width <= sw && option.width % 2 == 0;
                assert option.height > 0 && option.height <= sh && option.height % 2 == 0;
                assert option.bitRate >= 2_000_000 && option.bitRate <= rate;
                long pixels = (long) option.width * option.height;
                assert pixels < area || (pixels == area && option.bitRate < rate);
                area = pixels;
                rate = option.bitRate;
            }
        }
        System.out.println("PASS: HD/native AVC settings, rate limits, fallbacks and 10000 simulated displays");
    }
}
