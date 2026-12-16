package com.xaika.freebie;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CardReader {
    public static final int WIDTH = 1080;
    public static final int TOP = 740;
    public static final int BOTTOM = 2120;
    public static final int CARD_W = 95;
    public static final int CARD_H = 138;
    public static final int PITCH = 162;
    public static final int FIRST_ROW = 119;
    public static final int COLUMNS = 9;
    public static final int SIZE = 16;
    static final int HEADER_RGB = 0x6b5152;
    static final int LOCKED_RGB = 0x312829;
    static final int[] HEADER_PROBE = {8, 20, 310, 325};
    static final int[][] FRAME = {
        {165, 176, 200},
        {166, 129, 84},
        {107, 127, 139},
        {139, 64, 46},
    };
    static final int SNAP = 4;
    static final int REG_STEP_Y = 2;
    static final int REG_STEP_X = 4;
    static final int REG_X0 = 40;
    static final int REG_X1 = 1040;
    static final float MATCH = 0.5f;
    static final float SECTION_OK = 0.4f;

    public static int column(int i) {
        return 61 + Math.round(i * 107.75f);
    }

    public static final class Section {
        public final String name;
        public final boolean ownedOnly;
        public final String[] cards;
        final float[][] art;

        Section(String name, boolean ownedOnly, String[] cards, float[][] art) {
            this.name = name;
            this.ownedOnly = ownedOnly;
            this.cards = cards;
            this.art = art;
        }
    }

    public static final class Atlas {
        public final List<Section> sections;

        Atlas(List<Section> sections) {
            this.sections = sections;
        }

        public static Atlas read(InputStream in) throws IOException {
            DataInputStream d = new DataInputStream(in);
            byte[] magic = new byte[4];
            d.readFully(magic);
            if (!"OTCA".equals(new String(magic, StandardCharsets.US_ASCII))) {
                throw new IOException("not a card atlas");
            }
            int version = d.readUnsignedByte();
            int size = d.readUnsignedByte();
            if (version != 1 || size != SIZE) {
                throw new IOException("unsupported card atlas");
            }
            int count = d.readUnsignedByte();
            List<Section> out = new ArrayList<>(count);
            byte[] px = new byte[SIZE * SIZE * 3];
            for (int s = 0; s < count; s++) {
                String name = d.readUTF();
                boolean ownedOnly = d.readUnsignedByte() != 0;
                int n = d.readUnsignedShort();
                String[] names = new String[n];
                float[][] art = new float[n][];
                for (int i = 0; i < n; i++) {
                    names[i] = d.readUTF();
                    if (d.readUnsignedByte() != 0) {
                        d.readFully(px);
                        float[] v = new float[px.length];
                        for (int k = 0; k < px.length; k++) {
                            v[k] = px[k] & 255;
                        }
                        art[i] = normalize(v);
                    }
                }
                out.add(new Section(name, ownedOnly, names, art));
            }
            return new Atlas(out);
        }
    }

    public static final class Card {
        public final String category;
        public final String name;
        public final int rank;
        public final int shards;
        public final float score;
        public final boolean sure;

        Card(String category, String name, int rank, int shards, float score, boolean sure) {
            this.category = category;
            this.name = name;
            this.rank = rank;
            this.shards = shards;
            this.score = score;
            this.sure = sure;
        }

        @Override
        public String toString() {
            return category + "/" + name + ": " + rank + " " + shards + (sure ? "" : " ?");
        }
    }

    static final class Cell {
        final int rank;
        final int shards;
        final float[] art;

        Cell(int rank, int shards, float[] art) {
            this.rank = rank;
            this.shards = shards;
            this.art = art;
        }
    }

    private final Atlas atlas;
    private final List<Integer> headers = new ArrayList<>();
    private final Map<Long, Cell> cells = new HashMap<>();
    private int[] prev;
    private int offset;
    private int frames;
    private boolean lost;

    public CardReader(Atlas atlas) {
        this.atlas = atlas;
    }

    public int frames() {
        return frames;
    }

    public int offset() {
        return offset;
    }

    public boolean lost() {
        return lost;
    }

    public int headers() {
        return headers.size();
    }

    public int add(int[] argb, int width, int height) {
        if (width != WIDTH || height < BOTTOM) {
            throw new IllegalArgumentException("unsupported screen " + width + "x" + height);
        }
        if (lost) {
            return -1;
        }
        int[] small = reduce(argb, width);
        int moved = 0;
        if (prev != null) {
            moved = shift(prev, small);
            if (moved < 0) {
                lost = true;
                return -1;
            }
        }
        prev = small;
        offset += moved;
        frames++;
        List<Integer> seen = headerRows(argb, width);
        for (int y : seen) {
            int at = find(y + offset);
            if (at >= 0) {
                offset = headers.get(at) - y;
                break;
            }
        }
        for (int y : seen) {
            if (find(y + offset) < 0) {
                headers.add(y + offset);
                headers.sort(null);
            }
        }
        sample(argb, width);
        return moved;
    }

    private int find(int listY) {
        for (int i = 0; i < headers.size(); i++) {
            if (Math.abs(headers.get(i) - listY) <= 40) {
                return i;
            }
        }
        return -1;
    }

    private void sample(int[] argb, int width) {
        for (int h = 0; h < headers.size(); h++) {
            int start = headers.get(h);
            int end = h + 1 < headers.size() ? headers.get(h + 1) : Integer.MAX_VALUE;
            for (int r = 0; ; r++) {
                int listY = start + FIRST_ROW + r * PITCH;
                if (listY + CARD_H > end) {
                    break;
                }
                int y = listY - offset;
                if (y + CARD_H + SNAP > BOTTOM) {
                    break;
                }
                if (y - SNAP < TOP) {
                    continue;
                }
                for (int c = 0; c < COLUMNS; c++) {
                    long key = ((long) h << 32) | ((long) r << 8) | c;
                    if (cells.containsKey(key)) {
                        continue;
                    }
                    int x = column(c);
                    int rank = rank(argb, width, x, y);
                    int shards = rank >= 2 ? shards(argb, width, x, y) : 0;
                    cells.put(key, new Cell(rank, shards, rank > 0 ? art(argb, width, x, y) : null));
                }
            }
        }
    }

    static boolean inRing(int dx, int dy) {
        if (dy >= 4 && dy < 12 && dx >= 8 && dx < CARD_W - 8) {
            return true;
        }
        return dy >= 8 && dy < CARD_H - 8 && ((dx >= 4 && dx < 12) || (dx >= CARD_W - 12 && dx < CARD_W - 4));
    }

    static double[] ringMean(int[] argb, int width, int x, int y) {
        double r = 0;
        double g = 0;
        double b = 0;
        int n = 0;
        for (int dy = 4; dy < CARD_H - 8; dy++) {
            int row = (y + dy) * width + x;
            for (int dx = 4; dx < CARD_W - 4; dx++) {
                if (!inRing(dx, dy)) {
                    continue;
                }
                int p = argb[row + dx];
                r += (p >> 16) & 255;
                g += (p >> 8) & 255;
                b += p & 255;
                n++;
            }
        }
        return new double[] {r / n, g / n, b / n};
    }

    static double hueSpread(int[] argb, int width, int x, int y) {
        double cs = 0;
        double sn = 0;
        int n = 0;
        for (int dy = 4; dy < CARD_H - 8; dy += 3) {
            int row = (y + dy) * width + x;
            for (int dx = 4; dx < CARD_W - 4; dx++) {
                if (!inRing(dx, dy)) {
                    continue;
                }
                double h = hue(argb[row + dx]);
                if (h >= 0) {
                    cs += Math.cos(h * 2 * Math.PI);
                    sn += Math.sin(h * 2 * Math.PI);
                }
                n++;
            }
        }
        double len = Math.max(1e-9, Math.hypot(cs / n, sn / n));
        return Math.sqrt(-2 * Math.log(Math.min(1, len))) / (2 * Math.PI);
    }

    static double hue(int p) {
        int r = (p >> 16) & 255;
        int g = (p >> 8) & 255;
        int b = p & 255;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        if (max == min) {
            return 0;
        }
        double d = max - min;
        double h;
        if (max == r) {
            h = ((g - b) / d) % 6;
        } else if (max == g) {
            h = (b - r) / d + 2;
        } else {
            h = (r - g) / d + 4;
        }
        h /= 6;
        return h < 0 ? h + 1 : h;
    }

    static double dist(double[] m, int[] f) {
        double dr = m[0] - f[0];
        double dg = m[1] - f[1];
        double db = m[2] - f[2];
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    public static int rank(int[] argb, int width, int x, int y) {
        double[] m = ringMean(argb, width, x, y);
        if (Math.max(m[0], Math.max(m[1], m[2])) < 70) {
            return 0;
        }
        if (hueSpread(argb, width, x, y) > 0.2 && dist(m, FRAME[2]) < 60) {
            return 3;
        }
        int best = 0;
        double bestDist = 40;
        for (int i = 0; i < FRAME.length; i++) {
            double d = dist(m, FRAME[i]);
            if (d < bestDist) {
                bestDist = d;
                best = i + 1;
            }
        }
        return best;
    }

    public static int shards(int[] argb, int width, int x, int y) {
        int lit = 0;
        int cols = 0;
        for (int dx = 4; dx < 90; dx++) {
            int on = 0;
            for (int dy = 122; dy < 132; dy++) {
                int p = argb[(y + dy) * width + x + dx];
                int min = Math.min((p >> 16) & 255, Math.min((p >> 8) & 255, p & 255));
                if (min > 150) {
                    on++;
                }
            }
            if (on * 2 > 10) {
                lit++;
            }
            cols++;
        }
        return Math.round(lit * 10f / cols);
    }

    static float[] art(int[] argb, int width, int x, int y) {
        int x0 = x + 16;
        int y0 = y + 20;
        int span = 63;
        float[] v = new float[SIZE * SIZE * 3];
        for (int ty = 0; ty < SIZE; ty++) {
            int ya = ty * span / SIZE;
            int yb = (ty + 1) * span / SIZE;
            for (int tx = 0; tx < SIZE; tx++) {
                int xa = tx * span / SIZE;
                int xb = (tx + 1) * span / SIZE;
                float r = 0;
                float g = 0;
                float b = 0;
                int n = 0;
                for (int yy = ya; yy < yb; yy++) {
                    int row = (y0 + yy) * width + x0;
                    for (int xx = xa; xx < xb; xx++) {
                        int p = argb[row + xx];
                        r += (p >> 16) & 255;
                        g += (p >> 8) & 255;
                        b += p & 255;
                        n++;
                    }
                }
                int at = (ty * SIZE + tx) * 3;
                v[at] = r / n;
                v[at + 1] = g / n;
                v[at + 2] = b / n;
            }
        }
        return normalize(v);
    }

    static float[] normalize(float[] v) {
        double mean = 0;
        for (float f : v) {
            mean += f;
        }
        mean /= v.length;
        double norm = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] -= (float) mean;
            norm += v[i] * v[i];
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= (float) norm;
            }
        }
        return v;
    }

    static float dot(float[] a, float[] b) {
        float s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i] * b[i];
        }
        return s;
    }

    static List<Integer> headerRows(int[] argb, int width) {
        List<Integer> out = new ArrayList<>();
        int start = -1;
        for (int y = TOP; y < BOTTOM; y++) {
            boolean on = header(argb, y * width, HEADER_RGB) || header(argb, y * width, LOCKED_RGB);
            if (on && start < 0) {
                start = y;
            } else if (!on && start >= 0) {
                if (y - start > 20 && start > TOP) {
                    out.add(start);
                }
                start = -1;
            }
        }
        return out;
    }

    static boolean header(int[] argb, int row, int rgb) {
        for (int x : HEADER_PROBE) {
            if (!near(argb[row + x], rgb, 8)) {
                return false;
            }
        }
        return true;
    }

    static boolean near(int p, int rgb, int tol) {
        return Math.abs(((p >> 16) & 255) - ((rgb >> 16) & 255)) < tol
            && Math.abs(((p >> 8) & 255) - ((rgb >> 8) & 255)) < tol
            && Math.abs((p & 255) - (rgb & 255)) < tol;
    }

    static int[] reduce(int[] argb, int width) {
        int rows = (BOTTOM - TOP) / REG_STEP_Y;
        int cols = (REG_X1 - REG_X0) / REG_STEP_X;
        int[] out = new int[rows * cols];
        for (int r = 0; r < rows; r++) {
            int row = (TOP + r * REG_STEP_Y) * width;
            for (int c = 0; c < cols; c++) {
                out[r * cols + c] = argb[row + REG_X0 + c * REG_STEP_X] & 0xffffff;
            }
        }
        return out;
    }

    static boolean opaque(int p) {
        int r = (p >> 16) & 255;
        int g = (p >> 8) & 255;
        int b = p & 255;
        return Math.max(r, Math.max(g, b)) > 120 || near(p, HEADER_RGB, 8) || near(p, LOCKED_RGB, 6);
    }

    static int shift(int[] a, int[] b) {
        int cols = (REG_X1 - REG_X0) / REG_STEP_X;
        int rows = a.length / cols;
        boolean[] ma = new boolean[a.length];
        boolean[] mb = new boolean[b.length];
        for (int i = 0; i < a.length; i++) {
            ma[i] = opaque(a[i]);
            mb[i] = opaque(b[i]);
        }
        int best = -1;
        double bestScore = 0.85;
        int minPixels = 500;
        for (int s = 0; s < rows - 30; s++) {
            int n = 0;
            int good = 0;
            int limit = (rows - s) * cols;
            int base = s * cols;
            for (int i = 0; i < limit; i++) {
                if (ma[base + i] && mb[i]) {
                    n++;
                    if (close(a[base + i], b[i])) {
                        good++;
                    }
                }
            }
            if (n < minPixels) {
                continue;
            }
            double score = good / (double) n;
            if (score > bestScore) {
                bestScore = score;
                best = s * REG_STEP_Y;
            }
        }
        return best;
    }

    static boolean close(int p, int q) {
        return Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)) < 20
            && Math.abs(((p >> 8) & 255) - ((q >> 8) & 255)) < 20
            && Math.abs((p & 255) - (q & 255)) < 20;
    }

    public List<Card> result() {
        List<Card> out = new ArrayList<>();
        int n = Math.min(headers.size(), atlas.sections.size());
        for (int h = 0; h < n; h++) {
            Section s = atlas.sections.get(h);
            List<Cell> list = section(h);
            if (s.ownedOnly) {
                ownedOnly(s, list, out);
            } else {
                positional(s, list, h + 1 < headers.size() ? rows(h) : -1, out);
            }
        }
        return out;
    }

    int rows(int h) {
        return (headers.get(h + 1) - headers.get(h) - FIRST_ROW - CARD_H) / PITCH + 1;
    }

    private List<Cell> section(int h) {
        List<Cell> list = new ArrayList<>();
        for (int r = 0; ; r++) {
            boolean any = false;
            for (int c = 0; c < COLUMNS; c++) {
                long key = ((long) h << 32) | ((long) r << 8) | c;
                Cell cell = cells.get(key);
                if (cell != null) {
                    any = true;
                }
                list.add(cell);
            }
            if (!any) {
                list.subList(list.size() - COLUMNS, list.size()).clear();
                return list;
            }
        }
    }

    private static void positional(Section s, List<Cell> list, int rows, List<Card> out) {
        List<Float> scores = new ArrayList<>();
        for (int i = 0; i < s.cards.length && i < list.size(); i++) {
            Cell c = list.get(i);
            if (c != null && c.rank > 0 && s.art[i] != null) {
                scores.add(dot(c.art, s.art[i]));
            }
        }
        boolean sure = rows == (s.cards.length + COLUMNS - 1) / COLUMNS;
        if (!sure && scores.size() >= 3) {
            scores.sort(null);
            sure = scores.get(scores.size() / 2) >= SECTION_OK;
        }
        for (int i = 0; i < s.cards.length && i < list.size(); i++) {
            Cell c = list.get(i);
            if (c == null) {
                continue;
            }
            float score = c.rank > 0 && s.art[i] != null ? dot(c.art, s.art[i]) : Float.NaN;
            out.add(new Card(s.name, s.cards[i], c.rank, c.shards, score, sure));
        }
    }

    private static void ownedOnly(Section s, List<Cell> list, List<Card> out) {
        List<Cell> owned = new ArrayList<>();
        for (Cell c : list) {
            if (c == null || c.rank == 0) {
                break;
            }
            owned.add(c);
        }
        int k = owned.size();
        int[] id = new int[k];
        Arrays.fill(id, -1);
        float[] score = new float[k];
        Arrays.fill(score, Float.NaN);
        Set<Integer> used = new HashSet<>();
        List<float[]> pairs = new ArrayList<>();
        for (int ci = 0; ci < k; ci++) {
            for (int ti = 0; ti < s.cards.length; ti++) {
                if (s.art[ti] != null) {
                    pairs.add(new float[] {dot(owned.get(ci).art, s.art[ti]), ci, ti});
                }
            }
        }
        pairs.sort((p, q) -> Float.compare(q[0], p[0]));
        for (float[] p : pairs) {
            if (p[0] < MATCH) {
                break;
            }
            int ci = (int) p[1];
            int ti = (int) p[2];
            if (id[ci] < 0 && !used.contains(ti)) {
                id[ci] = ti;
                score[ci] = p[0];
                used.add(ti);
            }
        }
        boolean[] sure = new boolean[k];
        for (int ci = 0; ci < k; ci++) {
            sure[ci] = id[ci] >= 0;
        }
        for (int ci = 0; ci < k; ci++) {
            if (id[ci] >= 0) {
                continue;
            }
            int lo = -1;
            for (int j = ci - 1; j >= 0; j--) {
                if (id[j] >= 0) {
                    lo = id[j];
                    break;
                }
            }
            int hi = s.cards.length;
            for (int j = ci + 1; j < k; j++) {
                if (id[j] >= 0) {
                    hi = id[j];
                    break;
                }
            }
            List<Integer> free = new ArrayList<>();
            for (int t = Math.min(lo, hi) + 1; t < Math.max(lo, hi); t++) {
                if (!used.contains(t)) {
                    free.add(t);
                }
            }
            if (free.isEmpty()) {
                continue;
            }
            int pick = free.get(0);
            float best = -2;
            for (int t : free) {
                float v = s.art[t] == null ? -1 : dot(owned.get(ci).art, s.art[t]);
                if (v > best) {
                    best = v;
                    pick = t;
                }
            }
            id[ci] = pick;
            score[ci] = s.art[pick] == null ? Float.NaN : best;
            sure[ci] = free.size() == 1;
            used.add(pick);
        }
        for (int ci = 0; ci < k; ci++) {
            if (id[ci] < 0) {
                out.add(new Card(s.name, null, owned.get(ci).rank, owned.get(ci).shards, Float.NaN, false));
            } else {
                out.add(new Card(s.name, s.cards[id[ci]], owned.get(ci).rank, owned.get(ci).shards, score[ci], sure[ci]));
            }
        }
        for (int t = 0; t < s.cards.length; t++) {
            if (!used.contains(t)) {
                out.add(new Card(s.name, s.cards[t], 0, 0, Float.NaN, true));
            }
        }
    }
}
