package com.xaika.freebie;

public final class Release {
    public static final String REPO = "Xaika1/freebie_col";
    public static final String BASE = "https://github.com/" + REPO + "/releases/latest/download/";
    public static final String VERSION_URL = BASE + "version.txt";
    public static final String APK_URL = BASE + "freebie_col.apk";

    public final int code;
    public final String name;

    public Release(int code, String name) {
        this.code = code;
        this.name = name;
    }

    public static Release parse(String text) {
        if (text == null) {
            return null;
        }
        String[] lines = text.trim().split("\\R");
        if (lines.length < 2) {
            return null;
        }
        try {
            int code = Integer.parseInt(lines[0].trim());
            String name = lines[1].trim();
            if (code <= 0 || name.isEmpty()) {
                return null;
            }
            return new Release(code, name);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public boolean newerThan(long installedCode) {
        return code > installedCode;
    }
}
