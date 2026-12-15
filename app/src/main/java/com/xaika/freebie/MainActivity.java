package com.xaika.freebie;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView state;
    private TextView version;
    private Button update;
    private Release available;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(48, bars.top + 48, 48, bars.bottom + 48);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("Freebie Collector");
        title.setTextSize(24);
        root.addView(title);

        version = new TextView(this);
        version.setTextSize(13);
        version.setText("версия " + BuildInfo.versionName(this));
        root.addView(version);

        state = new TextView(this);
        state.setTextSize(16);
        state.setPadding(0, 32, 0, 32);
        root.addView(state);

        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        Button start = new Button(this);
        start.setText("▶  Старт");
        start.setTextSize(22);
        start.setTextColor(0xFFFFFFFF);
        start.setBackgroundColor(FreebieService.GREEN);
        start.setPadding(0, 36, 0, 36);
        start.setOnClickListener(v -> startCollecting());
        root.addView(start, wide);

        TextView help = new TextView(this);
        help.setTextSize(14);
        help.setPadding(0, 48, 0, 0);
        help.setText("«Старт» показывает панель поверх экрана, запускает сбор и открывает Obelisk Miner. "
                + "Раз в минуту приложение заходит в магазин и забирает Freebie Pack, если он готов.\n\n"
                + "На панели: ▶/■ — пауза и продолжение, ✕ — остановить и убрать панель (до следующего «Старт»). "
                + "Панель можно перетаскивать.\n\n"
                + "Экран должен оставаться включённым: держите телефон на зарядке с опцией «Не выключать экран».");
        root.addView(help);

        Button settings = new Button(this);
        settings.setText("Настройки специальных возможностей");
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(wide);
        gap.topMargin = 48;
        root.addView(settings, gap);

        update = new Button(this);
        update.setText("Проверить обновление");
        update.setOnClickListener(v -> onUpdateClick());
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(wide);
        gap2.topMargin = 24;
        root.addView(update, gap2);

        setContentView(root);
    }

    private boolean serviceEnabled() {
        String list = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return !TextUtils.isEmpty(list) && list.contains(getPackageName() + "/");
    }

    private void startCollecting() {
        FreebieService service = FreebieService.instance;
        if (!serviceEnabled() || service == null) {
            Toast.makeText(this, "Сначала включите службу «Freebie Collector»", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        service.launch();
        Intent game = getPackageManager().getLaunchIntentForPackage(Collector.GAME);
        if (game != null) {
            startActivity(game);
        } else {
            Toast.makeText(this, "Сбор запущен. Откройте Obelisk Miner.", Toast.LENGTH_LONG).show();
        }
        finishAndRemoveTask();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean on = serviceEnabled() && FreebieService.instance != null;
        state.setText(on ? "Служба включена ✓" : "Служба выключена — включите её в настройках (кнопка внизу)");
        checkUpdate(false);
    }

    private void onUpdateClick() {
        if (available == null) {
            checkUpdate(true);
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Разрешите установку из этого приложения и вернитесь назад", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        update.setEnabled(false);
        update.setText("Скачиваю " + available.name + "…");
        new Thread(() -> {
            String error = null;
            try {
                Updater.install(getApplicationContext());
            } catch (Exception e) {
                error = e.getMessage();
            }
            String result = error;
            ui.post(() -> {
                update.setEnabled(true);
                if (result != null) {
                    update.setText("Обновить до " + available.name);
                    Toast.makeText(this, "Не скачалось: " + result, Toast.LENGTH_LONG).show();
                } else {
                    update.setText("Установка " + available.name + "…");
                }
            });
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
                    update.setText("Обновить до " + found.name);
                    update.setVisibility(View.VISIBLE);
                } else if (manual) {
                    Toast.makeText(this, failed != null ? "Не удалось проверить: " + failed
                            : "Установлена последняя версия", Toast.LENGTH_SHORT).show();
                }
            });
        }, "update-check").start();
    }
}
