package com.xaika.freebie;

import java.util.Collections;
import java.util.List;

public final class CardBot {
    static final double THRESHOLD = 0.85;
    static final long TAP_MS = 100;
    static final long AFTER_TAP_MS = 1_500;
    static final long AFTER_DRAG_MS = 700;
    static final int ATTEMPTS = 3;
    static final int BOTTOM_BAR = 600;
    static final int CARDS_DX = -302;
    static final int CARDS_DY = -840;
    static final int[] OPTIONS_BUTTON = {80, 271};
    static final int[] HIDE_UNOWNED = {80, 415};
    static final int[] HIDE_MAXED = {80, 498};
    static final int BOX = 26;
    static final int BOX_ON = 200;
    static final int FRAME = 38;
    static final int FRAME_ON = 900;
    static final int CLEAR_TRIES = 10;
    static final long CLEAR_GAP_MS = 500;
    static final int OPEN_POLLS = 4;
    static final int TITLE_X0 = 55;
    static final int TITLE_X1 = 240;
    static final int TITLE_Y0 = 335;
    static final int TITLE_Y1 = 365;
    static final int TITLE_ON = 200;
    static final int TOP_HEADER = 801;
    static final int TOP_TOLERANCE = 12;
    static final int DRAG_X = 540;
    static final int DRAG_FROM = 1900;
    static final int DRAG_TO = 1700;
    static final int UP_FROM = 900;
    static final int UP_TO = 2000;
    static final long DRAG_MS = 600;
    static final long HOLD_MS = 800;
    static final int MAX_UP = 30;
    static final int BACK_FROM = 1700;
    static final int BACK_TO = 1800;
    static final int RETRIES = 2;
    static final int MAX_FRAMES = 80;
    static final int STILL_FRAMES = 2;

    public static final class Templates {
        final Matcher.Image menuButton;
        final Matcher.Image close;
        final Matcher.Image options;
        final Matcher.Image cardOdds;

        public Templates(Matcher.Image menuButton, Matcher.Image close, Matcher.Image options, Matcher.Image cardOdds) {
            this.menuButton = menuButton;
            this.close = close;
            this.options = options;
            this.cardOdds = cardOdds;
        }
    }

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final List<CardReader.Card> cards;
        public final boolean restored;

        Result(boolean ok, String message, List<CardReader.Card> cards, boolean restored) {
            this.ok = ok;
            this.message = message;
            this.cards = cards;
            this.restored = restored;
        }

