package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ExporterTest {
    static final Matcher.Image MENU = Screens.asset("export_menu_button.png");
    static final Matcher.Image CLOSE = Screens.asset("export_close.png");
    static final Matcher.Image OPTIONS = Screens.asset("export_options.png");
    static final Matcher.Image CODES = Screens.asset("export_codes.png");
    static final Matcher.Image SUBMIT = Screens.asset("export_submit.png");
    static final Matcher.Image TYPED = Screens.asset("export_typed.png");
    static final Matcher.Image DONE = Screens.asset("export_done.png");

    static Exporter.Templates templates() {
        return new Exporter.Templates(MENU, CLOSE, OPTIONS, CODES, SUBMIT, TYPED, DONE);
    }

    enum View { MAIN, MENU, OPTIONS, CODES, STORE }

    static final class Game implements Collector.Device {
        static final int[] MENU_AT = {538, 2320};
        static final int[] CLOSE_AT = {662, 2320};
        static final int[] OPTIONS_AT = {517, 1655};
        static final int[] CODES_AT = {538, 2115};
        static final int[] SUBMIT_AT = {538, 1580};
        static final int[] TEXT_AT = {538, 1093};

        View view = View.MAIN;
        String pkg = Collector.GAME;
        boolean screen = true;
        boolean codesRemembered;
        boolean exported;
        boolean brokenKeyboard;
        boolean optionsMissing;
        boolean canCopy = true;
        boolean pasteWorks = true;
        String clipboard = "";
        int pastes;
        int ignoreSubmits;
        long doneDelayMs;
        long submittedAt = -1;
        final List<String> dumps = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        final List<int[]> taps = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        long now;

        @Override public String activePackage() { return pkg; }
        @Override public String clock() { return "00:00"; }
        @Override public long now() { return now; }
        @Override public void panelVisible(boolean visible) { }
        @Override public void running(boolean running) { }
        @Override public boolean screenOn() { return screen; }
        @Override public void sleep(long ms) { now += ms; }
        @Override public void status(String s) { }
        @Override public void log(String line) { log.add(line); }
        @Override public boolean copy(String s) { if (canCopy) clipboard = s; return canCopy; }
        @Override public void dump(String name, int[] argb, int w, int h) { dumps.add(name); }

        static boolean hit(int x, int y, int[] at, Matcher.Image tpl) {
            return Math.abs(x - at[0]) <= tpl.width() / 2 && Math.abs(y - at[1]) <= tpl.height() / 2;
        }

        @Override
        public void gesture(int x1, int y1, int x2, int y2, long ms) {
            taps.add(new int[]{x1, y1});
            switch (view) {
                case MAIN:
                    if (hit(x1, y1, MENU_AT, MENU)) view = View.MENU;
                    break;
                case STORE:
                    if (hit(x1, y1, CLOSE_AT, CLOSE)) view = View.MAIN;
                    break;
                case MENU:
                    if (hit(x1, y1, CLOSE_AT, CLOSE)) view = View.MAIN;
                    else if (!optionsMissing && hit(x1, y1, OPTIONS_AT, OPTIONS)) view = codesRemembered ? View.CODES : View.OPTIONS;
                    break;
                case OPTIONS:
                    if (hit(x1, y1, CLOSE_AT, CLOSE)) view = View.MAIN;
                    else if (hit(x1, y1, CODES_AT, CODES)) { view = View.CODES; codesRemembered = true; }
                    break;
                case CODES:
                    if (hit(x1, y1, CLOSE_AT, CLOSE)) { view = View.MAIN; text.setLength(0); }
                    else if (hit(x1, y1, SUBMIT_AT, SUBMIT)) {
                        if (ignoreSubmits > 0) ignoreSubmits--;
                        else if (text.toString().equals(Exporter.CODE)) { exported = true; submittedAt = now; }
                    }
                    else typeAt(x1, y1);
                    break;
                default:
                    break;
            }
        }

        private void typeAt(int x, int y) {
            if (brokenKeyboard) return;
            int dx = x - SUBMIT_AT[0];
            int dy = y - SUBMIT_AT[1];
            if (Math.abs(dy) < 40 && Math.abs(dx - Exporter.PASTE_DX) < 60) {
                pastes++;
                if (pasteWorks) text.append(clipboard);
                return;
            }
            if (Math.abs(dy - Exporter.ROW3) < 40 && Math.abs(dx - Exporter.BACKSPACE_DX) < 40) {
                if (text.length() > 0) text.setLength(text.length() - 1);
                return;
            }
            for (int r = 0; r < Exporter.ROWS.length; r++) {
                if (Math.abs(dy - Exporter.ROW_DY[r]) > 40) continue;
                for (int i = 0; i < Exporter.ROWS[r].length(); i++) {
                    if (Math.abs(dx - (Exporter.ROW_X0[r] + i * Exporter.KEY_STEP)) < 40) {
                        text.append(Exporter.ROWS[r].charAt(i));
                        return;
                    }
                }
            }
        }

        @Override
        public int[] grab(int[] reuse) {
            int[] px = Screens.background(view.ordinal() * 31L + 7, reuse);
            switch (view) {
                case MAIN:
                    Screens.paste(px, MENU, MENU_AT[0], MENU_AT[1], false);
                    break;
                case STORE:
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    break;
                case MENU:
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    if (!optionsMissing) Screens.paste(px, OPTIONS, OPTIONS_AT[0], OPTIONS_AT[1], false);
                    break;
                case OPTIONS:
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    Screens.paste(px, CODES, CODES_AT[0], CODES_AT[1], false);
                    break;
                case CODES:
                    Screens.paste(px, CLOSE, CLOSE_AT[0], CLOSE_AT[1], false);
                    Screens.paste(px, SUBMIT, SUBMIT_AT[0], SUBMIT_AT[1], false);
                    if (exported && now - submittedAt >= doneDelayMs) Screens.paste(px, DONE, TEXT_AT[0], TEXT_AT[1], false);
                    else if (exported) Screens.paste(px, TYPED, TEXT_AT[0], TEXT_AT[1], false);
                    else if (text.toString().equals(Exporter.CODE)) Screens.paste(px, TYPED, TEXT_AT[0], TEXT_AT[1], false);
                    break;
                default:
                    break;
            }
            return px;
        }
    }

    @Test
    void keyOffsetsMatchMeasuredKeys() {
        assertEquals(295 - 538, Exporter.offset('E')[0]);
        assertEquals(255 - 538, Exporter.offset('X')[0]);
        assertEquals(1222 - 1580, Exporter.offset('P')[1]);
        assertTrue(Math.abs(975 - 538 - Exporter.offset('P')[0]) <= 4);
    }

    @Test
    void exportsFromMainScreenAndReturns() throws Exception {
        Game g = new Game();
        Exporter.Result r = new Exporter(g, templates()).run();
        assertTrue(r.ok, r.toString());
        assertTrue(g.exported);
        assertEquals(View.MAIN, g.view);
    }

    @Test
    void waitsForSlowConfirmation() throws Exception {
        Game g = new Game();
        g.doneDelayMs = 8_000;
        assertTrue(new Exporter(g, templates()).run().ok);
        assertEquals(View.MAIN, g.view);
    }

    @Test
    void pressesSubmitAgainWhenFirstTapIsLost() throws Exception {
        Game g = new Game();
        g.ignoreSubmits = 1;
        assertTrue(new Exporter(g, templates()).run().ok);
        assertTrue(g.log.contains("EXPORTSTATS: Submit не сработал — нажимаю ещё раз"), g.log.toString());
    }

    @Test
    void savesScreenWhenGameNeverConfirms() throws Exception {
        Game g = new Game();
        g.ignoreSubmits = 5;
        Exporter.Result r = new Exporter(g, templates()).run();
        assertTrue(!r.ok);
        assertEquals(List.of("export-unconfirmed"), g.dumps);
        assertEquals(View.MAIN, g.view);
    }

    @Test
    void pastesCodeInsteadOfTyping() throws Exception {
        Game g = new Game();
        Exporter e = new Exporter(g, templates());
        assertTrue(e.run().ok);
        assertTrue(g.exported);
        assertEquals(1, g.pastes);
        assertTrue(e.taps() <= 6, "taps " + e.taps());
    }

    @Test
    void typesWhenPasteDoesNothing() throws Exception {
        Game g = new Game();
        g.pasteWorks = false;
        assertTrue(new Exporter(g, templates()).run().ok);
        assertTrue(g.exported);
        assertEquals(1, g.pastes);
    }

    @Test
    void clearsWrongPasteAndTypes() throws Exception {
        Game g = new Game();
        g.clipboard = "JUNK";
        g.canCopy = false;
        Exporter e = new Exporter(g, templates());
        assertTrue(e.run().ok);
        assertEquals(0, g.pastes);
        g.exported = false;
        g.canCopy = true;
        g.text.append("AB");
        assertTrue(new Exporter(g, templates()).run().ok);
        assertTrue(g.exported);
    }

    @Test
    void typesWhenClipboardUnavailable() throws Exception {
        Game g = new Game();
        g.canCopy = false;
        Exporter e = new Exporter(g, templates());
        assertTrue(e.run().ok);
        assertEquals(0, g.pastes);
        assertTrue(e.taps() >= Exporter.CODE.length());
    }

    @Test
    void secondRunUsesRememberedCodesTab() throws Exception {
        Game g = new Game();
        assertTrue(new Exporter(g, templates()).run().ok);
        g.exported = false;
        Exporter again = new Exporter(g, templates());
        assertTrue(again.run().ok);
        assertTrue(g.exported);
        assertEquals(View.MAIN, g.view);
    }

    @Test
    void closesOtherMenuFirst() throws Exception {
        Game g = new Game();
        g.view = View.STORE;
        assertTrue(new Exporter(g, templates()).run().ok);
        assertEquals(View.MAIN, g.view);
    }

    @Test
    void doesNothingWhenGameNotShown() throws Exception {
        Game g = new Game();
        g.pkg = "com.other";
        assertFalse(new Exporter(g, templates()).run().ok);
        assertTrue(g.taps.isEmpty());
        g.pkg = Collector.GAME;
        g.screen = false;
        assertFalse(new Exporter(g, templates()).run().ok);
        assertTrue(g.taps.isEmpty());
    }

    @Test
    void stopsAndClosesWhenKeyboardDoesNotType() throws Exception {
        Game g = new Game();
        g.brokenKeyboard = true;
        Exporter e = new Exporter(g, templates());
        Exporter.Result r = e.run();
        assertFalse(r.ok);
        assertFalse(g.exported);
        assertEquals(View.MAIN, g.view);
        assertTrue(e.taps() < 2 * Exporter.CODE.length() + 2 * Exporter.BACKSPACES + 9, "taps " + e.taps());
    }

    @Test
    void stopsWhenOptionsMissing() throws Exception {
        Game g = new Game();
        g.optionsMissing = true;
        Exporter.Result r = new Exporter(g, templates()).run();
        assertFalse(r.ok);
        assertEquals(View.MAIN, g.view);
        assertTrue(g.taps.size() <= 2);
    }

    static Matcher.Image real(File dir, String name) throws IOException {
        BufferedImage img = ImageIO.read(new File(dir, name));
        int w = img.getWidth();
        int h = img.getHeight();
        return new Matcher.Image(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    @Test
    void templatesMatchRealScreensLocally() throws Exception {
        File dir = new File(System.getProperty("screens", "../screens/export"));
        assumeTrue(new File(dir, "codes.png").isFile(), "нет локальных снимков");
        Matcher.Image game = real(dir, "game.png");
        Matcher.Image menu = real(dir, "menu.png");
        Matcher.Image options = real(dir, "options.png");
        Matcher.Image codes = real(dir, "codes.png");
        Matcher.Image typed = real(dir, "typed.png");
        Matcher.Image done = real(dir, "submitted.png");
        assertTrue(Matcher.find(game, MENU).score >= Exporter.THRESHOLD);
        assertTrue(Matcher.find(menu, OPTIONS).score >= Exporter.THRESHOLD);
        assertTrue(Matcher.find(menu, CLOSE).score >= Exporter.THRESHOLD);
        assertTrue(Matcher.find(options, CODES).score >= Exporter.THRESHOLD);
        assertTrue(Matcher.find(codes, SUBMIT).score >= Exporter.THRESHOLD);
        assertTrue(Matcher.find(typed, TYPED).score >= Exporter.TEXT_THRESHOLD);
        assertTrue(Matcher.find(done, DONE).score >= Exporter.TEXT_THRESHOLD);
        assertTrue(Matcher.find(game, OPTIONS).score < Exporter.THRESHOLD);
        assertTrue(Matcher.find(game, SUBMIT).score < Exporter.THRESHOLD);
        assertTrue(Matcher.find(codes, TYPED).score < Exporter.TEXT_THRESHOLD);
        assertTrue(Matcher.find(typed, DONE).score < Exporter.TEXT_THRESHOLD);
    }
}
