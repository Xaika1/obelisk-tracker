package com.xaika.freebie;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    static final String IMPORT = "com.xaika.freebie.IMPORT";
    static final String BACK = "back";
    static final String PC = "pc";
    static final String START = "https://" + HOST + "/web/index.html";
    private static final int PICK_FILE = 1;
    private static final int SAVE_FILE = 2;
    private static final long DATA_EVERY_MS = 6 * 60 * 60 * 1000L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;
    private ValueCallback<Uri[]> pending;
    private String saveText;
    private Release available;
    private String safe = "0px,0px,0px,0px";
    private boolean importWanted;
    private boolean returnToGame;
    private String pcId;
    private volatile String pendingImport;
    static volatile MainActivity instance;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        instance = this;
        web = new WebView(this);
        web.setBackgroundColor(0xFF17181E);
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            float d = getResources().getDisplayMetrics().density;
            safe = String.format(Locale.ROOT, "%.1fpx,%.1fpx,%.1fpx,%.1fpx",
                    bars.top / d, bars.right / d, Math.max(bars.bottom, ime.bottom) / d, bars.left / d);
            applySafe();
            return insets;
        });
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return asset(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                applySafe();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !HOST.equals(request.getUrl().getHost());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pending != null) {
                    pending.onReceiveValue(null);
                }
                pending = callback;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                startActivityForResult(pick, PICK_FILE);
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "OTBridge");
        setContentView(web);
        if (saved != null) {
            web.restoreState(saved);
        }
        if (web.getUrl() == null) {
            web.loadUrl(START);
        }
        importWanted = saved == null && IMPORT.equals(getIntent().getAction());
        returnToGame = importWanted && getIntent().getBooleanExtra(BACK, false);
        pcId = importWanted ? getIntent().getStringExtra(PC) : null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (IMPORT.equals(intent.getAction())) {
            importWanted = true;
            returnToGame = intent.getBooleanExtra(BACK, false);
            pcId = intent.getStringExtra(PC);
            if (hasWindowFocus()) {
                takeClipboard();
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && importWanted) {
            takeClipboard();
        }
    }

    private void takeClipboard() {
        importWanted = false;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = cm.getPrimaryClip();
        String text = "";
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence c = clip.getItemAt(0).coerceToText(this);
            text = c == null ? "" : c.toString();
        }
        pendingImport = text;
        if (pcId != null) {
            boolean got = !text.trim().isEmpty();
            Pc.reply(this, pcId, PcReply.EXPORT, got ? PcReply.OK : PcReply.FAIL, got ? "" : "буфер обмена пуст", got ? text : null);
            pcId = null;
        }
        web.evaluateJavascript("window.OT && window.OT.checkPending()", null);
    }

    private void backToGame() {
        ui.postDelayed(() -> {
            Intent game = getPackageManager().getLaunchIntentForPackage(Collector.GAME);
            if (game != null) {
                startActivity(game);
            }
        }, 1_500);
    }

    private void applySafe() {
        String[] p = safe.split(",");
        web.evaluateJavascript("(function(s){s.setProperty('--safe-top','" + p[0] + "');s.setProperty('--safe-right','" + p[1]
                + "');s.setProperty('--safe-bottom','" + p[2] + "');s.setProperty('--safe-left','" + p[3]
                + "');})(document.documentElement.style)", null);
    }

    WebResourceResponse asset(Uri url) {
        if (HOST.equals(url.getHost()) && url.getPath() != null && url.getPath().startsWith("/debug/")) {
            java.io.File f = Journal.shot(this, url.getPath().substring("/debug/".length()));
            try {
                if (f != null) {
                    return new WebResourceResponse("image/png", null, new java.io.FileInputStream(f));
                }
            } catch (IOException ignored) {
            }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.emptyMap(), null);
        }
        if (!HOST.equals(url.getHost()) || url.getPath() == null || !url.getPath().startsWith("/web/")) {
            return null;
        }
        String path = url.getPath().substring(1);
        if (path.contains("..")) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.emptyMap(), null);
        }
        String data = path.startsWith("web/data/") ? path.substring("web/data/".length()) : null;
        try {
            InputStream in = data != null && Data.handles(data) ? Data.open(this, data) : getAssets().open(path);
            WebResourceResponse res = new WebResourceResponse(mime(path), "utf-8", in);
            res.setResponseHeaders(Collections.singletonMap("Cache-Control", "no-cache"));
            return res;
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.emptyMap(), null);
        }
    }

    static String mime(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.OT && window.OT.refresh()", null);
        web.evaluateJavascript("window.OT && window.OT.checkCards && window.OT.checkCards()", null);
        checkUpdate(false);
        checkData(false);
        takePendingExport();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri uri = resultCode == RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == PICK_FILE && pending != null) {
            pending.onReceiveValue(uri == null ? null : new Uri[] {uri});
            pending = null;
        } else if (requestCode == SAVE_FILE && uri != null && saveText != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) {
                    throw new IOException("нет доступа к файлу");
                }
                out.write(saveText.getBytes(StandardCharsets.UTF_8));
                toast("Сохранено");
            } catch (IOException e) {
                toast("Не сохранилось: " + e.getMessage());
            }
            saveText = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        web.destroy();
        super.onDestroy();
    }

    private void toast(String text) {
        ui.post(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    private boolean serviceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return !TextUtils.isEmpty(list) && list.contains(getPackageName() + "/");
    }

    private String status(String error) {
        FreebieService service = FreebieService.instance;
        boolean enabled = serviceEnabled() && service != null;
        boolean running = enabled && service.collecting();
        boolean back = enabled && service.backMode();
        boolean backRunning = enabled && service.backCollecting();
        String backStatus = enabled ? service.backStatus() : "";
        return "{\"enabled\":" + enabled + ",\"running\":" + running
                + ",\"mode\":\"" + (back ? "back" : "main") + "\",\"access\":\"" + Back.access() + "\""
                + ",\"backRunning\":" + backRunning + ",\"backStatus\":" + CardBot.quote(backStatus == null ? "" : backStatus)
                + (error == null ? "" : ",\"error\":\"" + error + "\"") + "}";
    }

    void pendingReady() {
        ui.post(this::takePendingExport);
    }

    private void takePendingExport() {
        String text = FreebieService.pendingExport;
        if (text == null || web == null) {
            return;
        }
        FreebieService.pendingExport = null;
        pendingImport = text;
        web.evaluateJavascript("window.OT && window.OT.checkPending()", null);
    }

    private String startCollecting() {
        FreebieService service = FreebieService.instance;
        if (!serviceEnabled() || service == null) {
            ui.post(() -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            return status("disabled");
        }
        service.launch();
        ui.post(() -> {
            Intent game = getPackageManager().getLaunchIntentForPackage(Collector.GAME);
            if (game != null) {
                startActivity(game);
            } else {
                toast("Сбор запущен. Откройте Obelisk Miner.");
            }
        });
        return status(null);
    }

    private void install() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("Разрешите установку из этого приложения и вернитесь назад");
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        toast("Скачиваю " + available.name + "…");
        new Thread(() -> {
            try {
                Updater.install(getApplicationContext());
            } catch (Exception e) {
                toast("Не скачалось: " + e.getMessage());
            }
        }, "update").start();
    }

    private void checkUpdate(boolean manual) {
        long installed = BuildInfo.versionCode(this);
        new Thread(() -> {
            Release latest = null;
            String error = null;
            try {
                latest = Updater.latest();
            } catch (Exception e) {
                error = e.getMessage();
            }
            Release found = latest;
            String failed = error;
            ui.post(() -> {
                if (found != null && found.newerThan(installed)) {
                    available = found;
                    if (manual) {
                        install();
                    } else {
                        toast("Есть версия " + found.name + ": Ещё → Проверить обновление");
                    }
                } else if (manual) {
                    toast(failed != null ? "Не удалось проверить: " + failed : "Установлена последняя версия");
                }
            });
        }, "update-check").start();
    }

    private void checkData(boolean manual) {
        android.content.SharedPreferences prefs = getSharedPreferences("freebie", MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!manual && now - prefs.getLong("dataChecked", 0) < DATA_EVERY_MS) {
            return;
        }
        prefs.edit().putLong("dataChecked", now).apply();
        new Thread(() -> {
            DataPack got = null;
            String error = null;
            try {
                got = Data.update(getApplicationContext());
            } catch (Exception e) {
                error = e.getMessage();
            }
            DataPack fresh = got;
            String failed = error;
            ui.post(() -> {
                if (fresh != null) {
                    toast("Данные обновлены (игра " + fresh.game + ")");
                    web.evaluateJavascript("window.OT && window.OT.dataUpdated && window.OT.dataUpdated()", null);
                } else if (manual && failed != null) {
                    toast("Данные не обновились: " + failed);
                }
            });
        }, "data-check").start();
    }

    final class Bridge {
        @JavascriptInterface
        public String version() {
            return BuildInfo.versionName(MainActivity.this);
        }

        @JavascriptInterface
        public String clipboard() {
            AtomicReference<String> out = new AtomicReference<>("");
            CountDownLatch done = new CountDownLatch(1);
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(MainActivity.this);
                    out.set(text == null ? "" : text.toString());
                }
                done.countDown();
            });
            try {
                done.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return out.get();
        }

        @JavascriptInterface
        public String takePending() {
            String text = pendingImport;
            pendingImport = null;
            return text;
        }

        @JavascriptInterface
        public String importDone(boolean ok) {
            if (ok && returnToGame) {
                returnToGame = false;
                ui.post(MainActivity.this::backToGame);
            }
            return "ok";
        }

        @JavascriptInterface
        public String exportStats() {
            FreebieService service = FreebieService.instance;
            if (!serviceEnabled() || service == null) {
                return "disabled";
            }
            return service.exportStats(true) ? "started" : "busy";
        }

        @JavascriptInterface
        public String scanCards() {
            FreebieService service = FreebieService.instance;
            if (!serviceEnabled() || service == null) {
                return "disabled";
            }
            return service.scanCards() ? "started" : "busy";
        }

        @JavascriptInterface
        public String takeCards() {
            return FreebieService.takeCardsResult();
        }

        @JavascriptInterface
        public String freebieStatus() {
            return status(null);
        }

        @JavascriptInterface
        public String freebie(String action) {
            switch (action) {
                case "start":
                    return startCollecting();
                case "stop": {
                    FreebieService service = FreebieService.instance;
                    if (service != null) {
                        service.shutdown();
                    }
                    return status(null);
                }
                case "back.start": {
                    FreebieService service = FreebieService.instance;
                    if (!serviceEnabled() || service == null) {
                        return status("disabled");
                    }
                    if (!"ok".equals(Back.access())) {
                        Back.ask();
                        return status("access");
                    }
                    return status(service.startBack() ? null : "busy");
                }
                case "back.stop": {
                    FreebieService service = FreebieService.instance;
                    if (service != null) {
                        service.stopBack();
                    }
                    return status(null);
                }
                case "mode.main":
                case "mode.back": {
                    FreebieService service = FreebieService.instance;
                    if (service == null) {
                        return status("disabled");
                    }
                    service.mode(action.equals("mode.back"));
                    if (action.equals("mode.back") && !"ok".equals(Back.access())) {
                        Back.ask();
                    }
                    return status(null);
                }
                case "shizuku":
                    Back.ask();
                    return status(null);
                default:
                    return status("unknown");
            }
        }

        @JavascriptInterface
        public String saveFile(String name, String text) {
            ui.post(() -> {
                saveText = text;
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                save.addCategory(Intent.CATEGORY_OPENABLE);
                save.setType(name.endsWith(".txt") ? "text/plain" : "application/json");
                save.putExtra(Intent.EXTRA_TITLE, name);
                startActivityForResult(save, SAVE_FILE);
            });
            return "ok";
        }

        @JavascriptInterface
        public String checkUpdate() {
            ui.post(() -> {
                checkData(true);
                if (available != null) {
                    install();
                } else {
                    MainActivity.this.checkUpdate(true);
                }
            });
            return "ok";
        }

        @JavascriptInterface
        public String panel(String json) {
            FreebieService service = FreebieService.instance;
            if (service != null) {
                service.updatePanel(json);
            } else {
                getSharedPreferences("freebie", MODE_PRIVATE).edit().putString("panel", json).apply();
            }
            return "ok";
        }

        @JavascriptInterface
        public String takeUnpinned() {
            return FreebieService.takeUnpinned(getSharedPreferences("freebie", MODE_PRIVATE));
        }

        @JavascriptInterface
        public String journal() {
            return Journal.json(MainActivity.this);
        }

        @JavascriptInterface
        public String clearShots() {
            return String.valueOf(Journal.clearShots(MainActivity.this));
        }

        @JavascriptInterface
        public String accessibility() {
            ui.post(() -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            return "ok";
        }
    }
}
