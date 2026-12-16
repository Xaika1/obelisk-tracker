package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OfflineTest {
    static final Matcher.Image TITLE = Screens.asset("offline_title.png");
    static final Matcher.Image SUMMARY = Screens.asset("offline_summary.png");
    static final int[] BUTTON = Offline.BUTTON;

    static Offline offline() {
        return new Offline(TITLE, SUMMARY);
    }

    static final class Game implements Collector.Device {
        int stage;
        final List<int[]> taps = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        @Override public String activePackage() { return Collector.GAME; }
        @Override public String clock() { return "00:00"; }
        @Override public long now() { return 0; }
        @Override public void panelVisible(boolean visible) { }
        @Override public void running(boolean running) { }
        @Override public boolean screenOn() { return true; }
        @Override public void sleep(long ms) { }
        @Override public void status(String s) { }
        @Override public void log(String line) { log.add(line); }
        @Override public int[] grab(int[] reuse) { return null; }

        @Override
        public void gesture(int x1, int y1, int x2, int y2, long ms) {
            taps.add(new int[] {x1, y1});
            if (Math.abs(x1 - BUTTON[0]) < 80 && Math.abs(y1 - BUTTON[1]) < 25 && stage < 2) {
                stage++;
            }
        }

        Matcher.Image screen() {
            int[] px = Screens.background(stage * 13L + 5);
            if (stage < 2) {
                if (stage == 0) Screens.paste(px, TITLE, 540, 1026, false);
                else Screens.paste(px, SUMMARY, 540, 126, false);
                for (int y = BUTTON[1] - 28; y < BUTTON[1] + 28; y++) {
                    for (int x = BUTTON[0] - 300; x < BUTTON[0] + 300; x++) {
                        px[y * Screens.W + x] = 0xffa92835;
                    }
                }
            }
            return new Matcher.Image(px, Screens.W, Screens.H);
        }
    }

    @Test
    void confirmsAndClosesOfflineGains() throws Exception {
        Game g = new Game();
        Matcher.Image img = offline().clear(g, g.screen(), g::screen);
        assertEquals(2, g.stage);
        assertEquals(2, g.taps.size());
        assertTrue(!offline().shown(img));
        assertEquals(List.of("окно Offline Gains — подтверждаю"), g.log);
    }

    @Test
    void leavesOtherScreensAlone() throws Exception {
        Game g = new Game();
        g.stage = 2;
        offline().clear(g, g.screen(), g::screen);
        assertTrue(g.taps.isEmpty());
        assertNull(offline().clear(g, null, g::screen));
    }

    @Test
    void cardBotGetsPastOfflineGains() throws Exception {
        CardBotTest.Game g = CardBotTest.game();
        Game window = new Game();
        CardBotTest.Game wrapped = new CardBotTest.Game(g.cards) {
            @Override
            public void gesture(int x1, int y1, int x2, int y2, long ms) {
                if (window.stage < 2) window.gesture(x1, y1, x2, y2, ms);
                else super.gesture(x1, y1, x2, y2, ms);
            }

            @Override
            public int[] grab(int[] reuse) {
                return window.stage < 2 ? window.screen().argb : super.grab(reuse);
            }
        };
        CardBot.Result r = new CardBot(wrapped, CardBotTest.templates(), g.cards.readAtlas()).offline(offline()).run();
        assertTrue(r.ok, r.toString());
        assertEquals(2, window.stage);
    }

    @Test
    void findsButtonsOnRealScreensLocally() throws Exception {
        File dir = new File(System.getProperty("cards", "../../notes/screens/cards")).getParentFile();
        File confirm = new File(dir, "offline/confirm.png");
        File summary = new File(dir, "offline/summary.png");
        File main = new File(dir, "offline/main.png");
        File cards = new File(dir, "cards-menu.png");
        assumeTrue(confirm.exists() && summary.exists() && main.exists() && cards.exists(), "нет локальных снимков");
        Offline o = offline();
        assertTrue(o.shown(CardBotTest.image(confirm)));
        assertTrue(o.shown(CardBotTest.image(summary)));
        assertTrue(!o.shown(CardBotTest.image(main)));
        assertTrue(!o.shown(CardBotTest.image(cards)));
    }
}
