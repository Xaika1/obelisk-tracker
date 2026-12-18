package com.xaika.freebie;

import java.util.ArrayDeque;

public final class Collector {
    static final String GAME = "com.checkbox.minershminer";
    static final int BASE_WIDTH = 1080;
    static final long START_DELAY_MS = 5_000;
    static final long CHECK_EVERY_MS = 60_000;
    static final long DEFAULT_COOLDOWN_MS = 600_000;
    static final long MAX_VISIT_EVERY_MS = 30 * 60_000;
    static final long HOUR = 3_600_000;
    static final double THRESHOLD = 0.85;
    static final double LABEL_THRESHOLD = 0.93;
    static final int MAX_CLAIMS_PER_CYCLE = 100;
    static final int MAX_TAPS_PER_HOUR = 150;
    static final int MAX_SCROLLS = 30;
    static final int SHOT_SLOTS = 2;
    static final int ROW_CENTER_Y = 1100;
    static final int SCROLL_X = 25;
    static final int SCROLL_FROM = 1700;
    static final int SCROLL_TO = 900;
    static final long TAP_MS = 100;
    static final long SWIPE_MS = 600;
    static final long AFTER_TAP_MS = 2_500;
    static final long AFTER_SWIPE_MS = 1_200;

    public interface Device {
        String activePackage();

        String clock();

        void gesture(int x1, int y1, int x2, int y2, long durationMs) throws InterruptedException;

        int[] grab(int[] reuse) throws InterruptedException;

        void log(String line);

        long now();

        void panelVisible(boolean visible);

        void running(boolean running);

        boolean screenOn();

        void sleep(long ms) throws InterruptedException;

        void status(String text);

        default long freebieCooldownMs() {
            return 0;
        }

        default int freebieBankCap() {
            return 0;
        }

        default boolean copy(String text) {
            return false;
        }

        default void drag(int x1, int y1, int x2, int y2, long moveMs, long holdMs) throws InterruptedException {
            gesture(x1, y1, x2, y2, moveMs + holdMs);
        }

        default void dump(String name, int[] argb, int width, int height) {
        }
    }

    public interface Memory {
        int claimed();

        void claimed(int count);

        boolean on();

        void on(boolean on);
    }

    private final Device d;
    private final Memory mem;
    private final Matcher.Image storeButton;
    private final Matcher.Image storeScreen;
    private final Matcher.Image label;
    private final Matcher.Image ready;
    private final Matcher.Image close;
    private final ArrayDeque<Long> taps = new ArrayDeque<>();
    private final int[][] shots = new int[SHOT_SLOTS][];
    private volatile Thread worker;
    private int nextShot;
    private long lastReport;
    private String lastStatus = "";

    public Collector(Device device, Memory memory, Matcher.Image storeButton, Matcher.Image storeScreen,
                     Matcher.Image label, Matcher.Image ready, Matcher.Image close) {
        this.d = device;
        this.mem = memory;
        this.storeButton = storeButton;
        this.storeScreen = storeScreen;
        this.label = label;
        this.ready = ready;
        this.close = close;
    }

    public synchronized void start() {
        if (!mem.on()) {
            mem.claimed(0);
        }
        mem.on(true);
        if (worker != null) {
            return;
        }
        worker = new Thread(this::loop, "freebie");
        d.running(true);
        d.status("запущено");
        d.log("старт");
        worker.start();
    }

    public synchronized void stop(String reason) {
        mem.on(false);
        halt();
        d.running(false);
        if (!reason.isEmpty()) {
            d.status("Стоп: " + reason + "\nсобрано: " + mem.claimed());
        }
        d.log("стоп" + (reason.isEmpty() ? "" : ": " + reason));
    }

    public synchronized void halt() {
        Thread t = worker;
        worker = null;
        if (t != null) {
            t.interrupt();
        }
        dropShots();
    }

    public void resume() {
        if (mem.on()) {
            d.log("перезапуск процесса — продолжаю сбор, собрано " + mem.claimed());
            start();
        }
    }

    public boolean isRunning() {
        return worker != null;
    }

    public int claimed() {
        return mem.claimed();
    }

    public synchronized void dropShots() {
        for (int i = 0; i < SHOT_SLOTS; i++) {
            shots[i] = null;
        }
    }

    Thread worker() {
        return worker;
    }

    private boolean alive() {
        return worker == Thread.currentThread();
    }

