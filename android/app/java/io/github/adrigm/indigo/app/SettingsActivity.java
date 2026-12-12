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
import io.github.adrigm.indigo.display.Lang;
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
        AnilGame.rememberEdition(this);
        saves = new SaveRecovery(this, savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(IndigoTheme.BACKGROUND);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = IndigoTheme.dp(this, 24);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column);

        column.addView(IndigoTheme.text(this, Lang.t("Ajustes", "Settings"), 26, IndigoTheme.TEXT, true));
        section(column, Lang.t("Juego", "Game"));
        row(column, Lang.t("Pantallas", "Screens"),
                Lang.t("Qué pantalla usa el juego y cuál el panel, desde el próximo arranque.",
                "Which screen the game uses and which the panel, from the next start."),
                v -> DisplayRouting.showSettings(this));
        languageRow(column);
        switchRow(column, Lang.t("Botones del mando", "Controller buttons"),
                new String[]{Lang.t("A confirma · B vuelve", "A confirms · B goes back"),
                Lang.t("B confirma · A vuelve", "B confirms · A goes back")}, GameSettings.SWAP_AB, false, false);
        switchRow(column, Lang.t("Mapa en la pantalla de arriba", "Map on the top screen"),
                new String[]{Lang.t("Panorámico: ocupa todo el ancho y se ve más mapa",
                "Wide: fills the whole width and shows more of the map"),
                Lang.t("4:3 original, con bandas a los lados", "Original 4:3, with bars on the sides")},
                GameSettings.WIDE_MAP, true, true);
        switchRow(column, Lang.t("Botón L1", "L1 button"),
                new String[]{Lang.t("Turbo del juego (×1, ×2, ×2,5)", "The game's turbo (×1, ×2, ×2.5)"),
                Lang.t("Pasa el mando a la pantalla de abajo", "Passes the controller to the bottom screen")},
                GameSettings.L1_TURBO, true, true);
        switchRow(column, Lang.t("Botón R1", "R1 button"),
                new String[]{Lang.t("Pasa el mando a la pantalla de abajo",
                "Passes the controller to the bottom screen"), Lang.t("R del juego", "The game's R")},
                GameSettings.SHOULDER_PANEL, true, true);
        switchRow(column, Lang.t("Botones L2 y R2", "L2 and R2 buttons"),
                new String[]{Lang.t("Correr mientras los mantienes", "Run while you hold them"),
                Lang.t("Sin uso", "Unused")}, GameSettings.TRIGGER_RUN, true, true);
        switchRow(column, Lang.t("Botón B en el mapa", "B button on the map"),
                new String[]{Lang.t("Menú en la pantalla de abajo", "Menu on the bottom screen"),
                Lang.t("Menú original arriba", "Original menu on top")}, GameSettings.B_OPENS_PANEL, true, true);
        switchRow(column, Lang.t("Mando en combate", "Controller in battle"),
                new String[]{Lang.t("En la pantalla de abajo", "On the bottom screen"),
                Lang.t("En la pantalla del juego", "On the game's screen")}, GameSettings.BATTLE_ON_PANEL, true, true);
        switchRow(column, Lang.t("Sonidos del panel", "Panel sounds"),
                new String[]{Lang.t("Con los sonidos del juego", "With the game's sounds"),
                Lang.t("Sin sonido", "No sound")}, GameSettings.PANEL_SOUNDS, true, true);
        section(column, Lang.t("Datos", "Data"));
        row(column, Lang.t("Copias de partidas", "Save backups"),
                Lang.t("Exporta, importa o recupera tus partidas.", "Export, import or restore your saves."),
                v -> whenGameClosed(Lang.t("Copias de partidas", "Save backups"), SAVES));
        if ("io.github.adrigm.indigo".equals(getPackageName()))
            row(column, Lang.t("Buscar actualizaciones", "Check for updates"),
                    Lang.t("Consulta las versiones publicadas del proyecto.", "See the project's published versions."),
                    v -> io.github.adrigm.indigo.update.ReleaseUpdates.show(this));
        row(column, Lang.t("Volver a importar el juego", "Import the game again"),
                Lang.t("Prepara otra vez tu copia del juego o cambia de edición. Las partidas se conservan.",
                "Prepares your copy of the game again or switches edition. Your saves are kept."),
                v -> whenGameClosed(Lang.t("Volver a importar", "Import again"), REIMPORT));
        section(column, Lang.t("Avanzado", "Advanced"));
        row(column, Lang.t("Biblioteca de mkxp-z", "mkxp-z library"),
                Lang.t("El lanzador genérico del motor, con su gestor de archivos.",
                "The engine's generic launcher, with its file manager."),
                v -> startActivity(new Intent(this, com.hatkid.mkxpz.launcher.LauncherActivity.class)));

        File game = AnilGame.find(this);
        TextView about = IndigoTheme.text(this,
                version() + (game == null ? Lang.t(" · sin juego preparado", " · no game prepared") : ""),
                12, IndigoTheme.MUTED, false);
        about.setGravity(Gravity.CENTER);
        column.addView(about, params(28));
        TextView hint = IndigoTheme.text(this,
                Lang.t("Con el juego cerrado, mantén pulsado el icono de la app para abrir Ajustes.",
                "With the game closed, press and hold the app icon to open Settings."), 12, IndigoTheme.MUTED, false);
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
                .setMessage(Lang.t("Para esto hay que cerrar el juego. Lo que no hayas guardado se perderá.",
                        "This needs the game closed. Anything you have not saved will be lost."))
                .setPositiveButton(Lang.t("Cerrar el juego", "Close the game"), (dialog, which) -> closeGame(then))
                .setNegativeButton(Lang.t("Cancelar", "Cancel"), null).show();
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
                        new AlertDialog.Builder(SettingsActivity.this).setTitle(Lang.t("Cerrar el juego",
                                "Close the game"))
                                .setMessage(Lang.t("No se pudo cerrar el juego. Ciérralo con Salir en su menú y vuelve a intentarlo.", "The game could not be closed. Close it with Exit in its menu and try again."))
                                .setPositiveButton(Lang.t("Aceptar", "OK"), null).show();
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
     * The app's language. Its name is in both languages, so it can be found
     * from either. A change rebuilds the screen; the bottom screen picks it up
     * on its own.
     */
    private void languageRow(LinearLayout column) {
        String[] codes = {Lang.AUTO, Lang.SPANISH, Lang.ENGLISH};
        String[] names = {Lang.t("Automático: el del juego", "Automatic: the game's"), "Español", "English"};
        int current = java.util.Arrays.asList(codes).indexOf(GameSettings.language(this));
        int chosen = current < 0 ? 0 : current;
        String title = "Idioma · Language";
        row(column, title, names[chosen], v -> new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(names, chosen, (dialog, choice) -> {
                    dialog.dismiss();
                    GameSettings.setLanguage(this, GameSettings.LANGUAGE, codes[choice]);
                    recreate();
                })
                .setNegativeButton(Lang.t("Cancelar", "Cancel"), null).show());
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
                .setNegativeButton(Lang.t("Cancelar", "Cancel"), null).show();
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
