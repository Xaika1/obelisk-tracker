package com.xaika.freebie;

import java.util.ArrayList;
import java.util.List;

public final class Matcher {
    public static final int SCALE = 4;
    static final int CANDIDATES = 6;
    private static final int STEP = 1;
    private static final int FULL_RADIUS = 8;

    private Matcher() {
    }

    static float luma(int argb) {
        return ((argb >> 16) & 255) * 0.299f + ((argb >> 8) & 255) * 0.587f + (argb & 255) * 0.114f;
    }

    public static final class Gray {
        public final int w;
        public final int h;
        public final float[] p;
        private double[] sum;
        private double[] sq;

        Gray(int w, int h, float[] p) {
            this.w = w;
            this.h = h;
            this.p = p;
        }

        void integrals() {
            if (sum != null) {
                return;
            }
            int stride = w + 1;
            sum = new double[(h + 1) * stride];
            sq = new double[(h + 1) * stride];
            for (int y = 0; y < h; y++) {
                double rowSum = 0;
                double rowSq = 0;
                for (int x = 0; x < w; x++) {
                    double v = p[y * w + x];
                    rowSum += v;
                    rowSq += v * v;
                    int at = (y + 1) * stride + x + 1;
                    int above = y * stride + x + 1;
                    sum[at] = sum[above] + rowSum;
                    sq[at] = sq[above] + rowSq;
                }
            }
        }

        double box(double[] table, int x, int y, int bw, int bh) {
            int stride = w + 1;
            int bottom = (y + bh) * stride + x;
            int top = y * stride + x;
            return table[bottom + bw] - table[top + bw] - table[bottom] + table[top];
        }
    }

    public static final class Image {
        public final int[] argb;
        public final Gray small;
        private final int w;
        private final int h;
        private Gray full;
        private Zero zFull;
        private Zero zSmall;

        public Image(int[] argb, int w, int h) {
            this.argb = argb;
            this.w = w;
            this.h = h;
            int sw = w / SCALE;
            int sh = h / SCALE;
            float[] p = new float[sw * sh];
            for (int y = 0; y < sh; y++) {
                for (int x = 0; x < sw; x++) {
                    float total = 0;
                    for (int dy = 0; dy < SCALE; dy++) {
                        int row = (y * SCALE + dy) * w + x * SCALE;
                        for (int dx = 0; dx < SCALE; dx++) {
                            total += luma(argb[row + dx]);
                        }
                    }
                    p[y * sw + x] = total / (SCALE * SCALE);
                }
            }
            small = new Gray(sw, sh, p);
        }

        public int width() {
            return w;
        }

        public int height() {
            return h;
        }

        Gray full() {
            if (full == null) {
                float[] p = new float[w * h];
                for (int i = 0; i < p.length; i++) {
                    p[i] = luma(argb[i]);
                }
                full = new Gray(w, h, p);
            }
            return full;
        }

        Zero zFull() {
            if (zFull == null) {
                zFull = new Zero(full());
            }
            return zFull;
        }

        Zero zSmall() {
            if (zSmall == null) {
                zSmall = new Zero(small);
            }
            return zSmall;
        }
    }

    public static final class Hit {
        public final double score;
        public final int cx;
        public final int cy;

        Hit(double score, int cx, int cy) {
            this.score = score;
            this.cx = cx;
            this.cy = cy;
        }

        static Hit none() {
            return new Hit(0, -1, -1);
        }

        @Override
        public String toString() {
            return String.format("%.2f @ %d,%d", score, cx, cy);
        }
    }

    private static final class Zero {
        final int n;
        final float[] z;
        final double var;

        Zero(Gray g) {
            n = g.w * g.h;
            double total = 0;
            for (float v : g.p) {
                total += v;
            }
            double mean = total / n;
            z = new float[n];
            double var = 0;
            for (int i = 0; i < n; i++) {
                z[i] = (float) (g.p[i] - mean);
                var += z[i] * z[i];
            }
            this.var = var;
        }
    }

    private static final class Candidate {
        double score;
        int x;
        int y;

        Candidate(double score, int x, int y) {
            this.score = score;
            this.x = x;
            this.y = y;
        }
    }

    private static double ncc(Gray img, Gray tpl, Zero zt, int x, int y) {
        double s = img.box(img.sum, x, y, tpl.w, tpl.h);
        double var = img.box(img.sq, x, y, tpl.w, tpl.h) - s * s / zt.n;
        if (var < 1e-6 || zt.var < 1e-6) {
            return -1;
        }
        double dot = 0;
        for (int r = 0; r < tpl.h; r++) {
            int row = (y + r) * img.w + x;
            int trow = r * tpl.w;
            for (int c = 0; c < tpl.w; c++) {
                dot += img.p[row + c] * zt.z[trow + c];
            }
        }
        return dot / Math.sqrt(var * zt.var);
    }

    private static double nccWin(float[] patch, int stride, Gray tpl, Zero zt, int x, int y) {
        double sq = 0;
        double s = 0;
        double dot = 0;
        for (int r = 0; r < tpl.h; r++) {
            int row = (y + r) * stride + x;
            int trow = r * tpl.w;
            for (int c = 0; c < tpl.w; c++) {
                float v = patch[row + c];
                s += v;
                sq += v * v;
                dot += v * zt.z[trow + c];
            }
        }
        double var = sq - s * s / zt.n;
        if (var < 1e-6 || zt.var < 1e-6) {
            return -1;
        }
        return dot / Math.sqrt(var * zt.var);
    }

