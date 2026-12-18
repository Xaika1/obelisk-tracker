package com.xaika.freebie;

import java.util.ArrayList;
import java.util.List;

final class FakeGame implements Collector.Device, Collector.Memory {
    static final Matcher.Image LABEL = Screens.asset("freebie_label.png");
    static final Matcher.Image READY = Screens.asset("freebie_ready.png");
    static final Matcher.Image STORE = Screens.asset("store_screen.png");
    static final Matcher.Image BUTTON = Screens.asset("store_button.png");
    static final Matcher.Image CLOSE = Screens.asset("menu_close.png");

    static final int BUTTON_X = 540;
    static final int BUTTON_Y = 2300;
    static final int TITLE_X = 842;
    static final int TITLE_Y = 287;
    static final int LIST_TOP = 450;
    static final int LIST_BOTTOM = 2250;
    static final int LABEL_X = 260;
    static final int CLOSE_X = 670;
    static final int CLOSE_Y = 2320;

    final List<String> log = new ArrayList<>();
    final List<int[]> taps = new ArrayList<>();
    final List<int[]> swipes = new ArrayList<>();
    String pkg = Collector.GAME;
    boolean screen = true;
    boolean inStore;
    int banked;
    int rowY = 1100;
    int maxScroll = 6000;
    int scroll;
    long now;
    long cooldownMs;
    int bankCap;
    int storeOpens;
    int storeCloses;
    long stopAt = Long.MAX_VALUE;
    Collector collector;
    Runnable everyCycle;
    int cycles;
    String status = "";
    private boolean on;
    private int claimed;

    Collector collector() {
        collector = new Collector(this, this, BUTTON, STORE, LABEL, READY, CLOSE);
        return collector;
    }

    void runFor(long ms) throws InterruptedException {
        stopAt = ms;
        collector.start();
        Thread t = collector.worker();
        t.join(300_000);
        if (t.isAlive()) {
            t.interrupt();
            throw new AssertionError("collector did not stop");
        }
    }

    private int rowOnScreen() {
        return rowY - scroll;
    }

    private boolean rowVisible() {
        int y = rowOnScreen();
        return y - 30 > LIST_TOP && y + 30 < LIST_BOTTOM;
    }

    private boolean readyVisible() {
        return rowVisible() && rowOnScreen() + 160 < LIST_BOTTOM;
    }

    private int[] render(int[] reuse) {
        int[] px = Screens.background(100 + (inStore ? 1 + scroll : 0), reuse);
        if (!inStore) {
            Screens.paste(px, BUTTON, BUTTON_X, BUTTON_Y, false);
            return px;
        }
        Screens.paste(px, STORE, TITLE_X, TITLE_Y, false);
        Screens.paste(px, CLOSE, CLOSE_X, CLOSE_Y, false);
        if (rowVisible()) {
            int y = rowOnScreen();
            Screens.paste(px, LABEL, LABEL_X, y, false);
            if (readyVisible()) {
                Screens.paste(px, READY, LABEL_X + 500, y + 100, banked == 0);
            }
        }
        return px;
    }

    @Override
    public int[] grab(int[] reuse) {
        return render(reuse);
    }

    @Override
    public void gesture(int x1, int y1, int x2, int y2, long durationMs) {
        now += durationMs;
        if (x1 == x2 && y1 == y2) {
            taps.add(new int[]{x1, y1});
            if (!inStore && Math.abs(x1 - BUTTON_X) < 60 && Math.abs(y1 - BUTTON_Y) < 30) {
                inStore = true;
                storeOpens++;
            } else if (inStore && Math.abs(x1 - CLOSE_X) < 40 && Math.abs(y1 - CLOSE_Y) < 40) {
                inStore = false;
                scroll = 0;
                storeCloses++;
            } else if (inStore && readyVisible() && banked > 0
                    && Math.abs(x1 - (LABEL_X + 500)) < 80 && Math.abs(y1 - (rowOnScreen() + 100)) < 55) {
                banked--;
            }
            return;
        }
        swipes.add(new int[]{x1, y1, x2, y2});
        if (inStore) {
            scroll = Math.max(0, Math.min(maxScroll, scroll + (y1 - y2)));
        }
    }

    @Override
    public void sleep(long ms) throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        now += ms;
        if (now >= stopAt) {
            throw new InterruptedException();
        }
    }

    @Override
    public long freebieCooldownMs() {
        return cooldownMs;
    }

    @Override
    public int freebieBankCap() {
        return bankCap;
    }

    @Override
    public String activePackage() {
        return pkg;
    }

    @Override
    public String clock() {
        return "00:00";
    }

    @Override
    public void log(String line) {
        log.add(line);
    }

    @Override
    public long now() {
        return now;
    }

    @Override
    public void panelVisible(boolean visible) {
        if (!visible) {
            cycles++;
            if (everyCycle != null) {
                everyCycle.run();
            }
        }
    }

    @Override
    public void running(boolean running) {
    }

    @Override
    public boolean screenOn() {
        return screen;
    }

    @Override
    public void status(String text) {
        status = text;
    }

    @Override
    public int claimed() {
        return claimed;
    }

    @Override
    public void claimed(int count) {
        claimed = count;
    }

    @Override
    public boolean on() {
        return on;
    }

    @Override
    public void on(boolean value) {
        on = value;
    }
}
