package com.xaika.freebie;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DataPackTest {
    private static final String H = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static String manifest(int format, String updated) {
        return "{\n \"files\": {\n  \"cards.bin\": \"" + H + "\",\n  \"exportstats.schema.json\": \"" + H
                + "\",\n  \"game.json\": \"" + H + "\"\n },\n \"format\": " + format + ",\n \"game\": \"v2.2.64\",\n \"updated\": \""
                + updated + "\"\n}\n";
    }

    private static Path repo() {
        return Path.of(System.getProperty("assets")).getParent().getParent().getParent().getParent();
    }

    @Test
    void parsesManifest() {
        DataPack p = DataPack.parse(manifest(1, "2026-12-20T07:51:28Z"));
        assertNotNull(p);
        assertEquals(1, p.format);
        assertEquals("v2.2.64", p.game);
        assertEquals("2026-12-20T07:51:28Z", p.updated);
        assertEquals(3, p.files.size());
        assertTrue(p.usable());
    }

    @Test
    void rejectsBrokenManifests() {
        assertNull(DataPack.parse(null));
        assertNull(DataPack.parse(""));
        assertNull(DataPack.parse("<html>Not Found</html>"));
        assertNull(DataPack.parse(manifest(1, "yesterday")));
        assertNull(DataPack.parse(manifest(1, "2026-12-20T07:51:28Z").replace("\"cards.bin\"", "\"other.bin\"")));
        assertNull(DataPack.parse(manifest(1, "2026-12-20T07:51:28Z").replace(H + "\",\n  \"game.json\"", "abc\",\n  \"game.json\"")));
    }

    @Test
    void otherFormatIsNotUsable() {
        DataPack p = DataPack.parse(manifest(2, "2030-01-01T00:00:00Z"));
        assertFalse(p.usable());
        assertFalse(p.worthDownloading(DataPack.parse(manifest(1, "2026-01-01T00:00:00Z"))));
    }

    @Test
    void choosesNewestUsablePack() {
        DataPack bundled = DataPack.parse(manifest(1, "2026-12-20T07:51:28Z"));
        DataPack older = DataPack.parse(manifest(1, "2026-12-19T00:00:00Z"));
        DataPack newer = DataPack.parse(manifest(1, "2026-12-21T00:00:00Z"));
        DataPack future = DataPack.parse(manifest(2, "2027-01-01T00:00:00Z"));
        assertSame(bundled, DataPack.active(bundled, null));
        assertSame(bundled, DataPack.active(bundled, older));
        assertSame(bundled, DataPack.active(bundled, future));
        assertSame(newer, DataPack.active(bundled, newer));
        assertTrue(newer.worthDownloading(bundled));
        assertFalse(bundled.worthDownloading(bundled));
        assertTrue(newer.worthDownloading(null));
    }

    @Test
    void checksHashes() {
        byte[] abc = "abc".getBytes(StandardCharsets.UTF_8);
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DataPack.sha256(abc));
        String m = manifest(1, "2026-12-20T07:51:28Z").replaceFirst(H, DataPack.sha256(abc));
        DataPack p = DataPack.parse(m);
        assertTrue(p.matches("cards.bin", abc));
        assertFalse(p.matches("cards.bin", "abd".getBytes(StandardCharsets.UTF_8)));
        assertFalse(p.matches("nothing", abc));
        assertFalse(p.matches("cards.bin", null));
    }

    @Test
    void repoManifestMatchesBundledFiles() throws IOException {
        Path root = repo();
        DataPack p = DataPack.parse(Files.readString(root.resolve("web/data/manifest.json")));
        assertNotNull(p);
        assertEquals(DataPack.FORMAT, p.format);
        assertTrue(p.matches("game.json", Files.readAllBytes(root.resolve("web/data/game.json"))));
        assertTrue(p.matches("exportstats.schema.json", Files.readAllBytes(root.resolve("web/data/exportstats.schema.json"))));
        assertTrue(p.matches("cards.bin", Files.readAllBytes(root.resolve("app/src/main/assets/cards.bin"))));
    }
}