    private static void sortDesc(List<Candidate> list) {
        list.sort((a, b) -> Double.compare(b.score, a.score));
    }

    public static Hit find(Image screen, Image template) {
        return find(screen, template, 0, 0, screen.width(), screen.height());
    }

    public static Hit find(Image screen, Image template, int left, int top, int right, int bottom) {
        Gray img = screen.small;
        Gray tpl = template.small;
        Gray tplFull = template.full();
        int x0 = Math.max(0, left / SCALE);
        int y0 = Math.max(0, top / SCALE);
        int x1 = Math.min(img.w, right / SCALE) - tpl.w;
        int y1 = Math.min(img.h, bottom / SCALE) - tpl.h;
        if (x1 < x0 || y1 < y0) {
            return Hit.none();
        }
        img.integrals();
        Zero zSmall = template.zSmall();
        Zero zFull = template.zFull();

        List<Candidate> best = coarse(img, tpl, zSmall, x0, y0, x1, y1);
        for (Candidate c : best) {
            int cx = c.x;
            int cy = c.y;
            for (int y = Math.max(y0, cy - 1); y <= Math.min(y1, cy + 1); y++) {
                for (int x = Math.max(x0, cx - 1); x <= Math.min(x1, cx + 1); x++) {
                    double v = ncc(img, tpl, zSmall, x, y);
                    if (v > c.score) {
                        c.score = v;
                        c.x = x;
                        c.y = y;
                    }
                }
            }
        }
        sortDesc(best);

        double minScore = best.isEmpty() ? 0 : Math.max(0.3, best.get(0).score - 0.25);
        double hitScore = -2;
        int hitX = -1;
        int hitY = -1;
        for (Candidate c : best) {
            if (c.score < minScore) {
                continue;
            }
            int fx = c.x * SCALE;
            int fy = c.y * SCALE;
            int ax0 = Math.max(0, fx - FULL_RADIUS);
            int ax1 = Math.min(screen.w - tplFull.w, fx + FULL_RADIUS);
            int ay0 = Math.max(0, fy - FULL_RADIUS);
            int ay1 = Math.min(screen.h - tplFull.h, fy + FULL_RADIUS);
            if (ax1 < ax0 || ay1 < ay0) {
                continue;
            }
            int rw = ax1 - ax0;
            int rh = ay1 - ay0;
            int pw = rw + tplFull.w;
            int ph = rh + tplFull.h;
            float[] patch = new float[pw * ph];
            for (int y = 0; y < ph; y++) {
                for (int x = 0; x < pw; x++) {
                    patch[y * pw + x] = luma(screen.argb[(ay0 + y) * screen.w + ax0 + x]);
                }
            }
            double score = -2;
            int bx = 0;
            int by = 0;
            for (int y = 0; y <= rh; y += STEP) {
                for (int x = 0; x <= rw; x += STEP) {
                    double v = nccWin(patch, pw, tplFull, zFull, x, y);
                    if (v > score) {
                        score = v;
                        bx = x;
                        by = y;
                    }
                }
            }
            int coarseX = bx;
            int coarseY = by;
            for (int y = Math.max(0, coarseY - 1); y <= Math.min(rh, coarseY + 1); y++) {
                for (int x = Math.max(0, coarseX - 1); x <= Math.min(rw, coarseX + 1); x++) {
                    double v = nccWin(patch, pw, tplFull, zFull, x, y);
                    if (v > score) {
                        score = v;
                        bx = x;
                        by = y;
                    }
                }
            }
            if (score > hitScore) {
                hitScore = score;
                hitX = ax0 + bx;
                hitY = ay0 + by;
            }
        }
        if (hitX < 0) {
            return Hit.none();
        }
        return new Hit(hitScore, hitX + tplFull.w / 2, hitY + tplFull.h / 2);
    }

    private static List<Candidate> coarse(Gray img, Gray tpl, Zero zt, int x0, int y0, int x1, int y1) {
        List<Candidate> list = new ArrayList<>();
        for (int y = y0; y <= y1; y += STEP) {
            for (int x = x0; x <= x1; x += STEP) {
                double v = ncc(img, tpl, zt, x, y);
                if (list.size() == CANDIDATES && v <= list.get(CANDIDATES - 1).score) {
                    continue;
                }
                boolean merged = false;
                for (Candidate c : list) {
                    if (Math.abs(c.x - x) < tpl.w / 2.0 + 1 && Math.abs(c.y - y) < tpl.h / 2.0 + 1) {
                        if (v > c.score) {
                            c.score = v;
                            c.x = x;
                            c.y = y;
                        }
                        merged = true;
                        break;
                    }
                }
                if (!merged) {
                    list.add(new Candidate(v, x, y));
                }
                sortDesc(list);
                if (list.size() > CANDIDATES) {
                    list.remove(CANDIDATES);
                }
            }
        }
        return list;
    }

    public static int[] meanColor(Image image, int cx, int cy, int w, int h) {
        int width = image.width();
        int height = image.height();
        long n = 0;
        long r = 0;
        long g = 0;
        long b = 0;
        for (int y = Math.max(0, cy - h / 2); y < Math.min(height, cy + h / 2); y++) {
            for (int x = Math.max(0, cx - w / 2); x < Math.min(width, cx + w / 2); x++) {
                int c = image.argb[y * width + x];
                r += (c >> 16) & 255;
                g += (c >> 8) & 255;
                b += c & 255;
                n++;
            }
        }
        if (n == 0) {
            return new int[]{0, 0, 0};
        }
        return new int[]{(int) (r / n), (int) (g / n), (int) (b / n)};
    }
}
