package com.xaika.freebie;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public class FreebieService extends AccessibilityService implements Collector.Device, Collector.Memory {
    static final long LOG_MAX_BYTES = 1024 * 1024;
    static final int PANEL_RETRIES = 5;
    static final long PANEL_RETRY_MS = 2000;
    static final int GREEN = 0xFF2E7D32;
    static final int RED = 0xFFC62828;
    static volatile FreebieService instance;
    private static volatile String cardsResult;
    static volatile String pendingExport;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Executor shotExecutor = Executors.newSingleThreadExecutor();
    private volatile String topPackage = "";
    private volatile float scale = 1f;
    private SharedPreferences prefs;
    private File logFile;
    private Collector collector;
    private Exporter.Templates exportTemplates;
    private Matcher.Image[] freebieTemplates;
    private Back back;
    private Collector backCollector;
    private volatile boolean backStarting;
    private Offline offline;
    private volatile boolean exporting;
    private volatile boolean scanning;
    private WindowManager wm;
    private View panel;
    private TextView button;
    private TextView status;
    private TextView pinsButton;
    private ScrollView pinsBox;
    private LinearLayout pinsList;
    private long lastShot;
    private boolean wantPanel;

    @Override
    protected void onServiceConnected() {
        prefs = getSharedPreferences("freebie", MODE_PRIVATE);
        logFile = Journal.logFile(this);
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            log("падение в потоке " + thread.getName() + ": " + trace);
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
        try {
            freebieTemplates = new Matcher.Image[] {asset("store_button.png"), asset("store_screen.png"),
                    asset("freebie_label.png"), asset("freebie_ready.png"), asset("menu_close.png")};
            collector = collector(this, this);
            offline = new Offline(asset("offline_title.png"), asset("offline_summary.png"));
            exportTemplates = new Exporter.Templates(asset("export_menu_button.png"), asset("export_close.png"),
                    asset("export_options.png"), asset("export_codes.png"), asset("export_submit.png"),
                    asset("export_typed.png"), asset("export_done.png"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        instance = this;
        log("служба подключена, версия " + BuildInfo.versionName(this));
        back = new Back(this);
        backCollector = collector(back, new BackMemory());
        if (on()) {
            ui.post(() -> {
                ensurePanel(0);
                collector.resume();
            });
        } else if (prefs.getBoolean("backOn", false)) {
            startBack();
        }
    }

    private Collector collector(Collector.Device device, Collector.Memory memory) {
        Matcher.Image[] t = freebieTemplates;
        return new Collector(device, memory, t[0], t[1], t[2], t[3], t[4]);
    }

    final class BackMemory implements Collector.Memory {
        @Override
        public int claimed() {
            return prefs.getInt("backClaimed", 0);
        }

        @Override
        public void claimed(int count) {
            prefs.edit().putInt("backClaimed", count).apply();
        }

        @Override
        public boolean on() {
            return prefs.getBoolean("backOn", false);
        }

        @Override
        public void on(boolean on) {
            prefs.edit().putBoolean("backOn", on).commit();
        }
    }

    boolean backMode() {
        return "back".equals(prefs.getString("mode", "main"));
    }

    void mode(boolean background) {
        prefs.edit().putString("mode", background ? "back" : "main").apply();
    }

    boolean backCollecting() {
        return backCollector != null && (backCollector.isRunning() || backStarting);
    }

    String backStatus() {
        if (back == null) {
            return "";
        }
        if (backStarting) {
            return "открываю второй экран…";
        }
        return backCollector.isRunning() ? back.lastStatus() + "\nсобрано: " + backCollector.claimed() : back.error();
    }

    boolean startBack() {
        if (backStarting || backCollector.isRunning() || busy()) {
            return false;
        }
        backStarting = true;
        new Thread(() -> {
            try {
                if (collecting()) {
                    ui.post(this::close);
                }
                if (back.open()) {
                    backCollector.start();
                } else {
                    log("фон: не запустился — " + back.error());
                    prefs.edit().putBoolean("backOn", false).apply();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                backStarting = false;
            }
        }, "back-start").start();
        return true;
    }

    void stopBack() {
        new Thread(() -> {
            backCollector.stop("остановлено");
            if (!busy()) {
                back.close();
                log("фон: второй экран закрыт, игра вернулась на основной");
            }
        }, "back-stop").start();
    }

    private Collector.Device botDevice() throws InterruptedException {
        if (!backMode()) {
            return this;
        }
        if (back.open()) {
            return back;
        }
        log("фон: " + back.error() + " — работаю на основном экране");
        return this;
    }

    private void afterBot(Collector.Device dev) {
        if (dev == back && !backCollector.isRunning() && !backStarting) {
            back.close();
        }
    }

    void launch() {
        ui.post(() -> {
            ensurePanel(0);
            collector.start();
        });
    }

    private void ensurePanel(int attempt) {
        wantPanel = true;
        if (panel != null) {
            return;
        }
        try {
            showPanel();
        } catch (WindowManager.BadTokenException | IllegalStateException e) {
            panel = null;
            button = null;
            status = null;
            if (attempt + 1 < PANEL_RETRIES) {
                log("панель не показалась (" + e.getClass().getSimpleName() + ") — повтор через 2 с");
                ui.postDelayed(() -> {
                    if (wantPanel) {
                        ensurePanel(attempt + 1);
                    }
                }, PANEL_RETRY_MS);
            } else {
                log("панель не показалась после " + PANEL_RETRIES + " попыток: " + e);
            }
        }
    }

    boolean exporting() {
        return exporting;
    }

    static String takeCardsResult() {
        String r = cardsResult;
        cardsResult = null;
        return r;
    }

    boolean busy() {
        return exporting || scanning;
    }

    boolean scanCards() {
        return scanCards(null);
    }

    boolean scanCards(String pcId) {
        if (busy()) {
            return false;
        }
        scanning = true;
        new Thread(() -> {
            boolean wasRunning = collector.isRunning();
            boolean backWasRunning = backCollector.isRunning();
            Collector.Device dev = this;
            String json = null;
            String message;
            try {
                if (wasRunning) {
                    collector.halt();
                }
                if (backWasRunning) {
                    backCollector.halt();
                }
                dev = botDevice();
                Intent game = getPackageManager().getLaunchIntentForPackage(Collector.GAME);
                if (game == null) {
                    message = "игра не установлена";
                } else {
                    if (dev == this) {
                        game.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(game);
                    }
                    sleep(4_000);
                    status("карты: читаю…");
                    CardReader.Atlas atlas;
                    try (InputStream in = Data.open(this, "cards.bin")) {
                        atlas = CardReader.Atlas.read(in);
                    }
                    CardBot bot = new CardBot(dev, new CardBot.Templates(asset("export_menu_button.png"),
                            asset("export_close.png"), asset("export_options.png"), asset("cards_odds.png")), atlas).offline(offline);
                    CardBot.Result r = bot.run();
                    message = r.restored ? r.message : r.message + " (галочки Menu Options не вернулись — проверьте вручную)";
                    if (r.ok) {
                        json = CardBot.json(r.cards);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                message = "прервано";
            } catch (Throwable t) {
                log("карты: ошибка " + t);
                message = "ошибка " + t.getClass().getSimpleName();
            } finally {
                scanning = false;
                if (wasRunning) {
                    collector.start();
                }
                if (backWasRunning) {
                    backCollector.start();
                }
                afterBot(dev);
            }
            String text = json != null ? "Карты прочитаны — откройте Obelisk Tracker, чтобы сохранить" : "Карты не прочитаны: " + message;
            cardsResult = "{\"cards\":" + (json == null ? "null" : json) + ",\"message\":" + CardBot.quote(message) + "}";
            if (pcId != null) {
                Pc.reply(this, pcId, PcReply.CARDS, json != null ? PcReply.OK : PcReply.FAIL, message, cardsResult);
            }
            status(text);
            ui.post(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
        }, "cards").start();
        return true;
    }

    boolean exportStats(boolean openGame) {
        return exportStats(openGame, null);
    }

    boolean exportStats(boolean openGame, String pcId) {
        if (busy() || exportTemplates == null) {
            return false;
        }
        exporting = true;
        new Thread(() -> {
            boolean wasRunning = collector.isRunning();
            boolean backWasRunning = backCollector.isRunning();
            Collector.Device dev = this;
            try {
                if (wasRunning) {
                    collector.halt();
                }
                if (backWasRunning) {
                    backCollector.halt();
                }
                dev = botDevice();
                if (dev == back) {
                    sleep(4_000);
                    status("EXPORTSTATS в фоне…");
                    Exporter.Result r = new Exporter(back, exportTemplates).offline(offline).run();
                    String text = r.ok ? back.clip() : null;
                    if (r.ok && text != null && !text.trim().isEmpty()) {
                        pendingExport = text;
                        status("выгрузка готова — откройте Obelisk Tracker");
                        log("EXPORTSTATS в фоне: выгрузка получена");
                        if (pcId != null) {
                            Pc.reply(this, pcId, PcReply.EXPORT, PcReply.OK, "", text);
                        }
                        MainActivity m = MainActivity.instance;
                        if (m != null) {
                            m.pendingReady();
                        }
                    } else {
                        String why = r.ok ? "буфер обмена не прочитан" : r.message;
                        status("выгрузка не удалась: " + why);
                        log("EXPORTSTATS в фоне: " + why);
                        if (pcId != null) {
                            Pc.reply(this, pcId, PcReply.EXPORT, PcReply.FAIL, why, null);
                        }
                    }
                    return;
                }
                if (openGame || !Collector.GAME.equals(activePackage())) {
                    Intent game = getPackageManager().getLaunchIntentForPackage(Collector.GAME);
                    if (game == null) {
                        status("выгрузка: игра не установлена");
                        if (pcId != null) {
                            Pc.reply(this, pcId, PcReply.EXPORT, PcReply.FAIL, "игра не установлена", null);
                        }
                        return;
                    }
                    game.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(game);
                    sleep(4_000);
                }
                status("EXPORTSTATS…");
                Exporter.Result r = new Exporter(this, exportTemplates).offline(offline).run();
                status(r.ok ? "выгрузка: читаю буфер" : "выгрузка не удалась: " + r.message);
                if (r.ok) {
                    Intent open = new Intent(this, MainActivity.class).setAction(MainActivity.IMPORT)
                            .putExtra(MainActivity.BACK, !openGame || pcId != null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (pcId != null) {
                        open.putExtra(MainActivity.PC, pcId);
                    }
                    startActivity(open);
                } else if (pcId != null) {
                    Pc.reply(this, pcId, PcReply.EXPORT, PcReply.FAIL, r.message, null);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable t) {
                log("выгрузка: ошибка " + t);
                status("выгрузка не удалась");
                if (pcId != null) {
                    Pc.reply(this, pcId, PcReply.EXPORT, PcReply.FAIL, "ошибка " + t.getClass().getSimpleName(), null);
                }
            } finally {
                exporting = false;
                if (wasRunning) {
                    collector.start();
                }
                if (backWasRunning) {
                    backCollector.start();
                }
                afterBot(dev);
            }
        }, "export").start();
        return true;
    }

    void shutdown() {
        ui.post(this::close);
    }

    boolean collecting() {
        return wantPanel && on();
    }

    private void close() {
        wantPanel = false;
        collector.stop("");
        removePanel();
        System.gc();
    }

    private void removePanel() {
        if (panel != null) {
            try {
                wm.removeView(panel);
            } catch (IllegalArgumentException ignored) {
            }
        }
        panel = null;
        button = null;
        status = null;
        pinsButton = null;
        pinsBox = null;
        pinsList = null;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.getPackageName() != null) {
            String pkg = event.getPackageName().toString();
            if (!pkg.equals(getPackageName())) {
                topPackage = pkg;
            }
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        log("система просит память (уровень " + level + ") — сбрасываю снимки");
        if (collector != null) {
            collector.dropShots();
        }
    }

    @Override
    public void onDestroy() {
        instance = null;
        wantPanel = false;
        log("служба остановлена системой");
        if (collector != null) {
            collector.halt();
        }
        if (backCollector != null) {
            backCollector.halt();
        }
        if (back != null) {
            back.close();
        }
        removePanel();
        super.onDestroy();
    }

    private Matcher.Image asset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            bmp.recycle();
            return new Matcher.Image(px, w, h);
        }
    }

    private int dp(float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private void showPanel() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(6), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC202020);
        bg.setCornerRadius(dp(14));
        root.setBackground(bg);

        TextView toggle = new TextView(this);
        toggle.setTextSize(22);
        toggle.setTextColor(0xFFFFFFFF);
        toggle.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(GREEN);
        toggle.setBackground(circle);
        toggle.setText("▶");
        root.addView(toggle, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView text = new TextView(this);
        text.setTextColor(0xFFFFFFFF);
        text.setTextSize(11);
        text.setMaxWidth(dp(150));
        text.setPadding(dp(8), 0, 0, 0);
        text.setText("Freebie: выкл");
        root.addView(text);

        TextView exportButton = new TextView(this);
        exportButton.setText("⇩");
        exportButton.setTextSize(20);
        exportButton.setTextColor(0xFFFFFFFF);
        exportButton.setGravity(Gravity.CENTER);
        exportButton.setContentDescription("EXPORTSTATS");
        exportButton.setPadding(dp(10), 0, 0, 0);
        exportButton.setOnClickListener(v -> exportStats(false));
        root.addView(exportButton, new LinearLayout.LayoutParams(dp(34), dp(44)));

        TextView pinsToggle = new TextView(this);
        pinsToggle.setTextSize(14);
        pinsToggle.setTextColor(0xFFFFFFFF);
        pinsToggle.setGravity(Gravity.CENTER);
        pinsToggle.setContentDescription("Закреплено");
        pinsToggle.setPadding(dp(8), 0, 0, 0);
        pinsToggle.setOnClickListener(v -> {
            prefs.edit().putBoolean("pinsOpen", !prefs.getBoolean("pinsOpen", false)).apply();
            fillPins();
        });
        root.addView(pinsToggle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)));

        TextView closeButton = new TextView(this);
        closeButton.setText("✕");
        closeButton.setTextSize(18);
        closeButton.setTextColor(0xFFBDBDBD);
        closeButton.setGravity(Gravity.CENTER);
        closeButton.setPadding(dp(10), 0, 0, 0);
        closeButton.setOnClickListener(v -> close());
        root.addView(closeButton, new LinearLayout.LayoutParams(dp(34), dp(44)));

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(bg);
        root.setBackground(null);
        outer.addView(root);
        ScrollView box = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(10), 0, dp(10), dp(8));
        box.addView(list);
        outer.addView(box);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(8);
        lp.y = dp(140);

        View.OnTouchListener drag = new View.OnTouchListener() {
            float startX;
            float startY;
            int originX;
            int originY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = e.getRawX();
                        startY = e.getRawY();
                        originX = lp.x;
                        originY = lp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - startX;
                        float dy = e.getRawY() - startY;
                        if (Math.abs(dx) + Math.abs(dy) > dp(8)) {
                            moved = true;
                        }
                        if (moved && panel != null && panel.isAttachedToWindow()) {
                            lp.x = originX + (int) dx;
                            lp.y = originY + (int) dy;
                            wm.updateViewLayout(panel, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved && v == button) {
                            toggle();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        };
        toggle.setOnTouchListener(drag);
        text.setOnTouchListener(drag);

        wm.addView(outer, lp);
        panel = outer;
        button = toggle;
        status = text;
        pinsButton = pinsToggle;
        pinsBox = box;
        pinsList = list;
        running(collector.isRunning());
        fillPins();
    }

    private JSONObject panelData() {
        try {
            return new JSONObject(prefs.getString("panel", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    void updatePanel(String json) {
        prefs.edit().putString("panel", json).apply();
        ui.post(this::fillPins);
    }

    static String takeUnpinned(SharedPreferences prefs) {
        String gone = prefs.getString("unpinned", "[]");
        prefs.edit().remove("unpinned").apply();
        return gone;
    }

    private void unpin(String ref) {
        try {
            JSONArray gone = new JSONArray(prefs.getString("unpinned", "[]"));
            gone.put(ref);
            JSONObject data = panelData();
            JSONArray pins = data.optJSONArray("pins");
            JSONArray left = new JSONArray();
            for (int i = 0; pins != null && i < pins.length(); i++) {
                JSONObject pin = pins.getJSONObject(i);
                if (!ref.equals(pin.optString("ref"))) {
                    left.put(pin);
                }
            }
            data.put("pins", left);
            prefs.edit().putString("unpinned", gone.toString()).putString("panel", data.toString()).apply();
        } catch (Exception e) {
            log("открепление: " + e);
        }
        Toast.makeText(this, "Откреплено", Toast.LENGTH_SHORT).show();
        fillPins();
    }

    private TextView line(String text, float size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setMaxWidth(dp(250));
        return v;
    }

    private void fillPins() {
        if (pinsList == null) {
            return;
        }
        JSONArray pins = panelData().optJSONArray("pins");
        int count = pins == null ? 0 : pins.length();
        boolean open = prefs.getBoolean("pinsOpen", false);
        pinsButton.setText("📌" + (count > 0 ? count : "") + (open ? "▴" : "▾"));
        pinsList.removeAllViews();
        pinsBox.setVisibility(open ? View.VISIBLE : View.GONE);
        if (!open) {
            return;
        }
        for (int i = 0; i < count; i++) {
            JSONObject pin = pins.optJSONObject(i);
            if (pin == null) {
                continue;
            }
            String value = pin.optString("value");
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(0, dp(6), 0, dp(6));
            TextView head = line(pin.optString("title") + (value.isEmpty() ? "" : "  ·  " + value) + (pin.optString("note").isEmpty() ? "" : "  ▾"), 12, 0xFFFFFFFF);
            TextView note = line(pin.optString("note"), 11, 0xFFCFC8BD);
            note.setVisibility(View.GONE);
            item.addView(head);
            item.addView(note);
            String ref = pin.optString("ref");
            item.setOnClickListener(v -> note.setVisibility(note.getVisibility() == View.VISIBLE || note.getText().length() == 0 ? View.GONE : View.VISIBLE));
            item.setOnLongClickListener(v -> {
                unpin(ref);
                return true;
            });
            pinsList.addView(item);
        }
        TextView add = line(count == 0 ? "Закрепите карту, трекер, мир или подсказку в приложении  +" : "+ Закрепить · удержание — открепить", 11, 0xFFE8C25A);
        add.setPadding(0, dp(6), 0, 0);
        add.setOnClickListener(v -> {
            Intent app = new Intent(this, MainActivity.class);
            app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(app);
        });
        pinsList.addView(add);
        LinearLayout.LayoutParams boxSize = (LinearLayout.LayoutParams) pinsBox.getLayoutParams();
        boxSize.height = count > 4 ? dp(230) : LinearLayout.LayoutParams.WRAP_CONTENT;
        pinsBox.setLayoutParams(boxSize);
    }

    private JSONObject freebieData() {
        JSONObject f = panelData().optJSONObject("freebie");
        return f != null ? f : new JSONObject();
    }

    @Override
    public long freebieCooldownMs() {
        return freebieData().optLong("cooldown") * 1000;
    }

    @Override
    public int freebieBankCap() {
        return freebieData().optInt("cap");
    }

    private void toggle() {
        if (collector.isRunning()) {
            collector.stop("остановлено");
        } else {
            collector.start();
        }
    }

    @Override
    public boolean on() {
        return prefs.getBoolean("on", false);
    }

    @Override
    public void on(boolean value) {
        prefs.edit().putBoolean("on", value).commit();
    }

    @Override
    public int claimed() {
        return prefs.getInt("claimed", 0);
    }

    @Override
    public void claimed(int count) {
        prefs.edit().putInt("claimed", count).apply();
    }

    @Override
    public long now() {
        return SystemClock.elapsedRealtime();
    }

    @Override
    public String clock() {
        return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
    }

    @Override
    public void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Override
    public boolean screenOn() {
        return ((PowerManager) getSystemService(POWER_SERVICE)).isInteractive();
    }

    @Override
    public String activePackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && root.getPackageName() != null) {
            String pkg = root.getPackageName().toString();
            if (!pkg.equals(getPackageName())) {
                topPackage = pkg;
            }
        }
        return topPackage;
    }

    @Override
    public boolean copy(String text) {
        boolean[] ok = {false};
        CountDownLatch done = new CountDownLatch(1);
        ui.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("code", text));
                    ok[0] = true;
                }
            } catch (RuntimeException e) {
                log("буфер: " + e);
            } finally {
                done.countDown();
            }
        });
        try {
            return done.await(2, TimeUnit.SECONDS) && ok[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public void status(String text) {
        ui.post(() -> {
            if (status != null) {
                status.setText(text);
            }
        });
    }

    @Override
    public void running(boolean running) {
        ui.post(() -> {
            if (button == null) {
                return;
            }
            button.setText(running ? "■" : "▶");
            ((GradientDrawable) button.getBackground()).setColor(running ? RED : GREEN);
        });
    }

    @Override
    public void panelVisible(boolean visible) {
        CountDownLatch done = new CountDownLatch(1);
        ui.post(() -> {
            if (panel != null) {
                panel.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            }
            done.countDown();
        });
        try {
            done.await(1, TimeUnit.SECONDS);
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public synchronized void log(String line) {
        if (logFile == null) {
            return;
        }
        if (line.startsWith("работаю:")) {
            line += ", нативная " + Debug.getNativeHeapAllocatedSize() / (1024 * 1024) + " МБ";
        }
        try {
            if (logFile.length() > LOG_MAX_BYTES) {
                File old = new File(logFile.getPath() + ".1");
                old.delete();
                logFile.renameTo(old);
            }
            try (FileWriter w = new FileWriter(logFile, true)) {
                w.write(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + line + "\n");
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public int[] grab(int[] reuse) throws InterruptedException {
        long wait = 1100 - (now() - lastShot);
        if (wait > 0) {
            Thread.sleep(wait);
        }
        lastShot = now();
        Bitmap[] result = new Bitmap[1];
        boolean[] abandoned = new boolean[1];
        CountDownLatch done = new CountDownLatch(1);
        takeScreenshot(0, shotExecutor, new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult shot) {
                HardwareBuffer buffer = shot.getHardwareBuffer();
                Bitmap wrapped = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
                Bitmap copy = null;
                if (wrapped != null) {
                    copy = wrapped.copy(Bitmap.Config.ARGB_8888, false);
                    wrapped.recycle();
                }
                buffer.close();
                synchronized (abandoned) {
                    if (abandoned[0]) {
                        if (copy != null) {
                            copy.recycle();
                        }
                    } else {
                        result[0] = copy;
                    }
                }
                done.countDown();
            }

            @Override
            public void onFailure(int errorCode) {
                done.countDown();
            }
        });
        boolean finished = done.await(5, TimeUnit.SECONDS);
        Bitmap bmp;
        synchronized (abandoned) {
            abandoned[0] = true;
            bmp = result[0];
        }
        if (!finished || bmp == null) {
            if (bmp != null) {
                bmp.recycle();
            }
            return null;
        }
        scale = bmp.getWidth() / (float) Collector.BASE_WIDTH;
        if (bmp.getWidth() != Collector.BASE_WIDTH) {
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, Collector.BASE_WIDTH, Math.round(bmp.getHeight() / scale), true);
            bmp.recycle();
            bmp = scaled;
        }
        int size = bmp.getWidth() * bmp.getHeight();
        int[] px = reuse != null && reuse.length == size ? reuse : new int[size];
        bmp.getPixels(px, 0, bmp.getWidth(), 0, 0, bmp.getWidth(), bmp.getHeight());
        bmp.recycle();
        return px;
    }

    @Override
    public void gesture(int x1, int y1, int x2, int y2, long durationMs) throws InterruptedException {
        Path path = new Path();
        path.moveTo(x1 * scale, y1 * scale);
        int nudge = x1 == x2 && y1 == y2 ? 1 : 0;
        path.lineTo(x2 * scale + nudge, y2 * scale);
        dispatch(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build(), durationMs);
    }

    @Override
    public void drag(int x1, int y1, int x2, int y2, long moveMs, long holdMs) throws InterruptedException {
        Path move = new Path();
        move.moveTo(x1 * scale, y1 * scale);
        move.lineTo(x2 * scale, y2 * scale);
        GestureDescription.StrokeDescription first = new GestureDescription.StrokeDescription(move, 0, moveMs, true);
        if (!dispatch(new GestureDescription.Builder().addStroke(first).build(), moveMs)) {
            return;
        }
        Path hold = new Path();
        hold.moveTo(x2 * scale, y2 * scale);
        hold.lineTo(x2 * scale + 1, y2 * scale);
        dispatch(new GestureDescription.Builder().addStroke(first.continueStroke(hold, 0, holdMs, false)).build(), holdMs);
    }

    @Override
    public void dump(String name, int[] argb, int width, int height) {
        File dir = getExternalFilesDir("debug");
        if (dir == null) {
            return;
        }
        Bitmap bmp = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException e) {
            log("снимок " + name + " не сохранён: " + e);
        } finally {
            bmp.recycle();
        }
    }

    private boolean dispatch(GestureDescription gesture, long durationMs) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = {false};
        boolean sent = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription g) {
                ok[0] = true;
                done.countDown();
            }

            @Override
            public void onCancelled(GestureDescription g) {
                done.countDown();
            }
        }, ui);
        if (!sent) {
            log("жест не отправлен");
            return false;
        }
        done.await(durationMs + 2000, TimeUnit.MILLISECONDS);
        if (!ok[0]) {
            log("жест отменён");
        }
        return ok[0];
    }
}
