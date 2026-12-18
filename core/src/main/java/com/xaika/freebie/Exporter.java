package com.xaika.freebie;

public final class Exporter {
    static final String CODE = "EXPORTSTATS";
    static final double THRESHOLD = 0.85;
    static final double TEXT_THRESHOLD = 0.9;
    static final long TAP_MS = 100;
    static final long KEY_MS = 80;
    static final long AFTER_TAP_MS = 1_800;
    static final long AFTER_KEY_MS = 350;
    static final int ATTEMPTS = 3;
    static final int DONE_ATTEMPTS = 6;
    static final int BACKSPACES = 16;
    static final int BOTTOM_BAR = 600;
    static final int ROW1 = -358;
    static final int ROW2 = -260;
    static final int ROW3 = -165;
    static final double KEY_STEP = 97.5;
    static final String[] ROWS = {"QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"};
    static final int[] ROW_DY = {ROW1, ROW2, ROW3};
    static final int[] ROW_X0 = {-438, -413, -381};
    static final int BACKSPACE_DX = 322;
    static final int PASTE_DX = 305;

    public static final class Templates {
        final Matcher.Image menuButton;
        final Matcher.Image close;
        final Matcher.Image options;
        final Matcher.Image codes;
        final Matcher.Image submit;
        final Matcher.Image typed;
        final Matcher.Image done;

        public Templates(Matcher.Image menuButton, Matcher.Image close, Matcher.Image options, Matcher.Image codes,
                         Matcher.Image submit, Matcher.Image typed, Matcher.Image done) {
            this.menuButton = menuButton;
            this.close = close;
            this.options = options;
            this.codes = codes;
            this.submit = submit;
            this.typed = typed;
            this.done = done;
        }
    }

    public static final class Result {
        public final boolean ok;
        public final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }

