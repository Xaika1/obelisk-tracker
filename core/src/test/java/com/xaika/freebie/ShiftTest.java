package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ShiftTest {
    private static int[] load(File f) throws IOException {
        BufferedImage img = ImageIO.read(f);
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    private static int[] shift(int[] px, int w, int h, int dx, int dy) {
        int[] out = new int[px.length];
        for (int y = 0; y < h; y++) {
            int sy = Math.max(0, Math.min(h - 1, y - dy));
            for (int x = 0; x < w; x++) {
                int sx = Math.max(0, Math.min(w - 1, x - dx));
                out[y * w + x] = px[sy * w + sx];
            }
        }
        return out;
    }

    @Test
    void storeTemplatesMatchTheRealStore() throws IOException {
        File f = new File(new File(System.getProperty("screens", "../screens/export")).getParentFile(), "store/open.png");
        assumeTrue(f.isFile(), "нет локальных снимков");
        int[] px = load(f);
        Matcher.Image img = new Matcher.Image(px, Screens.W, px.length / Screens.W);
        String[] names = {"store_screen.png", "freebie_label.png", "freebie_ready.png", "menu_close.png", "store_button.png"};
        for (String name : names) {
            Matcher.Hit hit = Matcher.find(img, Screens.asset(name));
            System.out.println("магазин: " + name + " " + hit);
            assertTrue(hit.score > 0.9, name + " " + hit);
        }
        Matcher.Hit close = Matcher.find(img, Screens.asset("menu_close.png"), 0, img.height() - 300, Screens.W, img.height());
        assertTrue(Math.abs(close.cx - 670) < 20 && Math.abs(close.cy - 2320) < 20, close.toString());
        int[] green = Matcher.meanColor(img, 924, 1035, 100, 60);
        assertTrue(green[1] > green[0] + 50, "Claim до сбора зелёная");
        File after = new File(f.getParentFile(), "claimed.png");
        assumeTrue(after.isFile(), "нет снимка после сбора");
        int[] px2 = load(after);
        Matcher.Image img2 = new Matcher.Image(px2, Screens.W, px2.length / Screens.W);
        Matcher.Hit ready = Matcher.find(img2, Screens.asset("freebie_ready.png"));
        int[] gray = Matcher.meanColor(img2, ready.cx, ready.cy, 100, 60);
        assertTrue(!(gray[1] > gray[0] + 50 && gray[1] > gray[2] + 30), "Claim после сбора серая " + ready);
    }

    @Test
    void templatesAreFoundAtAnyPixelShift() throws IOException {
        File root = new File(System.getProperty("screens", "../screens/export")).getParentFile();
        File notes = new File(System.getProperty("cards", "../../notes/screens/cards")).getParentFile();
        Object[][] cases = {
                {new File(root, "export/game.png"), "store_button.png"},
                {new File(root, "export/game.png"), "export_menu_button.png"},
                {new File(root, "export/menu.png"), "export_options.png"},
                {new File(root, "export/options.png"), "export_codes.png"},
                {new File(notes, "offline/confirm.png"), "offline_title.png"},
                {new File(notes, "offline/summary.png"), "offline_summary.png"},
        };
        List<String> misses = new ArrayList<>();
        int total = 0;
        long time = 0;
        for (Object[] c : cases) {
            File f = (File) c[0];
            assumeTrue(f.isFile(), "нет локальных снимков");
            int[] px = load(f);
            int w = Screens.W;
            int h = px.length / w;
            Matcher.Image tpl = Screens.asset((String) c[1]);
            Matcher.Hit base = Matcher.find(new Matcher.Image(px, w, h), tpl);
            assertTrue(base.score > 0.9, c[1] + " " + base);
            for (int dy = -3; dy <= 3; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    Matcher.Image img = new Matcher.Image(shift(px, w, h, dx, dy), w, h);
                    long t0 = System.nanoTime();
                    Matcher.Hit hit = Matcher.find(img, tpl);
                    time += System.nanoTime() - t0;
                    total++;
                    boolean ok = hit.score >= 0.85 && Math.abs(hit.cx - base.cx - dx) <= 1 && Math.abs(hit.cy - base.cy - dy) <= 1;
                    if (!ok) {
                        misses.add(c[1] + " " + dx + "," + dy + " " + hit);
                    }
                }
            }
        }
        System.out.printf("сдвиги: %d из %d промахов, %.1f мс на поиск%n", misses.size(), total, time / 1e6 / total);
        assertTrue(misses.isEmpty(), misses.toString());
    }
}
