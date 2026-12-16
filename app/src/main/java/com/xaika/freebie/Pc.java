package com.xaika.freebie;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class Pc {
    private Pc() {
    }

    static void reply(Context ctx, String id, String kind, String state, String message, String data) {
        if (!PcReply.validId(id)) {
            return;
        }
        File dir = ctx.getExternalFilesDir(PcReply.DIR);
        if (dir == null) {
            return;
        }
        try {
            if (data != null) {
                write(new File(dir, id + ".data"), data);
            }
            write(new File(dir, id + ".json"), PcReply.status(id, kind, state, message, System.currentTimeMillis()));
        } catch (IOException e) {
            FreebieService s = FreebieService.instance;
            if (s != null) {
                s.log("ПК: ответ не записан: " + e);
            }
        }
    }

    private static void write(File target, String text) throws IOException {
        File tmp = new File(target.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("rename " + tmp);
        }
    }
}
