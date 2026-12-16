package com.xaika.freebie;

public final class Offline {
    static final double THRESHOLD = 0.85;
    static final long TAP_MS = 100;
    static final long AFTER_TAP_MS = 2_000;
    static final int STEPS = 4;
    static final int TITLE_BAND = 1300;
    static final int[] BUTTON = {540, 2290};
    static final int BUTTON_W = 280;
    static final int BUTTON_H = 42;

    private final Matcher.Image title;
    private final Matcher.Image summary;

    public Offline(Matcher.Image title, Matcher.Image summary) {
        this.title = title;
        this.summary = summary;
    }

    public interface Shot {
        Matcher.Image take() throws InterruptedException;
    }

    public Matcher.Image clear(Collector.Device d, Matcher.Image img, Shot shot) throws InterruptedException {
        for (int i = 0; i < STEPS && img != null && shown(img); i++) {
            if (i == 0) {
                d.log("окно Offline Gains — подтверждаю");
            }
            d.gesture(BUTTON[0], BUTTON[1], BUTTON[0], BUTTON[1], TAP_MS);
            d.sleep(AFTER_TAP_MS);
            img = shot.take();
        }
        return img;
    }

    boolean shown(Matcher.Image img) {
        int w = img.width();
        boolean window = Matcher.find(img, title, 0, 0, w, TITLE_BAND).score >= THRESHOLD
            || Matcher.find(img, summary, 0, 0, w, TITLE_BAND).score >= THRESHOLD;
        return window && red(Matcher.meanColor(img, BUTTON[0], BUTTON[1], BUTTON_W, BUTTON_H));
    }

    static boolean red(int[] c) {
        return c[0] > 140 && c[1] < 70 && c[2] < 85;
    }
}
