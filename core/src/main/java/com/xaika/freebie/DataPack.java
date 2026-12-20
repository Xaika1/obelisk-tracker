package com.xaika.freebie;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DataPack {
    public static final int FORMAT = 1;
    public static final String BASE = "https://github.com/Xaika1/obelisk-tracker/releases/download/data/";
    public static final String MANIFEST = "manifest.json";
    public static final String[] FILES = {"game.json", "exportstats.schema.json", "cards.bin"};
    public static final int MAX_MANIFEST_BYTES = 4096;
    public static final int MAX_FILE_BYTES = 8 * 1024 * 1024;

    private static final Pattern FORMAT_RE = Pattern.compile("\"format\"\\s*:\\s*(\\d{1,6})");
    private static final Pattern GAME_RE = Pattern.compile("\"game\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern UPDATED_RE = Pattern.compile("\"updated\"\\s*:\\s*\"(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ)\"");
    private static final Pattern FILES_RE = Pattern.compile("\"files\"\\s*:\\s*\\{([^}]*)\\}");
    private static final Pattern ENTRY_RE = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([0-9a-f]{64})\"");

    public final int format;
    public final String game;
    public final String updated;
    public final Map<String, String> files;

    private DataPack(int format, String game, String updated, Map<String, String> files) {
        this.format = format;
        this.game = game;
        this.updated = updated;
        this.files = Collections.unmodifiableMap(files);
    }

    public static DataPack parse(String text) {
        if (text == null) {
            return null;
        }
        Matcher f = FORMAT_RE.matcher(text);
        Matcher u = UPDATED_RE.matcher(text);
        Matcher list = FILES_RE.matcher(text);
        if (!f.find() || !u.find() || !list.find()) {
            return null;
        }
        Map<String, String> files = new LinkedHashMap<>();
        Matcher e = ENTRY_RE.matcher(list.group(1));
        while (e.find()) {
            files.put(e.group(1), e.group(2));
        }
        for (String name : FILES) {
            if (!files.containsKey(name)) {
                return null;
            }
        }
        Matcher g = GAME_RE.matcher(text);
        return new DataPack(Integer.parseInt(f.group(1)), g.find() ? g.group(1) : "", u.group(1), files);
    }

    public boolean usable() {
        return format == FORMAT;
    }

    public boolean newerThan(DataPack other) {
        return other == null || updated.compareTo(other.updated) > 0;
    }

    public static DataPack active(DataPack bundled, DataPack downloaded) {
        if (downloaded != null && downloaded.usable() && downloaded.newerThan(bundled)) {
            return downloaded;
        }
        return bundled;
    }

    public boolean worthDownloading(DataPack current) {
        return usable() && newerThan(current);
    }

    public boolean matches(String name, byte[] bytes) {
        String want = files.get(name);
        return want != null && bytes != null && want.equals(sha256(bytes));
    }

    public static String sha256(byte[] bytes) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
