// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.hatkid.mkxpz.Prefs;

import io.github.adrigm.indigo.display.DisplayRouting;
import io.github.adrigm.indigo.display.IndigoTheme;
import io.github.adrigm.indigo.recovery.SaveRecovery;

import java.io.File;

/** Indigo's own settings: screens, controller, saves, updates and the game copy. */
public final class SettingsActivity extends Activity {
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
        row(column, "Botones del mando", "Intercambia A y B si tu mando los tiene al revés.", v -> controller());
        section(column, "Datos");
        row(column, "Copias de partidas", "Exporta, importa o recupera tus partidas. Cierra el juego antes.",
                v -> saves.show());
        if ("io.github.adrigm.indigo".equals(getPackageName()))
            row(column, "Buscar actualizaciones", "Consulta las versiones publicadas del proyecto.",
                    v -> io.github.adrigm.indigo.update.ReleaseUpdates.show(this));
        row(column, "Volver a importar el juego", "Prepara otra vez tu copia de Añil. Las partidas se conservan.",
                v -> reimport());
        section(column, "Avanzado");
        row(column, "Biblioteca de mkxp-z", "El lanzador genérico del motor, con su gestor de archivos.",
                v -> startActivity(new Intent(this, com.hatkid.mkxpz.launcher.LauncherActivity.class)));

        File game = AnilGame.find(this);
        TextView about = IndigoTheme.text(this, version() + (game == null ? " · sin juego preparado" : ""),
                12, IndigoTheme.MUTED, false);
        about.setGravity(Gravity.CENTER);
        column.addView(about, params(28));
        setContentView(scroll);
    }

    private void controller() {
        boolean swapped = Prefs.get(this).getBoolean("indigo_swap_ab", false);
        new AlertDialog.Builder(this).setTitle("Botones del mando")
                .setSingleChoiceItems(new String[]{"A confirma · B vuelve", "B confirma · A vuelve"}, swapped ? 1 : 0,
                        (dialog, choice) -> {
                            Prefs.get(this).edit().putBoolean("indigo_swap_ab", choice == 1).apply();
                            dialog.dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void reimport() {
        if (SaveRecovery.gameRunning(this)) {
            new AlertDialog.Builder(this).setTitle("Volver a importar")
                    .setMessage("Cierra el juego antes de volver a importarlo.")
                    .setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        startActivity(new Intent(this, HomeActivity.class).putExtra(HomeActivity.EXTRA_SETUP, true));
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

    private void row(LinearLayout column, String title, String description, View.OnClickListener listener) {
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
