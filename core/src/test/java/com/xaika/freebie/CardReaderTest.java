package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class CardReaderTest {
    static CardReader.Atlas atlas() throws IOException {
        try (InputStream in = new FileInputStream(new File(System.getProperty("assets", "../app/src/main/assets"), "cards.bin"))) {
            return CardReader.Atlas.read(in);
        }
    }

    static int[] pixels(File f) throws IOException {
        BufferedImage img = ImageIO.read(f);
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    static Map<String, CardReader.Card> byId(List<CardReader.Card> list) {
        Map<String, CardReader.Card> out = new HashMap<>();
        for (CardReader.Card c : list) {
            if (c.name != null) {
                out.put(c.category + "/" + c.name, c);
            }
        }
        return out;
    }

    static double[] array(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
        if (!m.find()) {
            return new double[0];
        }
        return Arrays.stream(m.group(1).split(",")).map(String::trim).filter(s -> !s.isEmpty()).mapToDouble(Double::parseDouble).toArray();
    }

    @Test
    void readsRealScreensLocally() throws Exception {
        File dir = new File(System.getProperty("cards", "../../notes/screens/cards"), "show-all");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
        assumeTrue(files != null && files.length > 0, "нет локальных снимков карт");
        Arrays.sort(files);
        CardReader reader = new CardReader(atlas());
        for (File f : files) {
            reader.add(pixels(f), CardReader.WIDTH, 2436);
        }
        List<CardReader.Card> cards = reader.result();
        Map<String, CardReader.Card> m = byId(cards);
        for (CardReader.Card c : cards) {
            System.out.println(c + " " + c.score);
        }
        assertEquals(15, reader.headers());
        assertEquals(2, m.get("Archaeology/Tier 3 Dirt").rank);
        assertEquals(7, m.get("Archaeology/Tier 3 Dirt").shards);
        assertEquals(2, m.get("Archaeology/Tier 3 Rare").shards);
        assertEquals(4, m.get("Archaeology/Tier 1 Mythic").shards);
        assertEquals(2, m.get("Fish/Armored Roller").shards);
        assertEquals(1, m.get("Stars/Capricorn").shards);
        assertEquals(3, m.get("Misc/Contract").shards);
        assertEquals(2, m.get("Drones/Veinseeker Drone").shards);
        assertEquals(3, m.get("Misc/Pet Pet").rank);
        assertEquals(3, m.get("Misc/Tap Tap").rank);
        assertEquals(0, m.get("Misc/Super Star").rank);
        assertEquals(3, m.get("Bombs/Veinmorpher Bomb").rank);
        assertEquals(0, m.get("Bombs/Founders Bomb").rank);
        File exports = new File(System.getProperty("exports", "../../exports"));
        File[] ex = exports.listFiles((d, n) -> n.startsWith("exportstats-") && n.endsWith(".json"));
        if (ex != null && ex.length > 0) {
            Arrays.sort(ex);
            String json = new String(Files.readAllBytes(ex[ex.length - 1].toPath()), StandardCharsets.UTF_8);
            check(cards, "Fish", array(json, "fishing_regular_card_array"));
            check(cards, "Legendary Fish", array(json, "fishing_legendary_card_levels_array"));
        }
    }

    static FakeCards game() {
        FakeCards g = new FakeCards()
            .add(FakeCards.section("Ores", false, 30, 1, true))
            .add(FakeCards.section("Misc", true, 25, 2, true))
            .add(FakeCards.section("Pets", false, 14, 3, false))
            .add(FakeCards.section("Stars", false, 20, 4, true));
        FakeCards.Section misc = g.sections.get(1);
        misc.art[7] = null;
        misc.rank[7] = 3;
        misc.rank[6] = 2;
        misc.rank[8] = 2;
        misc.order[5] = 12;
        misc.order[12] = 5;
        misc.rank[5] = 2;
        misc.rank[12] = 3;
        return g.build();
    }

    static List<CardReader.Card> scan(FakeCards g, CardReader reader, int step) {
        int offset = 0;
        long seed = 10;
        while (true) {
            int moved = reader.add(g.frame(offset, seed++), CardReader.WIDTH, Screens.H);
            assertTrue(moved >= 0, "склейка потеряна на " + offset);
            if (offset + CardReader.BOTTOM >= g.length) {
                break;
            }
            offset = Math.min(offset + step, g.length - CardReader.BOTTOM);
        }
        return reader.result();
    }

    static void expect(FakeCards g, List<CardReader.Card> cards) {
        Map<String, CardReader.Card> m = byId(cards);
        for (FakeCards.Section s : g.sections) {
            for (int i = 0; i < s.names.length; i++) {
                CardReader.Card c = m.get(s.name + "/" + s.names[i]);
                assertTrue(c != null, s.names[i]);
                assertEquals(s.rank[i], c.rank, s.names[i]);
                if (s.rank[i] >= 2) {
                    assertEquals(s.shards[i], c.shards, s.names[i]);
                }
            }
        }
    }

    @Test
    void readsSyntheticListAtDifferentSteps() throws Exception {
        for (int step : new int[] {430, 860, 1100}) {
            FakeCards g = game();
            CardReader reader = new CardReader(g.readAtlas());
            List<CardReader.Card> cards = scan(g, reader, step);
            expect(g, cards);
            assertEquals(4, reader.headers());
            assertFalse(reader.lost());
            assertTrue(reader.frames() > 2);
            assertEquals(g.length - CardReader.BOTTOM, reader.offset(), 2.0);
        }
    }

    @Test
    void ownedOnlyUsesNeighboursForCardsWithoutArt() throws Exception {
        FakeCards g = game();
        Map<String, CardReader.Card> m = byId(scan(g, new CardReader(g.readAtlas()), 860));
        CardReader.Card c = m.get("Misc/Misc 7");
        assertEquals(3, c.rank);
        assertTrue(c.sure);
        assertTrue(Float.isNaN(c.score));
        assertTrue(m.get("Misc/Misc 6").sure);
        assertTrue(m.get("Misc/Misc 12").score > 0.9f);
    }

    @Test
    void ownedOnlyMarksAmbiguousGaps() throws Exception {
        FakeCards g = new FakeCards().add(FakeCards.section("Misc", true, 12, 5, true));
        FakeCards.Section s = g.sections.get(0);
        for (int i = 0; i < 12; i++) {
            s.rank[i] = 0;
        }
        s.rank[0] = 3;
        s.rank[4] = 2;
        s.rank[9] = 3;
        s.art[4] = null;
        s.art[5] = null;
        g.build();
        List<CardReader.Card> cards = scan(g, new CardReader(g.readAtlas()), 860);
        long unsure = cards.stream().filter(c -> !c.sure).count();
        assertEquals(1, unsure);
        assertEquals(3, cards.stream().filter(c -> c.rank > 0).count());
    }

    @Test
    void ownedOnlyReportsUnknownCardWithoutCandidates() throws Exception {
        FakeCards g = new FakeCards().add(FakeCards.section("Misc", true, 3, 6, true));
        FakeCards.Section s = g.sections.get(0);
        s.rank[0] = 2;
        s.rank[1] = 3;
        s.rank[2] = 2;
        s.art[1] = null;
        s.order[1] = 2;
        s.order[2] = 1;
        g.build();
        List<CardReader.Card> cards = scan(g, new CardReader(g.readAtlas()), 860);
        CardReader.Card unknown = cards.stream().filter(c -> c.name == null).findFirst().orElse(null);
        assertTrue(unknown != null);
        assertNull(unknown.name);
        assertFalse(unknown.sure);
        assertTrue(unknown.toString().endsWith("?"));
    }

    @Test
    void classifiesFramesAndShards() {
        int[] px = Screens.background(3);
        for (int rank = 0; rank <= 4; rank++) {
            for (int sh = 0; sh <= 10; sh += 5) {
                int x = CardReader.column(rank);
                int y = 800 + sh * 30;
                FakeCards.drawCard(px, x, y, rank, sh, FakeCards.art(new java.util.Random(rank)));
                assertEquals(rank, CardReader.rank(px, Screens.W, x, y));
                if (rank > 0) {
                    assertEquals(sh, CardReader.shards(px, Screens.W, x, y));
                }
            }
        }
        int x = CardReader.column(7);
        for (int dy = 0; dy < CardReader.CARD_H; dy++) {
            for (int dx = 0; dx < CardReader.CARD_W; dx++) {
                FakeCards.set(px, x + dx, 1500 + dy, 0x30ff30);
            }
        }
        assertEquals(0, CardReader.rank(px, Screens.W, x, 1500));
        assertEquals(0.0, CardReader.hue(0xff808080), 1e-9);
        assertEquals(1 / 3.0, CardReader.hue(0xff00ff00), 1e-9);
        assertEquals(2 / 3.0, CardReader.hue(0xff0000ff), 1e-9);
        assertEquals(5 / 6.0, CardReader.hue(0xffff00ff), 1e-9);
    }

    @Test
    void losesTrackWhenFramesDoNotOverlap() throws Exception {
        FakeCards g = game();
        CardReader reader = new CardReader(g.readAtlas());
        assertEquals(0, reader.add(g.frame(0, 1), CardReader.WIDTH, Screens.H));
        assertEquals(-1, reader.add(Screens.background(2), CardReader.WIDTH, Screens.H));
        assertTrue(reader.lost());
        assertEquals(-1, reader.add(g.frame(1500, 3), CardReader.WIDTH, Screens.H));
        assertEquals(600, reader.add(g.frame(600, 4), CardReader.WIDTH, Screens.H), 4);
        assertFalse(reader.lost());
        assertEquals(2, reader.frames());
    }

    @Test
    void rejectsWrongScreensAndAtlases() {
        CardReader reader = new CardReader(new CardReader.Atlas(List.of()));
        assertThrows(IllegalArgumentException.class, () -> reader.add(new int[720 * 1600], 720, 1600));
        assertThrows(IllegalArgumentException.class, () -> reader.add(new int[1080 * 1000], 1080, 1000));
        assertThrows(IOException.class, () -> CardReader.Atlas.read(new ByteArrayInputStream("NOPE....".getBytes(StandardCharsets.US_ASCII))));
        assertThrows(IOException.class, () -> CardReader.Atlas.read(new ByteArrayInputStream(new byte[] {'O', 'T', 'C', 'A', 2, 16, 0})));
        assertThrows(IOException.class, () -> CardReader.Atlas.read(new ByteArrayInputStream(new byte[] {'O', 'T', 'C', 'A', 1, 8, 0})));
        assertTrue(reader.result().isEmpty());
    }

    @Test
    void keepsMemoryFlatOnLongRuns() throws Exception {
        FakeCards g = game();
        CardReader reader = new CardReader(g.readAtlas());
        int[] frame = g.frame(0, 1);
        reader.add(frame, CardReader.WIDTH, Screens.H);
        Runtime rt = Runtime.getRuntime();
        System.gc();
        long before = rt.totalMemory() - rt.freeMemory();
        for (int i = 0; i < 150; i++) {
            assertEquals(0, reader.add(frame, CardReader.WIDTH, Screens.H));
        }
        System.gc();
        long after = rt.totalMemory() - rt.freeMemory();
        assertTrue(after - before < 8L << 20, "рост памяти " + (after - before));
        assertEquals(151, reader.frames());
    }

    @Test
    void bundledAtlasMatchesGameOrder() throws Exception {
        CardReader.Atlas a = atlas();
        assertEquals("Ores", a.sections.get(0).name);
        assertEquals("Misc", a.sections.get(3).name);
        assertTrue(a.sections.get(3).ownedOnly);
        assertEquals("Legendary Fish", a.sections.get(10).name);
        assertEquals("Tin Ore", a.sections.get(0).cards[0]);
    }

    static void check(List<CardReader.Card> cards, String category, double[] expected) {
        int i = 0;
        for (CardReader.Card c : cards) {
            if (c.category.equals(category)) {
                assertEquals((int) expected[i], c.rank, c.toString());
                i++;
            }
        }
        assertEquals(expected.length, i);
    }
}
