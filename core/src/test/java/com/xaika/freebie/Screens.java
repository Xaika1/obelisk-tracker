package com.xaika.freebie;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Random;
import javax.imageio.ImageIO;

final class Screens {
    static final int W = 1080;
    static final int H = 2436;

    private Screens() {
    }

    static Matcher.Image asset(String name) {
        try {
            BufferedImage img = ImageIO.read(new File(System.getProperty("assets", "../app/src/main/assets"), name));
            int w = img.getWidth();
            int h = img.getHeight();
            return new Matcher.Image(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static int[] background(long seed) {
        return background(seed, null);
    }

    static int[] background(long seed, int[] reuse) {
        Random rnd = new Random(seed);
        double fx = 0.002 + rnd.nextDouble() * 0.01;
        double fy = 0.002 + rnd.nextDouble() * 0.01;
        double phase = rnd.nextDouble() * Math.PI * 2;
        int[] px = reuse != null && reuse.length == W * H ? reuse : new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double wave = Math.sin(x * fx + phase) + Math.cos(y * fy + phase);
                int base = (int) (45 + 15 * wave) + rnd.nextInt(7) - 3;
                px[y * W + x] = 0xff000000 | base << 16 | (base * 3 / 4) << 8 | (base / 2);
            }
        }
        return px;
    }

    static int[] paste(int[] px, Matcher.Image tpl, int cx, int cy, boolean gray) {
        int x0 = cx - tpl.width() / 2;
        int y0 = cy - tpl.height() / 2;
        for (int y = 0; y < tpl.height(); y++) {
            int sy = y0 + y;
            if (sy < 0 || sy >= H) {
                continue;
            }
            for (int x = 0; x < tpl.width(); x++) {
                int sx = x0 + x;
                if (sx < 0 || sx >= W) {
                    continue;
                }
                int c = tpl.argb[y * tpl.width() + x];
                if (gray) {
                    int l = Math.round(Matcher.luma(c));
                    c = 0xff000000 | l << 16 | l << 8 | l;
                }
                px[sy * W + sx] = c;
            }
        }
        return new int[]{x0 + tpl.width() / 2, y0 + tpl.height() / 2};
    }
}
