// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.adrigm.indigo.display.DisplayRouting;
import io.github.adrigm.indigo.display.GameSettings;
import io.github.adrigm.indigo.display.IndigoTheme;
import io.github.adrigm.indigo.recovery.SaveRecovery;

import java.io.File;
import java.util.List;

/** Indigo's own settings: screens, controller, saves, updates and the game copy. */
public final class SettingsActivity extends Activity {
    /** What to open once the game has been closed: {@link #SAVES} or {@link #REIMPORT}. */
    private static final String EXTRA_THEN = "io.github.adrigm.indigo.THEN";
    private static final String SAVES = "saves";
    private static final String REIMPORT = "reimport";
    private static final long CLOSE_TIMEOUT_MS = 5000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SaveRecovery saves;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        saves = new SaveRecovery(this, savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(IndigoTheme.BACKGROUND);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = IndigoTheme.dp(this, 24);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column);

        column.addView(IndigoTheme.text(this, "Ajustes", 26, IndigoTheme.TEXT, true));
        section(column, "Juego");
        row(column, "Pantallas", "Qué pantalla usa el juego y cuál el panel, desde el próximo arranque.",
                v -> DisplayRouting.showSettings(this));
        switchRow(column, "Botones del mando", new String[]{"A confirma · B vuelve", "B confirma · A vuelve"},
                GameSettings.SWAP_AB, false, false);
        switchRow(column, "Botón B en el mapa", new String[]{"Menú en la pantalla de abajo", "Menú original arriba"},
                GameSettings.B_OPENS_PANEL, true, true);
        switchRow(column, "Sonidos del panel", new String[]{"Con los sonidos del juego", "Sin sonido"},
                GameSettings.PANEL_SOUNDS, true, true);
        themeRow(column);
        section(column, "Datos");
        row(column, "Copias de partidas", "Exporta, importa o recupera tus partidas.",
                v -> whenGameClosed("Copias de partidas", SAVES));
        if ("io.github.adrigm.indigo".equals(getPackageName()))
            row(column, "Buscar actualizaciones", "Consulta las versiones publicadas del proyecto.",
                    v -> io.github.adrigm.indigo.update.ReleaseUpdates.show(this));
        row(column, "Volver a importar el juego", "Prepara otra vez tu copia de Añil. Las partidas se conservan.",
                v -> whenGameClosed("Volver a importar", REIMPORT));
        section(column, "Avanzado");
        row(column, "Biblioteca de mkxp-z", "El lanzador genérico del motor, con su gestor de archivos.",
                v -> startActivity(new Intent(this, com.hatkid.mkxpz.launcher.LauncherActivity.class)));

