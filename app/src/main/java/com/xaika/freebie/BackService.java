package com.xaika.freebie;

import android.content.AttributionSource;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public class BackService extends IBack.Stub {
    static final String SHELL = "com.android.shell";
    static final int SHELL_UID = 2000;
    static final int PUBLIC = 1;
    static final int OWN_CONTENT_ONLY = 1 << 3;
    static final int SUPPORTS_TOUCH = 1 << 6;
    static final int ROTATES_WITH_CONTENT = 1 << 7;
    static final int TRUSTED = 1 << 10;
    static final int OWN_DISPLAY_GROUP = 1 << 11;
    static final int ALWAYS_UNLOCKED = 1 << 12;
    static final int TOUCH_FEEDBACK_DISABLED = 1 << 13;
    static final int OWN_FOCUS = 1 << 14;

    private final Context base;
    private Context shell;
    private VirtualDisplay display;
    private int displayId = -1;
    private Object input;
    private Method inject;
    private Method setDisplayId;
    private String error = "";

    public BackService() {
        this(null);
    }

    public BackService(Context context) {
        base = context;
    }

    static final class Shell extends ContextWrapper {
        Shell(Context base) {
            super(base);
        }

        @Override
        public String getPackageName() {
            return SHELL;
        }

        @Override
        public String getOpPackageName() {
            return SHELL;
        }

        @Override
        public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(SHELL_UID).setPackageName(SHELL).build();
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    private Context shell() throws Exception {
        if (shell == null) {
            Context b = base;
            if (b == null) {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object thread = at.getMethod("systemMain").invoke(null);
                b = (Context) at.getMethod("getSystemContext").invoke(thread);
            }
            shell = new Shell(b);
        }
        return shell;
    }

    @Override
    public void destroy() {
        close();
        System.exit(0);
    }

    @Override
    public synchronized int open(Surface surface, int width, int height, int dpi) {
        close();
        try {
            Constructor<DisplayManager> c = DisplayManager.class.getDeclaredConstructor(Context.class);
            c.setAccessible(true);
            DisplayManager dm = c.newInstance(shell());
            int flags = PUBLIC | OWN_CONTENT_ONLY | SUPPORTS_TOUCH | ROTATES_WITH_CONTENT;
            int extra = 0;
            if (Build.VERSION.SDK_INT >= 33) {
                extra |= TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED | TOUCH_FEEDBACK_DISABLED;
            }
            if (Build.VERSION.SDK_INT >= 34) {
                extra |= OWN_FOCUS;
            }
            try {
                display = dm.createVirtualDisplay("obelisk-tracker", width, height, dpi, surface, flags | extra);
            } catch (SecurityException e) {
                error = "без доп. флагов: " + e.getMessage();
                display = dm.createVirtualDisplay("obelisk-tracker", width, height, dpi, surface, flags);
            }
            displayId = display.getDisplay().getDisplayId();
            return displayId;
        } catch (Throwable t) {
            error = "экран: " + t;
            return -1;
        }
    }

    @Override
    public synchronized void close() {
        if (display != null) {
            display.release();
        }
        display = null;
        displayId = -1;
    }

    private static String run(String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                out.append(line).append('\n');
            }
        }
        p.waitFor();
        return out.toString();
    }

    @Override
    public boolean start(String component) {
        if (displayId < 0) {
            return false;
        }
        try {
            String out = run("am", "start", "--display", String.valueOf(displayId), "-f", "0x10000000", "-n", component);
            if (out.contains("Error")) {
                error = "запуск: " + out.trim();
                return false;
            }
            return true;
        } catch (Exception e) {
            error = "запуск: " + e;
            return false;
        }
    }

    @Override
    public boolean gameShown(String pkg) {
        if (displayId < 0) {
            return false;
        }
        try {
            String out = run("dumpsys", "activity", "activities");
            String head = "Display #" + displayId + " ";
            int at = out.indexOf(head);
            if (at < 0) {
                return false;
            }
            int end = out.indexOf("\nDisplay #", at + head.length());
            String block = out.substring(at, end < 0 ? out.length() : end);
            return block.contains("A=") && block.contains(pkg);
        } catch (Exception e) {
            error = "проверка: " + e;
            return false;
        }
    }

    private void prepareInput() throws Exception {
        if (inject != null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 34) {
            Class<?> g = Class.forName("android.hardware.input.InputManagerGlobal");
            input = g.getMethod("getInstance").invoke(null);
            inject = g.getMethod("injectInputEvent", InputEvent.class, int.class);
        } else {
            Class<?> m = Class.forName("android.hardware.input.InputManager");
            input = m.getDeclaredMethod("getInstance").invoke(null);
            inject = m.getMethod("injectInputEvent", InputEvent.class, int.class);
        }
        setDisplayId = InputEvent.class.getMethod("setDisplayId", int.class);
    }

    @Override
    public void touch(int action, float x, float y, long downTime) {
        if (displayId < 0) {
            return;
        }
        try {
            prepareInput();
            MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
            props[0].id = 0;
            props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
            MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
            coords[0].x = x;
            coords[0].y = y;
            coords[0].pressure = action == MotionEvent.ACTION_UP ? 0f : 1f;
            coords[0].size = 1f;
            MotionEvent e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, props, coords,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
            setDisplayId.invoke(e, displayId);
            inject.invoke(input, e, 0);
            e.recycle();
        } catch (Throwable t) {
            error = "нажатие: " + t;
        }
    }

    @Override
    public String clip() {
        try {
            Constructor<ClipboardManager> c = ClipboardManager.class.getDeclaredConstructor(Context.class, Handler.class);
            c.setAccessible(true);
            ClipboardManager cm = c.newInstance(shell(), null);
            ClipData data = cm.getPrimaryClip();
            if (data == null || data.getItemCount() == 0 || data.getItemAt(0).getText() == null) {
                return "";
            }
            return data.getItemAt(0).getText().toString();
        } catch (Throwable t) {
            error = "буфер: " + t;
            return null;
        }
    }

    @Override
    public String error() {
        return error;
    }
}