        @Override
        public String toString() {
            return (ok ? "ok: " : "fail: ") + message + (restored ? "" : " (галочки не восстановлены)");
        }
    }

    private final Collector.Device d;
    private final Templates t;
    private final CardReader.Atlas atlas;
    private int[] buffer;
    private Offline offline;
    private boolean[] saved;

    public CardBot(Collector.Device device, Templates templates, CardReader.Atlas atlas) {
        this.d = device;
        this.t = templates;
        this.atlas = atlas;
    }

    public CardBot offline(Offline offline) {
        this.offline = offline;
        return this;
    }

    private Matcher.Image settle(Matcher.Image img) throws InterruptedException {
        return offline == null || img == null ? img : offline.clear(d, img, this::shot);
    }

    public Result run() throws InterruptedException {
        d.panelVisible(false);
        saved = null;
        Result r = null;
        boolean restored = false;
        try {
            r = steps();
        } finally {
            try {
                restored = restore();
                if (restored && d.screenOn() && Collector.GAME.equals(d.activePackage())) {
                    leave();
                }
            } finally {
                buffer = null;
                d.panelVisible(true);
                if (!restored) {
                    d.log("карты: галочки не восстановлены, было " + describe(saved));
                }
            }
        }
        r = new Result(r.ok, r.message, r.cards, restored);
        d.log("карты: " + r);
        return r;
    }

    public static String json(List<CardReader.Card> cards) {
        StringBuilder out = new StringBuilder("[");
        for (CardReader.Card c : cards) {
            if (out.length() > 1) {
                out.append(',');
            }
            out.append("{\"category\":").append(quote(c.category))
                .append(",\"name\":").append(c.name == null ? "null" : quote(c.name))
                .append(",\"rank\":").append(c.rank)
                .append(",\"shards\":").append(c.shards)
                .append(",\"sure\":").append(c.sure)
                .append('}');
        }
        return out.append(']').toString();
    }

    public static String quote(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') {
                out.append('\\').append(ch);
            } else if (ch < 0x20) {
                out.append(String.format("\\u%04x", (int) ch));
            } else {
                out.append(ch);
            }
        }
        return out.append('"').toString();
    }

    public static String describe(boolean[] boxes) {
        if (boxes == null) {
            return "неизвестно";
        }
        return "Hide Unowned " + (boxes[0] ? "вкл" : "выкл") + ", Hide Maxed " + (boxes[1] ? "вкл" : "выкл");
    }

    private Result fail(String message) {
        return new Result(false, message, Collections.emptyList(), true);
    }

    private Result steps() throws InterruptedException {
        if (!d.screenOn()) {
            return fail("экран выключен");
        }
        if (!Collector.GAME.equals(d.activePackage())) {
            return fail("игра не на экране");
        }
        Matcher.Image img = settle(shot());
        if (img == null) {
            return fail("нет снимка экрана");
        }
        if (!cardsScreen(img)) {
            if (!openCards(img)) {
                return fail("не открылось меню карт");
            }
        }
        img = optionsOpen();
        if (img == null) {
            return fail("не открылось окно Menu Options");
        }
        img = clearOptions(img);
        if (img == null) {
            return fail("окно Menu Options закрыто баннером этажа");
        }
        boolean[] was = boxes(img);
        saved = was;
        d.log("карты: было " + describe(was));
        if (!setBoxes(img, new boolean[] {false, false})) {
            return fail("не переключились галочки");
        }
        if (!closeOptions()) {
            return fail("не закрылось окно Menu Options");
        }
        if (!toTop()) {
            return fail("не долистал до начала списка");
        }
        CardReader reader = new CardReader(atlas);
        img = shot();
        if (img == null) {
            return fail("нет снимка экрана");
        }
        reader.add(img.argb, img.width(), img.height());
        int still = 0;
        StringBuilder moves = new StringBuilder();
        while (still < STILL_FRAMES) {
            if (reader.frames() >= MAX_FRAMES) {
                return fail("список не кончился за " + MAX_FRAMES + " кадров");
            }
            drag(DRAG_FROM, DRAG_TO);
            img = shot();
            if (img == null) {
                return fail("нет снимка экрана");
            }
            int moved = reader.add(img.argb, img.width(), img.height());
            for (int retry = 0; moved < 0 && retry < RETRIES; retry++) {
                d.log("карты: склейка не сошлась после кадра " + reader.frames() + ", заголовки " + CardReader.headerRows(img.argb, img.width()) + " — отматываю");
                if (retry == 0) {
                    d.dump("cards-lost", img.argb, img.width(), img.height());
                }
                drag(BACK_FROM, BACK_TO);
                img = shot();
                if (img == null) {
                    return fail("нет снимка экрана");
                }
                moved = reader.add(img.argb, img.width(), img.height());
            }
            if (moved < 0) {
                return fail("сбилась склейка кадров на кадре " + reader.frames());
            }
            moves.append(moved).append(' ');
            still = moved == 0 ? still + 1 : 0;
        }
        d.log("карты: сдвиги " + moves.toString().trim());
        List<CardReader.Card> cards = reader.result();
        if (cards.isEmpty()) {
            return fail("карты не распознаны");
        }
        return new Result(true, "прочитано " + cards.size() + " карт, кадров " + reader.frames(), cards, true);
    }

    private boolean restore() throws InterruptedException {
        if (saved == null) {
            return true;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            Matcher.Image img = settle(shot());
            if (img == null) {
                continue;
            }
            if (!cardsScreen(img) && !openCards(img)) {
                continue;
            }
            img = clearOptions(optionsOpen());
            if (img == null) {
                continue;
            }
            if (setBoxes(img, saved) && closeOptions()) {
                saved = null;
                return true;
            }
        }
        return false;
    }

    private void leave() throws InterruptedException {
        Matcher.Image img = shot();
        if (img == null || !cardsScreen(img)) {
            return;
        }
        Matcher.Hit close = bottom(img, t.close);
        if (close.score >= THRESHOLD) {
            tap(close.cx, close.cy);
            d.sleep(AFTER_TAP_MS);
        }
    }

    boolean cardsScreen(Matcher.Image img) {
        return Matcher.find(img, t.cardOdds, 0, 0, Collector.BASE_WIDTH, 400).score >= THRESHOLD;
    }

    private boolean openCards(Matcher.Image img) throws InterruptedException {
        Matcher.Hit options = Matcher.find(img, t.options);
        if (options.score < THRESHOLD) {
            Matcher.Hit menu = bottom(img, t.menuButton);
            if (menu.score < THRESHOLD) {
                Matcher.Hit close = bottom(img, t.close);
                if (close.score < THRESHOLD) {
                    return false;
                }
                tap(close.cx, close.cy);
                d.sleep(AFTER_TAP_MS);
                img = shot();
                if (img == null) {
                    return false;
                }
                if (cardsScreen(img)) {
                    return true;
                }
                options = Matcher.find(img, t.options);
                if (options.score < THRESHOLD) {
                    menu = bottom(img, t.menuButton);
                    if (menu.score < THRESHOLD) {
                        return false;
                    }
                }
            }
            if (options.score < THRESHOLD) {
                tap(menu.cx, menu.cy);
                img = waitFor(t.options);
                if (img == null) {
                    return false;
                }
                options = Matcher.find(img, t.options);
            }
        }
        tap(options.cx + CARDS_DX, options.cy + CARDS_DY);
        for (int i = 0; i < ATTEMPTS; i++) {
            d.sleep(AFTER_TAP_MS);
            img = shot();
            if (img != null && cardsScreen(img)) {
                return true;
            }
        }
        return false;
    }

    static boolean optionsShown(Matcher.Image img) {
        int[] px = img.argb;
        int w = img.width();
        int n = 0;
        for (int y = TITLE_Y0; y < TITLE_Y1; y++) {
            for (int x = TITLE_X0; x < TITLE_X1; x++) {
                int p = px[y * w + x];
                if (((p >> 16) & 255) > 200 && ((p >> 8) & 255) > 200 && (p & 255) < 100) {
                    n++;
                }
            }
        }
        return n >= TITLE_ON;
    }

    static boolean box(Matcher.Image img, int[] at) {
        int[] px = img.argb;
        int w = img.width();
        int n = 0;
        for (int y = at[1] - BOX; y < at[1] + BOX; y++) {
            for (int x = at[0] - BOX - 2; x < at[0] + BOX; x++) {
                int p = px[y * w + x];
                if (Math.min((p >> 16) & 255, Math.min((p >> 8) & 255, p & 255)) > 215) {
                    n++;
                }
            }
        }
        return n >= BOX_ON;
    }

    static int frame(Matcher.Image img, int[] at) {
        int[] px = img.argb;
        int w = img.width();
        int n = 0;
        for (int y = at[1] - FRAME; y < at[1] + FRAME; y++) {
            for (int x = at[0] - FRAME; x < at[0] + FRAME; x++) {
                int p = px[y * w + x];
                int r = (p >> 16) & 255;
                int g = (p >> 8) & 255;
                int b = p & 255;
                if (r > 190 && g > 90 && g < 190 && b < 90) {
                    n++;
                }
            }
        }
        return n;
    }

    static boolean boxesVisible(Matcher.Image img) {
        return frame(img, HIDE_UNOWNED) >= FRAME_ON && frame(img, HIDE_MAXED) >= FRAME_ON;
    }

    private Matcher.Image clearOptions(Matcher.Image img) throws InterruptedException {
        for (int i = 0; i < CLEAR_TRIES; i++) {
            if (img != null && optionsShown(img) && boxesVisible(img)) {
                return img;
            }
            d.sleep(CLEAR_GAP_MS);
            img = shot();
        }
        if (img != null) {
            d.dump("cards-options", img.argb, img.width(), img.height());
        }
        return null;
    }

    static boolean[] boxes(Matcher.Image img) {
        return new boolean[] {box(img, HIDE_UNOWNED), box(img, HIDE_MAXED)};
    }

    private Matcher.Image optionsOpen() throws InterruptedException {
        Matcher.Image img = shot();
        if (img != null && optionsShown(img)) {
            return img;
        }
        for (int i = 0; i < ATTEMPTS; i++) {
            tap(OPTIONS_BUTTON[0], OPTIONS_BUTTON[1]);
            d.sleep(AFTER_TAP_MS);
            for (int k = 0; k < OPEN_POLLS; k++) {
                img = shot();
                if (img != null && optionsShown(img)) {
                    return img;
                }
                d.sleep(CLEAR_GAP_MS);
            }
        }
        return null;
    }

    private boolean closeOptions() throws InterruptedException {
        for (int i = 0; i < ATTEMPTS; i++) {
            tap(OPTIONS_BUTTON[0], OPTIONS_BUTTON[1]);
            d.sleep(AFTER_TAP_MS);
            Matcher.Image img = shot();
            if (img != null && !optionsShown(img)) {
                return true;
            }
        }
        return false;
    }

    private boolean setBoxes(Matcher.Image img, boolean[] want) throws InterruptedException {
        int[][] at = {HIDE_UNOWNED, HIDE_MAXED};
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            boolean[] now = boxes(img);
            boolean changed = false;
            for (int i = 0; i < at.length; i++) {
                if (now[i] != want[i]) {
                    tap(at[i][0], at[i][1]);
                    d.sleep(AFTER_TAP_MS);
                    changed = true;
                }
            }
            if (!changed) {
                return true;
            }
            img = clearOptions(shot());
            if (img == null) {
                return false;
            }
        }
        boolean[] now = boxes(img);
        if (now[0] != want[0] || now[1] != want[1]) {
            d.dump("cards-options", img.argb, img.width(), img.height());
            return false;
        }
        return true;
    }

    static boolean atTop(Matcher.Image img) {
        for (int y : CardReader.headerRows(img.argb, img.width())) {
            if (Math.abs(y - TOP_HEADER) <= TOP_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    private boolean toTop() throws InterruptedException {
        int top = 0;
        for (int i = 0; i < MAX_UP; i++) {
            drag(UP_FROM, UP_TO);
            Matcher.Image img = shot();
            top = img != null && atTop(img) ? top + 1 : 0;
            if (top == 2) {
                return true;
            }
        }
        return false;
    }

    private void drag(int from, int to) throws InterruptedException {
        d.drag(DRAG_X, from, DRAG_X, to, DRAG_MS, HOLD_MS);
        d.sleep(AFTER_DRAG_MS);
    }

    private Matcher.Hit bottom(Matcher.Image img, Matcher.Image tpl) {
        return Matcher.find(img, tpl, 0, img.height() - BOTTOM_BAR, Collector.BASE_WIDTH, img.height());
    }

    private Matcher.Image waitFor(Matcher.Image tpl) throws InterruptedException {
        for (int i = 0; i < ATTEMPTS; i++) {
            d.sleep(AFTER_TAP_MS);
            Matcher.Image img = shot();
            if (img != null && Matcher.find(img, tpl).score >= THRESHOLD) {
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

    private void tap(int x, int y) throws InterruptedException {
        d.gesture(x, y, x, y, TAP_MS);
    }
}
