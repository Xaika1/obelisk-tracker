package com.xaika.freebie;

public final class PcReply {
    public static final String DIR = "pc";
    public static final String EXPORT = "export";
    public static final String CARDS = "cards";
    public static final String RUNNING = "running";
    public static final String OK = "ok";
    public static final String FAIL = "fail";

    private PcReply() {
    }

    public static boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,40}");
    }

    public static String status(String id, String kind, String state, String message, long at) {
        return "{\"id\":" + CardBot.quote(id) + ",\"kind\":" + CardBot.quote(kind) + ",\"state\":" + CardBot.quote(state)
            + ",\"message\":" + CardBot.quote(message == null ? "" : message) + ",\"at\":" + at + "}";
    }
}
