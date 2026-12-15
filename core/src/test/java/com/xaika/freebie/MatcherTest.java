package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MatcherTest {
    private static final Matcher.Image LABEL = Screens.asset("freebie_label.png");
    private static final Matcher.Image READY = Screens.asset("freebie_ready.png");
    private static final Matcher.Image STORE = Screens.asset("store_screen.png");
    private static final Matcher.Image BUTTON = Screens.asset("store_button.png");

    private static Matcher.Image screen(int[] px) {
        return new Matcher.Image(px, Screens.W, Screens.H);
    }

    @Test
    void findsEachTemplateAtItsPlace() {
        int[][] places = {{300, 1101}, {833, 1203}, {842, 287}, {541, 2299}};
        Matcher.Image[] tpls = {LABEL, READY, STORE, BUTTON};
        int[] px = Screens.background(1);
        for (int i = 0; i < tpls.length; i++) {
            places[i] = Screens.paste(px, tpls[i], places[i][0], places[i][1], false);
        }
        Matcher.Image img = screen(px);
        for (int i = 0; i < tpls.length; i++) {
            Matcher.Hit hit = Matcher.find(img, tpls[i]);
            assertTrue(hit.score > 0.98, "score " + hit);
            assertTrue(Math.abs(hit.cx - places[i][0]) <= 1, "x " + hit);
            assertTrue(Math.abs(hit.cy - places[i][1]) <= 1, "y " + hit);
        }
    }

    @Test
    void lowScoreWhenTemplateAbsent() {
        Matcher.Image img = screen(Screens.background(2));
        assertTrue(Matcher.find(img, LABEL).score < 0.85);
        assertTrue(Matcher.find(img, STORE).score < 0.85);
    }

    @Test
    void regionLimitsSearch() {
        int[] px = Screens.background(3);
        Screens.paste(px, BUTTON, 540, 611, false);
        Matcher.Image img = screen(px);
        Matcher.Hit miss = Matcher.find(img, BUTTON, 0, Screens.H - 300, Screens.W, Screens.H);
        assertTrue(miss.score < 0.85, "miss " + miss);
        Matcher.Hit hit = Matcher.find(img, BUTTON, 0, 400, Screens.W, 800);
        assertTrue(hit.score > 0.98, "hit " + hit);
    }

    @Test
    void regionSmallerThanTemplateGivesNoHit() {
        Matcher.Hit hit = Matcher.find(screen(Screens.background(4)), READY, 0, 0, 100, 100);
        assertEquals(-1, hit.cx);
        assertEquals(0.0, hit.score);
    }

    @Test
    void grayButtonStillMatchesButIsNotGreen() {
        int[] px = Screens.background(5);
        Screens.paste(px, READY, 700, 1200, false);
        Screens.paste(px, READY, 300, 1200, true);
        Matcher.Image img = screen(px);
        int[] green = Matcher.meanColor(img, 700, 1200, READY.width(), READY.height());
        int[] gray = Matcher.meanColor(img, 300, 1200, READY.width(), READY.height());
        assertTrue(green[1] > green[0] + 50 && green[1] > green[2] + 30);
        assertTrue(Math.abs(gray[1] - gray[0]) < 5);
        assertTrue(Matcher.find(img, READY, 150, 1100, 450, 1300).score > 0.9);
    }

    @Test
    void sameViewDetectsIdenticalScreens() {
        Matcher.Image a = screen(Screens.background(6));
        Matcher.Image b = screen(Screens.background(6));
        Matcher.Image c = screen(Screens.background(7));
        assertTrue(Collector.sameView(a, b));
        assertTrue(!Collector.sameView(a, c));
    }
}
