package com.xaika.freebie;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.view.MotionEvent;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;

final class Back implements Collector.Device {
    static final int W = 1080;
    static final int H = 2436;
    static final int DPI = 440;
    static final int REQUEST = 7;
    static final long MOVE_STEP_MS = 16;
    static final long MIN_SHOT_GAP_MS = 250;
    static final long GAME_WAIT_MS = 20_000;
    static final long RETRY_MS = 60_000;
    static final String GAME_ACTIVITY = Collector.GAME + "/.RunnerActivity";

    private final FreebieService s;
    private final Shizuku.UserServiceArgs args;
    private volatile IBack svc;
    private CountDownLatch bound;
    private ImageReader reader;
    private HandlerThread thread;
    private int displayId = -1;
    private int[] frame;
    private long lastShot;
    private long shownAt;
    private long lastTry;
    private boolean shown;
    private volatile String status = "";
    private volatile String error = "";

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            svc = IBack.Stub.asInterface(binder);
            CountDownLatch b = bound;
            if (b != null) {
                b.countDown();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            svc = null;
            displayId = -1;
        }
    };

    Back(FreebieService service) {
        s = service;
        args = new Shizuku.UserServiceArgs(new ComponentName(service.getPackageName(), BackService.class.getName()))
                .daemon(false)
                .processNameSuffix("back")
                .debuggable(false)
                .version((int) BuildInfo.versionCode(service));
    }

    static String access() {
        try {
            if (!Shizuku.pingBinder()) {
                return "off";
            }
            if (Shizuku.isPreV11()) {
                return "old";
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED ? "ok" : "ask";
        } catch (Throwable t) {
            return "off";
        }
    }

    static void ask() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(REQUEST);
            }
        } catch (Throwable ignored) {
        }
    }

    boolean open() throws InterruptedException {
        if (isOpen()) {
            return true;
        }
        String a = access();
        if (!"ok".equals(a)) {
            error = "ok".equals(a) ? "" : "Shizuku: " + ("off".equals(a) ? "не запущен" : "old".equals(a) ? "старая версия" : "нет доступа");
            return false;
        }
        if (svc == null) {
            bound = new CountDownLatch(1);
            Shizuku.bindUserService(args, conn);
            if (!bound.await(15, TimeUnit.SECONDS) || svc == null) {
                error = "служба Shizuku не ответила";
                return false;
            }
        }
        try {
            if (thread == null) {
                thread = new HandlerThread("back-frames");
                thread.start();
            }
            if (reader == null) {
                reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2);
                reader.setOnImageAvailableListener(r -> { }, new Handler(thread.getLooper()));
            }
            int id = svc.open(reader.getSurface(), W, H, DPI);
            if (id < 0) {
                error = svc.error();
                return false;
            }
            displayId = id;
            String warn = svc.error();
            if (!warn.isEmpty()) {
                s.log("фон: " + warn);
            }
            if (!svc.start(GAME_ACTIVITY)) {
                error = svc.error();
                close();
                return false;
            }
            long until = s.now() + GAME_WAIT_MS;
            while (s.now() < until) {
                Thread.sleep(1_000);
                if (svc.gameShown(Collector.GAME)) {
                    s.log("фон: экран " + id + " открыт, игра на нём");
                    shown = true;
                    shownAt = s.now();
                    return true;
                }
            }
            error = "игра не открылась на втором экране";
            close();
            return false;
        } catch (Exception e) {
            error = "фон: " + e;
            close();
            return false;
        }
    }

    boolean isOpen() {
        return svc != null && displayId >= 0;
    }

    synchronized void close() {
        IBack b = svc;
        if (b != null) {
            try {
                b.close();
            } catch (Exception ignored) {
            }
            try {
                Shizuku.unbindUserService(args, conn, true);
            } catch (Throwable ignored) {
            }
        }
        svc = null;
        displayId = -1;
        frame = null;
        if (reader != null) {
            reader.close();
            reader = null;
        }
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
    }

    String error() {
        return error;
    }

    String lastStatus() {
        return status;
    }

    String clip() {
        IBack b = svc;
        if (b == null) {
            return null;
        }
        try {
            String text = b.clip();
            if (text == null) {
                s.log("фон: " + b.error());
            }
            return text;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public String activePackage() {
        if (!isOpen() && s.now() - lastTry > RETRY_MS) {
            lastTry = s.now();
            try {
                if (open()) {
                    s.log("фон: Shizuku доступен — игра на втором экране");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        IBack b = svc;
        if (b == null || displayId < 0) {
            return "";
        }
        if (s.now() - shownAt > 5_000) {
            try {
                shown = b.gameShown(Collector.GAME);
            } catch (Exception e) {
                shown = false;
            }
            shownAt = s.now();
        }
        return shown ? Collector.GAME : "";
    }

    @Override
    public String clock() {
        return s.clock();
    }

    private void touch(int action, float x, float y, long down) throws InterruptedException {
        IBack b = svc;
        if (b == null) {
            throw new InterruptedException("фон закрыт");
        }
        try {
            b.touch(action, x, y, down);
        } catch (Exception e) {
            s.log("фон: нажатие не прошло " + e);
        }
    }

    @Override
    public void gesture(int x1, int y1, int x2, int y2, long durationMs) throws InterruptedException {
        long down = android.os.SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, x1, y1, down);
        long steps = Math.max(1, durationMs / MOVE_STEP_MS);
        for (long i = 1; i <= steps; i++) {
            Thread.sleep(MOVE_STEP_MS);
            touch(MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * i / (float) steps, y1 + (y2 - y1) * i / (float) steps, down);
        }
        touch(MotionEvent.ACTION_UP, x2, y2, down);
    }

    @Override
    public void drag(int x1, int y1, int x2, int y2, long moveMs, long holdMs) throws InterruptedException {
        long down = android.os.SystemClock.uptimeMillis();
        touch(MotionEvent.ACTION_DOWN, x1, y1, down);
        long steps = Math.max(1, moveMs / MOVE_STEP_MS);
        for (long i = 1; i <= steps; i++) {
            Thread.sleep(MOVE_STEP_MS);
            touch(MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * i / (float) steps, y1 + (y2 - y1) * i / (float) steps, down);
        }
        for (long t = 0; t < holdMs; t += 50) {
            Thread.sleep(50);
            touch(MotionEvent.ACTION_MOVE, x2, y2, down);
        }
        touch(MotionEvent.ACTION_UP, x2, y2, down);
    }

    @Override
    public synchronized int[] grab(int[] reuse) throws InterruptedException {
        long wait = MIN_SHOT_GAP_MS - (s.now() - lastShot);
        if (wait > 0) {
            Thread.sleep(wait);
        }
        lastShot = s.now();
        ImageReader r = reader;
        if (r == null) {
            return null;
        }
        long until = s.now() + 3_000;
        while (true) {
            Image img = r.acquireLatestImage();
            if (img != null) {
                try {
                    frame = convert(img, frame);
                } finally {
                    img.close();
                }
                break;
            }
            if (frame != null || s.now() > until) {
                break;
            }
            Thread.sleep(100);
        }
        if (frame == null) {
            return null;
        }
        int[] px = reuse != null && reuse.length == frame.length ? reuse : new int[frame.length];
        System.arraycopy(frame, 0, px, 0, frame.length);
        return px;
    }

    private static int[] convert(Image img, int[] into) {
        Image.Plane plane = img.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int stride = plane.getRowStride();
        int pixel = plane.getPixelStride();
        int w = img.getWidth();
        int h = img.getHeight();
        int[] px = into != null && into.length == w * h ? into : new int[w * h];
        byte[] row = new byte[stride];
        for (int y = 0; y < h; y++) {
            buf.position(y * stride);
            buf.get(row, 0, Math.min(stride, buf.remaining()));
            int o = y * w;
            for (int x = 0; x < w; x++) {
                int i = x * pixel;
                px[o + x] = 0xff000000 | (row[i] & 255) << 16 | (row[i + 1] & 255) << 8 | (row[i + 2] & 255);
            }
        }
        return px;
    }

    @Override
    public void log(String line) {
        s.log(line);
    }

    @Override
    public long now() {
        return s.now();
    }

    @Override
    public void panelVisible(boolean visible) {
    }

    @Override
    public void running(boolean running) {
    }

    @Override
    public boolean screenOn() {
        return true;
    }

    @Override
    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Override
    public void status(String text) {
        status = isOpen() ? text : s.clock() + " жду Shizuku: " + error;
    }

    @Override
    public long freebieCooldownMs() {
        return s.freebieCooldownMs();
    }

    @Override
    public int freebieBankCap() {
        return s.freebieBankCap();
    }

    @Override
    public boolean copy(String text) {
        return s.copy(text);
    }

    @Override
    public void dump(String name, int[] argb, int width, int height) {
        s.dump("back-" + name, argb, width, height);
    }
}