        File game = AnilGame.find(this);
        TextView about = IndigoTheme.text(this, version() + (game == null ? " · sin juego preparado" : ""),
                12, IndigoTheme.MUTED, false);
        about.setGravity(Gravity.CENTER);
        column.addView(about, params(28));
        TextView hint = IndigoTheme.text(this, "Con el juego cerrado, mantén pulsado el icono de la app para abrir Ajustes.",
                12, IndigoTheme.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        column.addView(hint, params(6));
        setContentView(scroll);

        String then = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_THEN);
        if (savedInstanceState == null && then != null) main.post(() -> open(then));
    }

    /** Runs {@code then} at once, or after offering to close the game when it is open. */
    private void whenGameClosed(String title, String then) {
        if (!SaveRecovery.gameRunning(this)) {
            open(then);
            return;
        }
        new AlertDialog.Builder(this).setTitle(title)
                .setMessage("Para esto hay que cerrar el juego. Lo que no hayas guardado se perderá.")
                .setPositiveButton("Cerrar el juego", (dialog, which) -> closeGame(then))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void open(String then) {
        if (SAVES.equals(then)) saves.show();
        else if (REIMPORT.equals(then))
            startActivity(new Intent(this, HomeActivity.class).putExtra(HomeActivity.EXTRA_SETUP, true));
    }

    /**
     * Ends the game's process, waits until the system no longer lists it, and
     * then reopens Ajustes in a task of its own, so going back does not bring
     * the closed game up again.
     */
    private void closeGame(String then) {
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        String game = getPackageName() + ":game";
        if (processes != null)
            for (ActivityManager.RunningAppProcessInfo process : processes)
                if (process.uid == Process.myUid() && game.equals(process.processName))
                    Process.killProcess(process.pid);
        long deadline = SystemClock.uptimeMillis() + CLOSE_TIMEOUT_MS;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                if (SaveRecovery.gameRunning(SettingsActivity.this)) {
                    if (SystemClock.uptimeMillis() < deadline) {
                        main.postDelayed(this, 200);
                    } else {
                        new AlertDialog.Builder(SettingsActivity.this).setTitle("Cerrar el juego")
                                .setMessage("No se pudo cerrar el juego. Ciérralo con Salir en su menú y vuelve a intentarlo.")
                                .setPositiveButton(android.R.string.ok, null).show();
                    }
                    return;
                }
                startActivity(new Intent(SettingsActivity.this, SettingsActivity.class)
                        .putExtra(EXTRA_THEN, then)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            }
        }, 200);
    }

    /**
     * A row for one on/off setting with two named choices; the first one means
     * {@code firstValue}. The row shows the current choice.
     */
    private void switchRow(LinearLayout column, String title, String[] choices, String key, boolean fallback,
            boolean firstValue) {
        TextView[] summary = new TextView[1];
        summary[0] = row(column, title, "", v -> choose(title, choices, key, fallback, firstValue, summary[0]));
        show(summary[0], choices, key, fallback, firstValue);
    }

    private void choose(String title, String[] choices, String key, boolean fallback, boolean firstValue,
            TextView summary) {
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(choices, chosen(key, fallback, firstValue), (dialog, choice) -> {
                    // commit, not apply: the game reads the file from its own process.
                    GameSettings.read(this).edit().putBoolean(key, (choice == 0) == firstValue).commit();
                    show(summary, choices, key, fallback, firstValue);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    /** "Tema del panel": the bottom panel's look, applied while the game runs. */
    private void themeRow(LinearLayout column) {
        String title = "Tema del panel";
        TextView[] summary = new TextView[1];
        summary[0] = row(column, title, "", v -> {
            String[] ids = GameSettings.panelThemeIds();
            String[] names = new String[ids.length];
            int current = 0;
            for (int i = 0; i < ids.length; i++) {
                names[i] = GameSettings.panelThemeName(ids[i]) + " · " + GameSettings.panelThemeDescription(ids[i]);
                if (ids[i].equals(GameSettings.panelTheme(this))) current = i;
            }
            new AlertDialog.Builder(this).setTitle(title)
                    .setSingleChoiceItems(names, current, (dialog, choice) -> {
                        // commit, not apply: the game reads the file from its own process.
                        GameSettings.read(this).edit().putString(GameSettings.PANEL_THEME, ids[choice]).commit();
                        showTheme(summary[0]);
                        dialog.dismiss();
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        showTheme(summary[0]);
    }

    private void showTheme(TextView summary) {
        String id = GameSettings.panelTheme(this);
        summary.setText(GameSettings.panelThemeName(id) + ": " + GameSettings.panelThemeDescription(id));
    }

    private int chosen(String key, boolean fallback, boolean firstValue) {
        return GameSettings.read(this).getBoolean(key, fallback) == firstValue ? 0 : 1;
    }

    private void show(TextView summary, String[] choices, String key, boolean fallback, boolean firstValue) {
        summary.setText(choices[chosen(key, fallback, firstValue)]);
    }

    private String version() {
        try {
            return "Indigo " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            return "Indigo";
        }
    }

    private void section(LinearLayout column, String title) {
        column.addView(IndigoTheme.text(this, title.toUpperCase(java.util.Locale.ROOT), 12, IndigoTheme.MUTED, true),
                params(24));
    }

    /** Returns the description, so a row can show a value that changes. */
    private TextView row(LinearLayout column, String title, String description, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        int pad = IndigoTheme.dp(this, 14);
        row.setPadding(pad, pad, pad, pad);
        row.setBackground(IndigoTheme.shape(this, IndigoTheme.SURFACE, IndigoTheme.BORDER, 1));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(listener);
        row.addView(IndigoTheme.text(this, title, 16, IndigoTheme.TEXT, true));
        TextView text = IndigoTheme.text(this, description, 13, IndigoTheme.MUTED, false);
        row.addView(text, params(4));
        column.addView(row, params(8));
        return text;
    }

    private LinearLayout.LayoutParams params(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = IndigoTheme.dp(this, topDp);
        return params;
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        saves.onSaveInstanceState(state);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        saves.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        saves.onDestroy();
        super.onDestroy();
    }
}