        @Override
        public String toString() {
            return (ok ? "ok: " : "fail: ") + message;
        }
    }

    private final Collector.Device d;
    private final Templates t;
    private int[] buffer;
    private Offline offline;
    private int taps;

    public Exporter(Collector.Device device, Templates templates) {
        this.d = device;
        this.t = templates;
    }

    int taps() {
        return taps;
    }

    public Exporter offline(Offline offline) {
        this.offline = offline;
        return this;
    }

    private Matcher.Image settle(Matcher.Image img) throws InterruptedException {
        return offline == null || img == null ? img : offline.clear(d, img, this::shot);
    }

    public Result run() throws InterruptedException {
        d.panelVisible(false);
        try {
            Result r = steps();
            d.log("EXPORTSTATS: " + r.message);
            return r;
        } finally {
            buffer = null;
            d.panelVisible(true);
        }
    }

    private Result fail(String message) throws InterruptedException {
        Matcher.Image img = shot();
        if (img != null) {
            Matcher.Hit close = bottom(img, t.close);
            if (close.score >= THRESHOLD) {
                tap(close.cx, close.cy, TAP_MS);
                d.sleep(AFTER_TAP_MS);
            }
        }
        return new Result(false, message);
    }

    private Result steps() throws InterruptedException {
        if (!d.screenOn()) {
            return new Result(false, "экран выключен");
        }
        if (!Collector.GAME.equals(d.activePackage())) {
            return new Result(false, "игра не на экране");
        }
        Matcher.Image img = settle(shot());
        if (img == null) {
            return new Result(false, "нет снимка экрана");
        }
        Matcher.Hit submit = Matcher.find(img, t.submit);
        if (submit.score < THRESHOLD) {
            Matcher.Hit options = Matcher.find(img, t.options);
            if (options.score < THRESHOLD) {
                Matcher.Hit menu = bottom(img, t.menuButton);
                if (menu.score < THRESHOLD) {
                    Matcher.Hit close = bottom(img, t.close);
                    if (close.score >= THRESHOLD) {
                        tap(close.cx, close.cy, TAP_MS);
                        d.sleep(AFTER_TAP_MS);
                        img = shot();
                        menu = img == null ? Matcher.Hit.none() : bottom(img, t.menuButton);
                    }
                }
                if (menu.score < THRESHOLD) {
                    return new Result(false, "незнакомый экран — откройте главный экран игры");
                }
                tap(menu.cx, menu.cy, TAP_MS);
                img = waitFor(t.options, false);
                if (img == null) {
                    return fail("меню не открылось");
                }
                options = Matcher.find(img, t.options);
            }
            tap(options.cx, options.cy, TAP_MS);
            d.sleep(AFTER_TAP_MS);
            img = shot();
            if (img == null) {
                return fail("нет снимка экрана");
            }
            submit = Matcher.find(img, t.submit);
            if (submit.score < THRESHOLD) {
                Matcher.Hit codes = bottom(img, t.codes);
                if (codes.score < THRESHOLD) {
                    return fail("не нашёл Codes в Options");
                }
                tap(codes.cx, codes.cy, TAP_MS);
                img = waitFor(t.submit, false);
                if (img == null) {
                    return fail("окно кодов не открылось");
                }
                submit = Matcher.find(img, t.submit);
            }
        }
        boolean typed = false;
        boolean dirty = false;
        if (d.copy(CODE)) {
            tap(submit.cx + PASTE_DX, submit.cy, TAP_MS);
            d.sleep(AFTER_KEY_MS);
            typed = typed(submit);
            dirty = !typed;
        }
        for (int attempt = 0; attempt < 2 && !typed; attempt++) {
            if (attempt > 0 || dirty) {
                for (int i = 0; i < BACKSPACES; i++) {
                    key(submit, BACKSPACE_DX, ROW3);
                }
            }
            for (char c : CODE.toCharArray()) {
                int[] k = offset(c);
                key(submit, k[0], k[1]);
            }
            d.sleep(AFTER_KEY_MS);
            typed = typed(submit);
        }
        if (!typed) {
            return fail("код не набрался");
        }
        tap(submit.cx, submit.cy, TAP_MS);
        img = waitFor(t.done, true, DONE_ATTEMPTS);
        if (img == null && typed(submit)) {
            d.log("EXPORTSTATS: Submit не сработал — нажимаю ещё раз");
            tap(submit.cx, submit.cy, TAP_MS);
            img = waitFor(t.done, true, DONE_ATTEMPTS);
        }
        if (img == null) {
            Matcher.Image last = shot();
            if (last != null) {
                d.dump("export-unconfirmed", last.argb, last.width(), last.height());
            }
            return fail("игра не подтвердила выгрузку");
        }
        Matcher.Hit close = bottom(img, t.close);
        if (close.score >= THRESHOLD) {
            tap(close.cx, close.cy, TAP_MS);
            d.sleep(AFTER_TAP_MS);
        }
        return new Result(true, "выгрузка в буфере");
    }

    private boolean typed(Matcher.Hit submit) throws InterruptedException {
        Matcher.Image img = shot();
        return img != null && Matcher.find(img, t.typed, 0, submit.cy - 600, Collector.BASE_WIDTH, submit.cy - 300).score >= TEXT_THRESHOLD;
    }

    static int[] offset(char c) {
        for (int r = 0; r < ROWS.length; r++) {
            int i = ROWS[r].indexOf(c);
            if (i >= 0) {
                return new int[]{(int) Math.round(ROW_X0[r] + i * KEY_STEP), ROW_DY[r]};
            }
        }
        throw new IllegalArgumentException(String.valueOf(c));
    }

    private void key(Matcher.Hit submit, int dx, int dy) throws InterruptedException {
        tap(submit.cx + dx, submit.cy + dy, KEY_MS);
        d.sleep(AFTER_KEY_MS);
    }

    private Matcher.Hit bottom(Matcher.Image img, Matcher.Image tpl) {
        return Matcher.find(img, tpl, 0, img.height() - BOTTOM_BAR, Collector.BASE_WIDTH, img.height());
    }

    private Matcher.Image waitFor(Matcher.Image tpl, boolean text) throws InterruptedException {
        return waitFor(tpl, text, ATTEMPTS);
    }

    private Matcher.Image waitFor(Matcher.Image tpl, boolean text, int attempts) throws InterruptedException {
        double need = text ? TEXT_THRESHOLD : THRESHOLD;
        for (int i = 0; i < attempts; i++) {
            d.sleep(AFTER_TAP_MS);
            Matcher.Image img = shot();
            if (img != null && Matcher.find(img, tpl).score >= need) {
                return img;
            }
        }
        return null;
    }

    private Matcher.Image shot() throws InterruptedException {
        int[] px = d.grab(buffer);
        if (px == null) {
            return null;
        }
        buffer = px;
        return new Matcher.Image(px, Collector.BASE_WIDTH, px.length / Collector.BASE_WIDTH);
    }

    private void tap(int x, int y, long ms) throws InterruptedException {
        taps++;
        d.gesture(x, y, x, y, ms);
    }
}
