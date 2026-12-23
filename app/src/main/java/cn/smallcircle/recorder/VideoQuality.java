package cn.smallcircle.recorder;

import java.util.ArrayList;
import java.util.List;

/** Select AVC settings for a 30 fps screen recording without upscaling the display. */
final class VideoQuality {
    private static final int HD = 1080;
    private static final int MAX_RATE = 26_000_000;
    private final int width, height, shortSide;
    private final boolean nativeQuality;
    private Option preferred, compatible;

    interface Supported {
        boolean check(int width, int height);
    }

    static final class Option {
        final int width, height, bitRate;

        Option(int width, int height, int bitRate) {
            this.width = width;
            this.height = height;
            this.bitRate = bitRate;
        }

        private boolean betterThan(Option other) {
            if (other == null) return true;
            long area = (long) width * height, previous = (long) other.width * other.height;
            return area > previous || (area == previous && bitRate > other.bitRate);
        }
    }

    VideoQuality(int width, int height, boolean nativeQuality) {
        if (Math.min(width, height) < 16) throw new IllegalArgumentException("Empty display");
        this.width = width;
        this.height = height;
        this.shortSide = Math.min(width, height);
        this.nativeQuality = nativeQuality;
    }

    // MediaRecorder chooses its own codec. Compare all advertised hardware encoders,
    // then retain a lower-rate option if the recorder rejects the requested settings.
    void consider(int alignW, int alignH, int lower, int upper, Supported supported) {
        int aw = Math.max(2, alignW), ah = Math.max(2, alignH);
        int shortAlign = width <= height ? aw : ah;
        int limit = Math.min(shortSide, nativeQuality ? 1440 : HD);
        if (upper <= 0 || lower > Math.min(upper, MAX_RATE)) return;
        boolean found = false;
        for (int s = limit / shortAlign * shortAlign; s >= Math.min(shortSide, 360); s -= shortAlign) {
            if (found && s > HD) continue;
            int w = (int) ((long) width * s / shortSide / aw * aw);
            int h = (int) ((long) height * s / shortSide / ah * ah);
            if (w == 0 || h == 0 || !supported.check(w, h)) continue;
            if (!found) {
                int target = rate(w, h, nativeQuality ? 7 : 6, MAX_RATE);
                Option best = new Option(w, h, Math.max(lower, Math.min(upper, target)));
                if (best.betterThan(preferred)) preferred = best;
                found = true;
            }
            if (s <= HD) {
                int legacy = rate(w, h, 4, 10_000_000);
                Option retry = new Option(w, h, Math.max(lower, Math.min(upper, legacy)));
                if (retry.betterThan(compatible)) compatible = retry;
                break;
            }
        }
    }

    private static int rate(int w, int h, int factor, int cap) {
        return (int) Math.max(2_000_000L, Math.min(cap, (long) w * h * factor));
    }

    private Option reduced(int shortLimit) {
        double scale = Math.min(1, Math.min((double) shortLimit / shortSide,
                1920.0 / Math.max(width, height)));
        int w = Math.max(16, (int) (width * scale) / 16 * 16);
        int h = Math.max(16, (int) (height * scale) / 16 * 16);
        return new Option(w, h, rate(w, h, 4, 10_000_000));
    }

    List<Option> attempts() {
        List<Option> options = new ArrayList<>(3);
        Option first = preferred == null ? reduced(720) : preferred;
        options.add(first);
        // Hardware rate limits may make the two settings identical.
        if (compatible != null && first.betterThan(compatible)) {
            options.add(compatible);
        }
        Option last = options.get(options.size() - 1);
        Option reduced = reduced(Math.min(last.width, last.height) > 720 ? 720 : 480);
        if (reduced.width < last.width && reduced.height < last.height) {
            options.add(new Option(reduced.width, reduced.height, Math.min(last.bitRate, reduced.bitRate)));
        }
        return options;
    }
}
