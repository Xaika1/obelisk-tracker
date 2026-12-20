package com.xaika.freebie;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class Data {
    private static final String DIR = "data";
    private static final String NEW = "data.new";
    private static final String OLD = "data.old";
    private static final Object LOCK = new Object();

    private Data() {
    }

    private static String assetPath(String name) {
        return "cards.bin".equals(name) ? name : "web/data/" + name;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    static DataPack bundled(Context ctx) {
        try (InputStream in = ctx.getAssets().open(assetPath(DataPack.MANIFEST))) {
            return DataPack.parse(readAll(in));
        } catch (IOException e) {
            return null;
        }
    }

    static DataPack downloaded(Context ctx) {
        File f = new File(new File(ctx.getFilesDir(), DIR), DataPack.MANIFEST);
        if (!f.isFile()) {
            return null;
        }
        try (InputStream in = new FileInputStream(f)) {
            return DataPack.parse(readAll(in));
        } catch (IOException e) {
            return null;
        }
    }

    static DataPack active(Context ctx) {
        synchronized (LOCK) {
            return DataPack.active(bundled(ctx), downloaded(ctx));
        }
    }

    static boolean usesDownloaded(Context ctx) {
        synchronized (LOCK) {
            DataPack d = downloaded(ctx);
            return d != null && DataPack.active(bundled(ctx), d) == d;
        }
    }

    static boolean handles(String name) {
        if (DataPack.MANIFEST.equals(name)) {
            return true;
        }
        for (String f : DataPack.FILES) {
            if (f.equals(name)) {
                return true;
            }
        }
        return false;
    }

    static InputStream open(Context ctx, String name) throws IOException {
        synchronized (LOCK) {
            if (handles(name) && usesDownloaded(ctx)) {
                File f = new File(new File(ctx.getFilesDir(), DIR), name);
                if (f.isFile()) {
                    return new FileInputStream(f);
                }
            }
        }
        return ctx.getAssets().open(assetPath(name));
    }

    static DataPack update(Context ctx) throws IOException {
        byte[] raw = Updater.read(DataPack.BASE + DataPack.MANIFEST, DataPack.MAX_MANIFEST_BYTES);
        DataPack remote = DataPack.parse(new String(raw, StandardCharsets.UTF_8));
        if (remote == null) {
            throw new IOException("манифест данных не читается");
        }
        if (!remote.worthDownloading(active(ctx))) {
            return null;
        }
        File base = ctx.getFilesDir();
        File fresh = new File(base, NEW);
        wipe(fresh);
        if (!fresh.mkdirs()) {
            throw new IOException("не создать " + fresh);
        }
        try {
            for (String name : DataPack.FILES) {
                byte[] bytes = Updater.read(DataPack.BASE + name, DataPack.MAX_FILE_BYTES);
                if (!remote.matches(name, bytes)) {
                    throw new IOException("не совпала контрольная сумма " + name);
                }
                write(new File(fresh, name), bytes);
            }
            write(new File(fresh, DataPack.MANIFEST), raw);
            synchronized (LOCK) {
                File cur = new File(base, DIR);
                File old = new File(base, OLD);
                wipe(old);
                if (cur.exists() && !cur.renameTo(old)) {
                    throw new IOException("не переименовать " + cur);
                }
                if (!fresh.renameTo(cur)) {
                    old.renameTo(cur);
                    throw new IOException("не переименовать " + fresh);
                }
                wipe(old);
            }
            return remote;
        } finally {
            wipe(fresh);
        }
    }

    private static void write(File f, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
            out.getFD().sync();
        }
    }

    private static void wipe(File f) {
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) {
                wipe(c);
            }
        }
        f.delete();
    }
}