    private void show(String text) {
        d.status(d.clock() + " " + text);
        String first = text.split("\n")[0];
        if (!first.equals(lastStatus)) {
            lastStatus = first;
            d.log(first);
        }
    }

    private void loop() {
        try {
            d.sleep(START_DELAY_MS);
            lastReport = d.now();
            while (alive()) {
                boolean visited = false;
                try {
                    d.panelVisible(false);
                    visited = cycle();
                } catch (InterruptedException e) {
                    throw e;
                } catch (Throwable t) {
                    dropShots();
                    d.log("ошибка: " + t);
                    show("ошибка, повтор через минуту");
                } finally {
                    d.panelVisible(true);
                }
                report();
                waitTapBudget();
                d.sleep(visited ? visitEvery() : CHECK_EVERY_MS);
            }
        } catch (InterruptedException ignored) {
        }
    }

    long visitEvery() {
        long cooldown = d.freebieCooldownMs();
        if (cooldown <= 0) {
            cooldown = DEFAULT_COOLDOWN_MS;
        }
        long every = cooldown * Math.max(1, d.freebieBankCap() / 2);
        return Math.max(Math.min(cooldown, MAX_VISIT_EVERY_MS), Math.min(MAX_VISIT_EVERY_MS, every));
    }

    private String nextVisit() {
        return "следующий заход через " + Math.max(1, Math.round(visitEvery() / 60_000.0)) + " мин";
    }

    private void report() {
        if (d.now() - lastReport < HOUR) {
            return;
        }
        lastReport = d.now();
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        d.log("работаю: собрано " + mem.claimed() + ", память " + usedMb + " МБ");
    }

    private int recentTaps() {
        long now = d.now();
        while (!taps.isEmpty() && now - taps.peekFirst() > HOUR) {
            taps.pollFirst();
        }
        return taps.size();
    }

    private void waitTapBudget() throws InterruptedException {
        while (true) {
            if (recentTaps() < MAX_TAPS_PER_HOUR) {
                return;
            }
            long wait = HOUR - (d.now() - taps.peekFirst()) + 1000;
            show("за час уже " + taps.size() + " нажатий — пауза " + wait / 60_000 + " мин");
            d.sleep(wait);
        }
    }

    private boolean cycle() throws InterruptedException {
        if (!d.screenOn()) {
            show("экран выключен — жду");
            return false;
        }
        if (!GAME.equals(d.activePackage())) {
            show("откройте игру — жду");
            return false;
        }
        Matcher.Image img = shot();
        if (img == null) {
            show("нет снимка экрана — жду");
            return false;
        }
        if (inStore(img)) {
            return collect(img) != null;
        }
        Matcher.Hit button = Matcher.find(img, storeButton, 0, img.height() - 300, BASE_WIDTH, img.height());
        if (button.score < THRESHOLD) {
            show("незнакомый экран — жду");
            return false;
        }
        tap(button.cx, button.cy);
        d.sleep(AFTER_TAP_MS);
        img = shot();
        if (img == null || !inStore(img)) {
            show("магазин не открылся — жду");
            return false;
        }
        d.log("открыл магазин");
        Matcher.Image last = collect(img);
        closeStore(last != null ? last : shot());
        return last != null;
    }

    private void closeStore(Matcher.Image img) throws InterruptedException {
        if (img == null || !inStore(img)) {
            return;
        }
        Matcher.Hit x = Matcher.find(img, close, 0, img.height() - 300, BASE_WIDTH, img.height());
        if (x.score < THRESHOLD) {
            d.log("кнопка закрытия магазина не найдена");
            return;
        }
        tap(x.cx, x.cy);
        d.sleep(AFTER_TAP_MS);
        Matcher.Image after = shot();
        d.log(after != null && !inStore(after) ? "закрыл магазин" : "магазин не закрылся");
    }

