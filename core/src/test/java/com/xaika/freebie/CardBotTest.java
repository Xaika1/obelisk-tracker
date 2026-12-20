package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CardBotTest {
    static final Matcher.Image MENU = Screens.asset("export_menu_button.png");
    static final Matcher.Image CLOSE = Screens.asset("export_close.png");
    static final Matcher.Image OPTIONS = Screens.asset("export_options.png");
    static final Matcher.Image ODDS = Screens.asset("cards_odds.png");

    static CardBot.Templates templates() {
        return new CardBot.Templates(MENU, CLOSE, OPTIONS, ODDS);
    }

    enum View { MAIN, MENU, CARDS, OTHER }

    static class Game implements Collector.Device {
        static final int[] MENU_AT = {538, 2320};
        static final int[] CLOSE_AT = {662, 2320};
        static final int[] OPTIONS_AT = {517, 1655};
        static final int[] CARDS_AT = {216, 810};
        static final int[] ODDS_AT = {850, 271};

        final FakeCards cards;
        View view = View.MAIN;
        String pkg = Collector.GAME;
        boolean screen = true;
        boolean optionsOpen;
        boolean hideUnowned;
        boolean hideMaxed = true;
        boolean stuckBoxes;
        int bannerAfterTap;
        int banner;
        boolean jumpy;
        int flingAt = -1;
        int dumps;
        int breakAfterDrags = -1;
        int offset;
        int drags;
        int framesWithHidden;
        long seed = 1;
        final List<String> log = new ArrayList<>();
        long now;

        Game(FakeCards cards) {
            this.cards = cards;
            offset = cards.length / 2;
        }

        int maxOffset() {
            return Math.max(0, cards.length - CardReader.BOTTOM);
        }

        @Override public String activePackage() { return pkg; }
        @Override public String clock() { return "00:00"; }
        @Override public long now() { return now; }
        @Override public void panelVisible(boolean visible) { }
        @Override public void running(boolean running) { }
        @Override public boolean screenOn() { return screen; }
        @Override public void sleep(long ms) { now += ms; }
        @Override public void status(String s) { }
        @Override public void log(String line) { log.add(line); }

        static boolean near(int x, int y, int[] at, int r) {
            return Math.abs(x - at[0]) <= r && Math.abs(y - at[1]) <= r;
        }

        @Override
        public void gesture(int x1, int y1, int x2, int y2, long ms) {
            switch (view) {
                case MAIN:
                    if (near(x1, y1, MENU_AT, 50)) view = View.MENU;
                    break;
                case MENU:
                    if (near(x1, y1, CLOSE_AT, 50)) view = View.MAIN;
                    else if (near(x1, y1, CARDS_AT, 60)) view = View.CARDS;
                    break;
                case OTHER:
                    if (near(x1, y1, CLOSE_AT, 50)) view = View.MAIN;
                    break;
                case CARDS:
                    if (near(x1, y1, CLOSE_AT, 50)) { view = View.MAIN; optionsOpen = false; }
                    else if (near(x1, y1, CardBot.OPTIONS_BUTTON, 20)) optionsOpen = !optionsOpen;
                    else if (optionsOpen && !stuckBoxes && near(x1, y1, CardBot.HIDE_UNOWNED, 25)) { hideUnowned = !hideUnowned; banner = bannerAfterTap; }
                    else if (optionsOpen && !stuckBoxes && near(x1, y1, CardBot.HIDE_MAXED, 25)) { hideMaxed = !hideMaxed; banner = bannerAfterTap; }
                    break;
                default:
                    break;
            }
        }

        @Override
        public void dump(String name, int[] argb, int width, int height) {
            dumps++;
        }

        @Override
        public void drag(int x1, int y1, int x2, int y2, long moveMs, long holdMs) {
            if (view != View.CARDS || optionsOpen) return;
            drags++;
            int dy = (int) Math.round((y2 - y1) * 4.3);
            if (jumpy && drags > 1 && y2 < y1) dy *= 3;
            if (flingAt == drags) dy *= 2;
            if (breakAfterDrags >= 0 && drags > breakAfterDrags) {
                view = View.OTHER;
                return;
            }
            offset = Math.max(0, Math.min(maxOffset(), offset - dy));
        }

        @Override
        public int[] grab(int[] reuse) {
            int[] px;
            switch (view) {
                case CARDS:
                    px = cards.frame(offset, seed++);
                    if (hideUnowned || hideMaxed) framesWithHidden++;
                    Screens.paste(px, ODDS, ODDS_AT[0], ODDS_AT[1], false);
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    if (optionsOpen) drawOptions(px);
                    if (banner != 0) {
                        drawBanner(px);
                        if (banner > 0) banner--;
                    }
                    return px;
                case MAIN:
                    px = Screens.background(7, reuse);
                    Screens.paste(px, MENU, MENU_AT[0], MENU_AT[1], false);
                    return px;
                case MENU:
                    px = Screens.background(9, reuse);
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    Screens.paste(px, OPTIONS, OPTIONS_AT[0], OPTIONS_AT[1], false);
                    return px;
                default:
                    px = Screens.background(11, reuse);
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    return px;
            }
        }

        private void drawOptions(int[] px) {
            for (int y = 320; y < 565; y++) {
                for (int x = 32; x < 463; x++) {
                    px[y * Screens.W + x] = 0xff140808;
                }
            }
            for (int y = 340; y < 362; y++) {
                for (int x = 58; x < 236; x += 2) {
                    px[y * Screens.W + x] = 0xffe6e632;
                }
            }
            drawBox(px, CardBot.HIDE_UNOWNED, hideUnowned);
            drawBox(px, CardBot.HIDE_MAXED, hideMaxed);
        }

        private static void drawBanner(int[] px) {
            for (int y = 270; y < 450; y++) {
                for (int x = 30; x < 400; x++) {
                    px[y * Screens.W + x] = y < 350 ? 0xffe6b43c : 0xff3a3030;
                }
            }
        }

        private static void drawBox(int[] px, int[] at, boolean on) {
            for (int y = at[1] - 25; y < at[1] + 25; y++) {
                for (int x = at[0] - 27; x < at[0] + 27; x++) {
                    boolean edge = Math.abs(y - at[1]) > 17 || Math.abs(x - at[0]) > 19;
                    int c = edge ? 0xffe08020 : 0xff283040;
                    if (on && !edge && Math.abs((x - at[0]) + (y - at[1]) / 2) < 8) c = 0xfff0f0f0;
                    px[y * Screens.W + x] = c;
                }
            }
        }
    }

    static Game game() {
        return new Game(CardReaderTest.game());
    }

    @Test
    void readsAllCardsAndRestoresBoxes() throws Exception {
        Game g = game();
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.toString());
        assertTrue(r.restored);
        CardReaderTest.expect(g.cards, r.cards);
        assertFalse(g.hideUnowned);
        assertTrue(g.hideMaxed);
        assertFalse(g.optionsOpen);
        assertEquals(View.MAIN, g.view);
        assertEquals(g.maxOffset(), g.offset);
    }

    @Test
    void scrollsWithBothBoxesOff() throws Exception {
        Game g = game();
        g.hideUnowned = true;
        g.hideMaxed = true;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.toString());
        assertTrue(g.hideUnowned);
        assertTrue(g.hideMaxed);
        assertTrue(g.drags > 3);
        assertTrue(g.framesWithHidden <= 6, "кадров со скрытыми картами " + g.framesWithHidden);
    }

    @Test
    void readsPastLockedSections() throws Exception {
        FakeCards f = CardReaderTest.game();
        for (int i = 0; i < 4; i++) {
            FakeCards.Section s = FakeCards.section("Locked " + i, false, 5 + i, 40 + i, true);
            java.util.Arrays.fill(s.rank, 0);
            java.util.Arrays.fill(s.shards, 0);
            s.locked = true;
            f.add(s);
        }
        Game g = new Game(f.build());
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.toString());
        CardReaderTest.expect(g.cards, r.cards);
        assertEquals(g.maxOffset(), g.offset);
    }

    @Test
    void recoversFromOneFling() throws Exception {
        Game g = new Game(new FakeCards().add(FakeCards.section("Ores", false, 400, 5, true)).build());
        g.offset = 0;
        g.flingAt = 5;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.toString());
        assertEquals(1, g.dumps);
        CardReaderTest.expect(g.cards, r.cards);
    }

    @Test
    void opensCardsFromAnotherMenu() throws Exception {
        Game g = game();
        g.view = View.OTHER;
        assertTrue(new CardBot(g, templates(), g.cards.readAtlas()).run().ok);
    }

    @Test
    void startsFromOpenOptionsWindow() throws Exception {
        Game g = game();
        g.view = View.CARDS;
        g.optionsOpen = true;
        g.offset = 0;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.toString());
        assertFalse(g.optionsOpen);
    }

    @Test
    void refusesWithoutGame() throws Exception {
        Game g = game();
        g.pkg = "other";
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertTrue(r.restored);
        g.pkg = Collector.GAME;
        g.screen = false;
        assertFalse(new CardBot(g, templates(), g.cards.readAtlas()).run().ok);
    }

    @Test
    void failsWhenBoxesDoNotToggle() throws Exception {
        Game g = game();
        g.stuckBoxes = true;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertTrue(r.message.contains("галочки"), r.message);
        assertTrue(r.restored);
        assertTrue(g.hideMaxed);
    }

    @Test
    void waitsOutFloorBannerOverOptions() throws Exception {
        Game g = game();
        g.bannerAfterTap = 3;
        g.banner = 2;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertTrue(r.ok, r.message);
        assertTrue(g.log.contains("карты: было Hide Unowned выкл, Hide Maxed вкл"), g.log.toString());
        assertTrue(g.hideMaxed);
        assertFalse(g.hideUnowned);
        assertTrue(r.cards.size() > 0);
    }

    @Test
    void giveUpWhenBannerNeverLeaves() throws Exception {
        Game g = game();
        g.banner = -1;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertTrue(r.message.contains("Menu Options"), r.message);
        assertTrue(g.hideMaxed);
        assertFalse(g.hideUnowned);
    }

    @Test
    void restoresBoxesWhenGameLeavesCardsMidway() throws Exception {
        Game g = game();
        g.breakAfterDrags = 4;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertTrue(r.restored, r.toString());
        assertTrue(g.hideMaxed);
        assertFalse(g.hideUnowned);
    }

    @Test
    void failsOnLostStitching() throws Exception {
        Game g = new Game(new FakeCards().add(FakeCards.section("Ores", false, 400, 5, true)).build());
        g.offset = 0;
        g.jumpy = true;
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertTrue(r.message.contains("склейка"), r.message);
        assertTrue(r.restored);
    }

    @Test
    void unknownScreenFails() throws Exception {
        Game g = new Game(CardReaderTest.game()) {
            @Override
            public int[] grab(int[] reuse) {
                return Screens.background(3, reuse);
            }
        };
        CardBot.Result r = new CardBot(g, templates(), g.cards.readAtlas()).run();
        assertFalse(r.ok);
        assertEquals("[карты: fail: не открылось меню карт]", g.log.toString());
    }

    @Test
    void readsRealOptionsWindowLocally() throws Exception {
        File dir = new File(System.getProperty("cards", "../../notes/screens/cards")).getParentFile();
        File options = new File(dir, "cards-menu-options.png");
        File menu = new File(dir, "cards-menu.png");
        File top = new File(dir, "cards/show-all/f00.png");
        File middle = new File(dir, "cards/show-all/f01.png");
        assumeTrue(options.exists() && menu.exists() && top.exists() && middle.exists(), "нет локальных снимков");
        Matcher.Image o = image(options);
        Matcher.Image m = image(menu);
        assertTrue(CardBot.optionsShown(o));
        assertFalse(CardBot.optionsShown(m));
        boolean[] b = CardBot.boxes(o);
        assertFalse(b[0]);
        assertTrue(b[1]);
        assertTrue(CardBot.boxesVisible(o));
        File banner = new File(dir, "cards/options-banner.png");
        if (banner.exists()) {
            assertFalse(CardBot.boxesVisible(image(banner)));
        }
        for (String name : new String[] {"cards/options-both-off.png", "cards/options-unowned-on.png"}) {
            File f = new File(dir, name);
            if (f.exists()) {
                assertTrue(CardBot.boxesVisible(image(f)), name);
            }
        }
        CardBot bot = new CardBot(game(), templates(), null);
        assertTrue(bot.cardsScreen(o));
        assertTrue(bot.cardsScreen(m));
        assertTrue(CardBot.atTop(image(top)));
        File locked = new File(dir, "cards/locked.png");
        if (locked.exists()) {
            assertEquals(List.of(920, 1278, 1799), CardReader.headerRows(CardReaderTest.pixels(locked), Screens.W));
        }
        assertFalse(CardBot.atTop(image(middle)));
    }

    @Test
    void writesJson() {
        List<CardReader.Card> cards = new ArrayList<>();
        cards.add(new CardReader.Card("Ores", "Tin \"Ore\"\\\n", 2, 6, 0.9f, true));
        cards.add(new CardReader.Card("Misc", null, 3, 0, Float.NaN, false));
        assertEquals("[{\"category\":\"Ores\",\"name\":\"Tin \\\"Ore\\\"\\\\\\u000a\",\"rank\":2,\"shards\":6,\"sure\":true},"
            + "{\"category\":\"Misc\",\"name\":null,\"rank\":3,\"shards\":0,\"sure\":false}]", CardBot.json(cards));
        assertEquals("неизвестно", CardBot.describe(null));
        assertEquals("Hide Unowned вкл, Hide Maxed выкл", CardBot.describe(new boolean[] {true, false}));
    }

    static Matcher.Image image(File f) throws Exception {
        int[] px = CardReaderTest.pixels(f);
        return new Matcher.Image(px, Screens.W, px.length / Screens.W);
    }
}
