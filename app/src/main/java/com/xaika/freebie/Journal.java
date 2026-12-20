package com.xaika.freebie;

import android.content.Context;
import android.os.Debug;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.regex.Pattern;

final class Journal {
    static final int TAIL_BYTES = 64 * 1024;
    static final int MAX_SHOTS = 30;
    private static final Pattern SHOT = Pattern.compile("[A-Za-z0-9._-]{1,80}\\.png");

    private Journal() {
    }

    static File logFile(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        return new File(dir != null ? dir : ctx.getFilesDir(), "freebie.log");
    }

    static File shotsDir(Context ctx) {
        return ctx.getExternalFilesDir("debug");
    }

    static File shot(Context ctx, String name) {
        File dir = shotsDir(ctx);
        if (dir == null || name == null || !SHOT.matcher(name).matches()) {
            return null;
        }
        File f = new File(dir, name);
        return f.isFile() ? f : null;
    }

    static String tail(File f, int max) {
        if (f == null || !f.isFile()) {
            return "";
        }
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            int n = (int) Math.min(len, max);
            byte[] buf = new byte[n];
            r.seek(len - n);
            r.readFully(buf);
            String text = new String(buf, StandardCharsets.UTF_8);
            if (len > n) {
                int cut = text.indexOf('\n');
                text = cut >= 0 ? text.substring(cut + 1) : text;
            }
            return text;
        } catch (IOException e) {
            return "";
        }
    }

    static String log(Context ctx) {
        File cur = logFile(ctx);
        String text = tail(cur, TAIL_BYTES);
        if (text.length() < TAIL_BYTES / 2) {
            text = tail(new File(cur.getPath() + ".1"), TAIL_BYTES - text.length()) + text;
        }
        return text;
    }

    static File[] shots(Context ctx) {
        File dir = shotsDir(ctx);
        File[] list = dir == null ? null : dir.listFiles((d, name) -> SHOT.matcher(name).matches());
        if (list == null) {
            return new File[0];
        }
        Arrays.sort(list, Comparator.comparingLong(File::lastModified).reversed());
        return list.length > MAX_SHOTS ? Arrays.copyOf(list, MAX_SHOTS) : list;
    }

    static int clearShots(Context ctx) {
        File dir = shotsDir(ctx);
        File[] list = dir == null ? null : dir.listFiles((d, name) -> SHOT.matcher(name).matches());
        int n = 0;
        if (list != null) {
            for (File f : list) {
                if (f.delete()) {
                    n++;
                }
            }
        }
        return n;
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    static String json(Context ctx) {
        Runtime rt = Runtime.getRuntime();
        Debug.MemoryInfo mi = new Debug.MemoryInfo();
        Debug.getMemoryInfo(mi);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"memory\":{\"java\":").append((rt.totalMemory() - rt.freeMemory()) / (1024 * 1024))
                .append(",\"javaMax\":").append(rt.maxMemory() / (1024 * 1024))
                .append(",\"native\":").append(Debug.getNativeHeapAllocatedSize() / (1024 * 1024))
                .append(",\"pss\":").append(mi.getTotalPss() / 1024)
                .append("},\"shots\":[");
        File[] list = shots(ctx);
        for (int i = 0; i < list.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"name\":").append(quote(list[i].getName()))
                    .append(",\"time\":").append(list[i].lastModified())
                    .append(",\"size\":").append(list[i].length()).append('}');
        }
        sb.append("],\"log\":").append(quote(log(ctx))).append('}');
        return sb.toString();
    }
}
