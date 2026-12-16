package com.xaika.freebie;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class FakeCards {
    static final int[] POLY = {0x3cc8be, 0x963cb4, 0x6e7832};
    static final int HEADER_H = 52;

    static final class Section {
        final String name;
        final boolean ownedOnly;
        final String[] names;
        final byte[][] art;
        final int[] rank;
        final int[] shards;
        final int[] order;
        boolean locked;

        Section(String name, boolean ownedOnly, String[] names, byte[][] art, int[] rank, int[] shards, int[] order) {
            this.name = name;
            this.ownedOnly = ownedOnly;
            this.names = names;
            this.art = art;
            this.rank = rank;
            this.shards = shards;
            this.order = order;
        }

        int[] shown() {
            if (!ownedOnly) {
                return order;
            }
            List<Integer> out = new ArrayList<>();
            for (int i : order) {
                if (rank[i] > 0) {
                    out.add(i);
                }
            }
            return out.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    final List<Section> sections = new ArrayList<>();
    final List<int[]> layout = new ArrayList<>();
    int length;

    FakeCards add(Section s) {
        sections.add(s);
        return this;
    }

    static byte[] art(Random rnd) {
        byte[] px = new byte[CardReader.SIZE * CardReader.SIZE * 3];
        int blobs = 3 + rnd.nextInt(4);
        int[][] c = new int[blobs][];
        for (int b = 0; b < blobs; b++) {
            c[b] = new int[] {rnd.nextInt(16), rnd.nextInt(16), 2 + rnd.nextInt(5), rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)};
        }
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int r = 10;
                int g = 10;
                int bl = 10;
                for (int[] k : c) {
                    if ((x - k[0]) * (x - k[0]) + (y - k[1]) * (y - k[1]) <= k[2] * k[2]) {
                        r = k[3];
                        g = k[4];
                        bl = k[5];
                    }
                }
                int at = (y * 16 + x) * 3;
                px[at] = (byte) r;
                px[at + 1] = (byte) g;
                px[at + 2] = (byte) bl;
            }
        }
        return px;
    }

    static Section section(String name, boolean ownedOnly, int n, long seed, boolean withArt) {
        Random rnd = new Random(seed);
        String[] names = new String[n];
        byte[][] art = new byte[n][];
        int[] rank = new int[n];
        int[] shards = new int[n];
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            names[i] = name + " " + i;
            art[i] = withArt ? art(rnd) : null;
            rank[i] = rnd.nextInt(5);
            shards[i] = rank[i] >= 2 ? rnd.nextInt(10) : 0;
            order[i] = i;
        }
        return new Section(name, ownedOnly, names, art, rank, shards, order);
    }

    byte[] atlas() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(bytes);
        d.writeBytes("OTCA");
        d.writeByte(1);
        d.writeByte(CardReader.SIZE);
        d.writeByte(sections.size());
        for (Section s : sections) {
            d.writeUTF(s.name);
            d.writeByte(s.ownedOnly ? 1 : 0);
            d.writeShort(s.names.length);
            for (int i = 0; i < s.names.length; i++) {
                d.writeUTF(s.names[i]);
                d.writeByte(s.art[i] != null ? 1 : 0);
                if (s.art[i] != null) {
                    d.write(s.art[i]);
                }
            }
        }
        return bytes.toByteArray();
    }

    CardReader.Atlas readAtlas() throws IOException {
        return CardReader.Atlas.read(new ByteArrayInputStream(atlas()));
    }

    FakeCards build() {
        int y = 800;
        layout.clear();
        for (int si = 0; si < sections.size(); si++) {
            int[] shown = sections.get(si).shown();
            layout.add(new int[] {si, y});
            int rows = (shown.length + CardReader.COLUMNS - 1) / CardReader.COLUMNS;
            y += CardReader.FIRST_ROW + Math.max(rows, 1) * CardReader.PITCH + 40;
        }
        length = y;
        return this;
    }

    int[] frame(int offset, long seed) {
        int[] px = Screens.background(seed);
        for (int[] l : layout) {
            Section s = sections.get(l[0]);
            drawHeader(px, l[1] - offset, s.locked ? CardReader.LOCKED_RGB : CardReader.HEADER_RGB);
            int[] shown = s.shown();
            for (int k = 0; k < shown.length; k++) {
                int i = shown[k];
                int x = CardReader.column(k % CardReader.COLUMNS);
                int y = l[1] + CardReader.FIRST_ROW + (k / CardReader.COLUMNS) * CardReader.PITCH - offset;
                drawCard(px, x, y, s.rank[i], s.shards[i], s.art[i]);
            }
        }
        for (int y = 0; y < CardReader.TOP; y++) {
            for (int x = 0; x < Screens.W; x++) {
                px[y * Screens.W + x] = 0xff6e5050;
            }
        }
        return px;
    }

    static void set(int[] px, int x, int y, int rgb) {
        if (y >= CardReader.TOP && y < Screens.H && x >= 0 && x < Screens.W) {
            px[y * Screens.W + x] = 0xff000000 | rgb;
        }
    }

    static void drawHeader(int[] px, int top, int rgb) {
        for (int y = top; y < top + HEADER_H; y++) {
            for (int x = 0; x < 340; x++) {
                set(px, x, y, rgb);
            }
        }
        for (int y = top + 15; y < top + 35; y++) {
            for (int x = 140; x < 200; x += 3) {
                set(px, x, y, 0x8c8a8c);
            }
        }
    }

    static int frameColor(int rank, int dx, int dy) {
        if (rank == 3) {
            return POLY[((dx + dy) / 3) % 3];
        }
        int[] f = CardReader.FRAME[rank - 1];
        return f[0] << 16 | f[1] << 8 | f[2];
    }

    static void drawCard(int[] px, int x, int y, int rank, int shards, byte[] art) {
        for (int dy = 0; dy < CardReader.CARD_H; dy++) {
            for (int dx = 0; dx < CardReader.CARD_W; dx++) {
                int c;
                if (rank == 0) {
                    c = 0x1e1e28;
                } else if (dx >= 16 && dx < 79 && dy >= 20 && dy < 83) {
                    int ax = (dx - 16) * 16 / 63;
                    int ay = (dy - 20) * 16 / 63;
                    int at = (ay * 16 + ax) * 3;
                    c = art == null ? 0x202020 : (art[at] & 255) << 16 | (art[at + 1] & 255) << 8 | (art[at + 2] & 255);
                } else if (dy >= 122 && dy < 132 && dx >= 4 && dx < 90) {
                    c = (dx - 4) < Math.round(shards * 8.6f) ? 0xd2e6c8 : 0x6e5040;
                } else {
                    c = frameColor(rank, dx, dy);
                }
                set(px, x + dx, y + dy, c);
            }
        }
    }
}