    private Matcher.Image collect(Matcher.Image img) throws InterruptedException {
        Matcher.Hit row = Matcher.find(img, label);
        if (row.score < LABEL_THRESHOLD) {
            img = searchFreebie(img);
            if (img == null) {
                show("ряд Freebie не найден — жду");
                return null;
            }
            row = Matcher.find(img, label);
        }
        if (readyArea(img, row).score < THRESHOLD && Math.abs(row.cy - ROW_CENTER_Y) > 200) {
            d.gesture(SCROLL_X, row.cy, SCROLL_X, ROW_CENTER_Y, SWIPE_MS);
            d.sleep(AFTER_SWIPE_MS);
            img = shot();
            if (img == null || !inStore(img)) {
                return null;
            }
            row = Matcher.find(img, label);
            if (row.score < LABEL_THRESHOLD) {
                show("ряд Freebie потерялся — жду");
                return null;
            }
        }
        int claims = 0;
        while (claims < MAX_CLAIMS_PER_CYCLE && recentTaps() < MAX_TAPS_PER_HOUR && alive()) {
            Matcher.Hit claim = findReady(img, row);
            if (claim.score < THRESHOLD) {
                break;
            }
            tap(claim.cx, claim.cy);
            claims++;
            mem.claimed(mem.claimed() + 1);
            d.sleep(AFTER_TAP_MS);
            Matcher.Image next = shot();
            if (next == null || !inStore(next)) {
                d.log("после Claim магазин не виден — проверю в следующий раз");
                return img;
            }
            img = next;
            row = Matcher.find(img, label);
            if (row.score < LABEL_THRESHOLD) {
                break;
            }
        }
        if (claims == 0) {
            show("Freebie не готов\nсобрано: " + mem.claimed() + "\n" + nextVisit());
            return img;
        }
        d.log("нажал Claim " + claims + " раз, всего " + mem.claimed());
        if (claims == MAX_CLAIMS_PER_CYCLE || recentTaps() >= MAX_TAPS_PER_HOUR) {
            d.log("Claim всё ещё зелёная — продолжу в следующий раз");
        }
        lastStatus = "";
        show("собрано!\nсобрано: " + mem.claimed() + "\n" + nextVisit());
        return img;
    }

    private boolean inStore(Matcher.Image img) {
        return Matcher.find(img, storeScreen, 600, 150, BASE_WIDTH, 420).score >= THRESHOLD;
    }

    private Matcher.Hit readyArea(Matcher.Image img, Matcher.Hit row) {
        return Matcher.find(img, ready, row.cx + 300, row.cy - 20, row.cx + 800, row.cy + 220);
    }

    private Matcher.Hit findReady(Matcher.Image img, Matcher.Hit row) {
        Matcher.Hit hit = readyArea(img, row);
        if (hit.score < THRESHOLD) {
            return hit;
        }
        int[] rgb = Matcher.meanColor(img, hit.cx, hit.cy, ready.width(), ready.height());
        boolean green = rgb[1] > rgb[0] + 50 && rgb[1] > rgb[2] + 30;
        return green ? hit : new Matcher.Hit(0, hit.cx, hit.cy);
    }

    private Matcher.Image searchFreebie(Matcher.Image start) throws InterruptedException {
        Matcher.Image prev = start;
        for (boolean up : new boolean[]{true, false}) {
            int same = 0;
            for (int i = 0; i < MAX_SCROLLS && alive(); i++) {
                int from = up ? SCROLL_TO : SCROLL_FROM;
                int to = up ? SCROLL_FROM : SCROLL_TO;
                d.gesture(SCROLL_X, from, SCROLL_X, to, SWIPE_MS);
                d.sleep(AFTER_SWIPE_MS);
                Matcher.Image img = shot();
                if (img == null || !inStore(img)) {
                    return null;
                }
                if (Matcher.find(img, label).score >= LABEL_THRESHOLD) {
                    return img;
                }
                same = sameView(prev, img) ? same + 1 : 0;
                prev = img;
                if (same > 2) {
                    break;
                }
            }
        }
        return null;
    }

    static boolean sameView(Matcher.Image a, Matcher.Image b) {
        float[] pa = a.small.p;
        float[] pb = b.small.p;
        int w = a.small.w;
        int rows = Math.min(a.small.h, 525);
        double diff = 0;
        for (int i = w * 100; i < rows * w; i++) {
            diff += Math.abs(pa[i] - pb[i]);
        }
        return diff / ((rows - 100) * w) < 1.5;
    }

    private Matcher.Image shot() throws InterruptedException {
        for (int attempt = 0; attempt < 2; attempt++) {
            int[] px = d.grab(shots[nextShot]);
            if (px != null) {
                shots[nextShot] = px;
                nextShot = (nextShot + 1) % SHOT_SLOTS;
                return new Matcher.Image(px, BASE_WIDTH, px.length / BASE_WIDTH);
            }
        }
        return null;
    }

    private void tap(int x, int y) throws InterruptedException {
        taps.addLast(d.now());
        d.gesture(x, y, x, y, TAP_MS);
    }
}
