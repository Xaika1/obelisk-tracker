package com.xaika.freebie;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class PcReceiver extends BroadcastReceiver {
    static final String EXPORT = "com.xaika.freebie.PC_EXPORT";
    static final String CARDS = "com.xaika.freebie.PC_CARDS";
    static final String PROBE = "com.xaika.freebie.PC_PROBE";
    static final String ID = "id";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (PROBE.equals(intent.getAction())) {
            FreebieService s = FreebieService.instance;
            if (s != null) {
                s.probeWindow();
            }
            return;
        }
        String id = intent.getStringExtra(ID);
        if (!PcReply.validId(id)) {
            return;
        }
        String kind = CARDS.equals(intent.getAction()) ? PcReply.CARDS : EXPORT.equals(intent.getAction()) ? PcReply.EXPORT : null;
        if (kind == null) {
            return;
        }
        FreebieService s = FreebieService.instance;
        if (s == null) {
            Pc.reply(ctx, id, kind, PcReply.FAIL, "служба специальных возможностей Obelisk Tracker выключена", null);
            return;
        }
        s.log("ПК: команда " + kind + " (" + id + ")");
        Pc.reply(ctx, id, kind, PcReply.RUNNING, "", null);
        boolean started = PcReply.CARDS.equals(kind) ? s.scanCards(id) : s.exportStats(true, id);
        if (!started) {
            Pc.reply(ctx, id, kind, PcReply.FAIL, "бот занят", null);
        }
    }
}
