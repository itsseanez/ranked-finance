package com.rankedfinance.categories;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Works out the tile background color for a logo image. A {@link BufferedImage} is the JDK's
 * in-memory pixel grid, much like a canvas {@code ImageData}.
 */
public final class LogoTileColor {

    private static final int OPAQUE_ALPHA = 128;

    private LogoTileColor() {}

    /** Running totals for one color bucket. */
    private static final class Bucket {
        long count;
        long r;
        long g;
        long b;
    }

    /** Returns {@code #rrggbb} (lowercase), or empty when no pixel is opaque. */
    public static Optional<String> of(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        Map<Integer, Bucket> buckets = new HashMap<>();
        long borderTotal = 0;
        long borderOpaque = 0;

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = image.getRGB(x, y);
                boolean opaque = ((argb >>> 24) & 0xFF) >= OPAQUE_ALPHA;
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    borderTotal++;
                    if (opaque) {
                        borderOpaque++;
                    }
                }
                if (!opaque) {
                    continue;
                }
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int key = (((r + 16) / 32) << 16) | (((g + 16) / 32) << 8) | ((b + 16) / 32);
                Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket());
                bucket.count++;
                bucket.r += r;
                bucket.g += g;
                bucket.b += b;
            }
        }

        Bucket best = null;
        for (Bucket bucket : buckets.values()) {
            if (best == null || bucket.count > best.count) {
                best = bucket;
            }
        }
        if (best == null) {
            return Optional.empty();
        }

        int r = (int) (best.r / best.count);
        int g = (int) (best.g / best.count);
        int b = (int) (best.b / best.count);
        if (borderOpaque * 2 < borderTotal) {
            r = tint(r);
            g = tint(g);
            b = tint(b);
        }
        return Optional.of(String.format("#%02x%02x%02x", r, g, b));
    }

    /** 12% of the channel mixed with 88% white. */
    private static int tint(int c) {
        return (int) Math.round(c * 0.12 + 255 * 0.88);
    }
}
