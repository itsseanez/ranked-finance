package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LogoTileColorTest {

    private static BufferedImage image(int size) {
        return new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    }

    private static void fill(BufferedImage img, int x0, int y0, int x1, int y1, int argb) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                img.setRGB(x, y, argb);
            }
        }
    }

    @Test
    void opaqueBackgroundIsUsedAsIs() {
        BufferedImage img = image(20);
        fill(img, 0, 0, 20, 20, 0xFFCC0000);
        fill(img, 7, 7, 13, 13, 0xFFFFFFFF);

        assertThat(LogoTileColor.of(img)).contains("#cc0000");
    }

    @Test
    void transparentMarkGetsALightTint() {
        BufferedImage img = image(20);
        fill(img, 5, 5, 15, 15, 0xFFCC0000);

        assertThat(LogoTileColor.of(img)).contains("#f9e0e0");
    }

    @Test
    void antiAliasedShadesCountAsOneColor() {
        BufferedImage img = image(20);
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 20; x++) {
                img.setRGB(x, y, x % 2 == 0 ? 0xFF1A73E8 : 0xFF1C75EA);
            }
        }
        fill(img, 0, 12, 20, 20, 0xFFFFFFFF);

        Optional<String> color = LogoTileColor.of(img);

        assertThat(color).isPresent();
        int rgb = Integer.parseInt(color.get().substring(1), 16);
        assertThat((rgb >> 16) & 0xFF).isBetween(0x1b - 2, 0x1b + 2);
        assertThat((rgb >> 8) & 0xFF).isBetween(0x74 - 2, 0x74 + 2);
        assertThat(rgb & 0xFF).isBetween(0xe9 - 2, 0xe9 + 2);
    }

    @Test
    void fullyTransparentHasNoColor() {
        assertThat(LogoTileColor.of(image(10))).isEmpty();
    }

    @Test
    void halfTransparentPixelsAreIgnored() {
        BufferedImage img = image(20);
        fill(img, 0, 0, 20, 20, (100 << 24) | 0x00FF00);
        fill(img, 8, 8, 12, 12, 0xFF0000FF);

        assertThat(LogoTileColor.of(img)).contains("#e0e0ff");
    }
}
