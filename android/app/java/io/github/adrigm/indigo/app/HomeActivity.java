// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.adrigm.indigo.display.DisplayRouting;
import io.github.adrigm.indigo.display.GameSettings;
import io.github.adrigm.indigo.display.IndigoTheme;
import io.github.adrigm.indigo.display.Lang;
import io.github.adrigm.indigo.recovery.SaveRecovery;
import io.github.adrigm.indigo.setup.AnilBundles;
import io.github.adrigm.indigo.setup.AnilPreparation;

import java.io.File;
import java.util.Locale;

/**
 * The app's entry point. With a prepared copy of Añil it opens the game at
 * once; otherwise it walks the player through importing their own copy.
 */
public final class HomeActivity extends Activity {
    public static final String EXTRA_SETUP = "io.github.adrigm.indigo.SETUP";
    private static final String TAG = "IndigoHome";
    private static final int PICK_FOLDER = 0x6B01;
    private static final int PICK_ZIP = 0x6B02;
    private static final long REQUIRED_FREE_BYTES = 900L * 1024 * 1024;

    /** One preparation at a time for the whole process, surviving activity recreation. */
    private static volatile Thread sWorker;
    private static volatile boolean sCancel;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView detail;
    private ProgressBar progress;
    private Button folderButton;
    private Button zipButton;
    private Button playButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (sWorker == null) AnilGame.restoreInterruptedSwap(this);
        AnilGame.rememberEdition(this);
        AppShortcuts.publish(this);
        boolean setup = getIntent() != null && getIntent().getBooleanExtra(EXTRA_SETUP, false);
        File game = setup ? null : AnilGame.find(this);
        if (game != null && sWorker == null) {
            play(game);
            return;
        }
        buildWizard();
        if (sWorker != null) return;
        showIdle(setup && AnilGame.find(this) != null
                ? Lang.t("Elige otra copia de Añil para sustituir la actual. Tus partidas no se tocan.",
                        "Choose another copy of the game to replace the current one. Your saves are not touched.")
                : Lang.t("Para jugar necesitas tu propia copia de Pokémon Añil v4.14, o de Pokémon Indigo 4.0.2 EN-6 ",
                        "To play you need your own copy of Pokémon Indigo 4.0.2 EN-6, the English translation, ")
                  + Lang.t("en inglés. Elige su ZIP o su carpeta. ",
                          "or of Pokémon Añil v4.14 in Spanish. Choose its ZIP or its folder. ")
                  + Lang.t("La app copia lo necesario y prepara el juego; el original no se modifica.",
                          "The app copies what it needs and prepares the game; the original is left as it is."), sourceHint());
    }

    private static String sourceHint() {
        return Lang.t("Con el ZIP tarda menos de un minuto; con la carpeta, unos minutos.",
                "With the ZIP it takes under a minute; with the folder, a few minutes.");
    }

    private void play(File game) {
        if (SaveRecovery.gameRunning(this)) {
            launch(game, false);
            return;
        }
        if (status == null) {
            View blank = new View(this);
            blank.setBackgroundColor(IndigoTheme.BACKGROUND);
            setContentView(blank);
        }
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            AnilGame.refreshProfile(app, game);
            boolean ready = SaveRecovery.recoverBeforeLaunch(app);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ready) {
                    launch(game, true);
                    return;
                }
                if (status == null) buildWizard();
                showError(Lang.t("Hay una operación de partidas sin terminar. Abre Ajustes › Copias de partidas.",
                        "A save operation did not finish. Open Settings › Save backups."), "");
            });
        }, "IndigoSaveCheck").start();
    }

    /**
     * Opens the game. A fresh start clears the task first, so Ajustes or the
     * wizard do not stay behind it and Salir really leaves the app. A game
     * that is already running is only brought to the front.
     */
    private void launch(File game, boolean fresh) {
        Intent intent = AnilGame.launchIntent(this, game);
        if (fresh) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        DisplayRouting.launchGame(this, intent);
        finish();
    }

    // ---------------------------------------------------------------- UI

    private void buildWizard() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(IndigoTheme.BACKGROUND);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = IndigoTheme.dp(this, 28);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column, new ScrollView.LayoutParams(-1, -1));

        TextView title = IndigoTheme.text(this, AnilGame.title(), 30, IndigoTheme.TEXT, true);
        title.setGravity(Gravity.CENTER);
        column.addView(title, wide(0));
        TextView subtitle = IndigoTheme.text(this, Lang.t("Indigo · doble pantalla", "Indigo · dual screen"), 14,
                IndigoTheme.MUTED, false);
        subtitle.setGravity(Gravity.CENTER);
        column.addView(subtitle, wide(6));

        status = IndigoTheme.text(this, "", 16, IndigoTheme.TEXT, false);
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(IndigoTheme.dp(this, 3), 1f);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        column.addView(status, wide(28));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        column.addView(progress, wide(18));
        detail = IndigoTheme.text(this, "", 12, IndigoTheme.MUTED, false);
        detail.setGravity(Gravity.CENTER);
        column.addView(detail, wide(8));

        playButton = button(Lang.t("Jugar", "Play"), true, v -> {
            File game = AnilGame.find(this);
            if (game != null) play(game);
        });
        column.addView(playButton, wide(24));
        zipButton = button(Lang.t("Elegir el ZIP del juego", "Choose the game's ZIP"), true, v -> pick(PICK_ZIP));
        column.addView(zipButton, wide(24));
        folderButton = button(Lang.t("Elegir la carpeta del juego", "Choose the game's folder"), false,
                v -> pick(PICK_FOLDER));
        column.addView(folderButton, wide(10));
        column.addView(button(Lang.t("Ajustes", "Settings"), false,
                v -> startActivity(new Intent(this, SettingsActivity.class))), wide(28));
        setContentView(scroll);
        if (sWorker != null) showWorking(Lang.t("Preparando el juego…", "Preparing the game…"));
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTextColor(primary ? IndigoTheme.BACKGROUND : IndigoTheme.TEXT);
        button.setBackground(IndigoTheme.shape(this, primary ? IndigoTheme.TEAL : IndigoTheme.SURFACE,
                primary ? IndigoTheme.TEAL : IndigoTheme.BORDER, 1));
        button.setMinHeight(IndigoTheme.dp(this, 52));
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = IndigoTheme.dp(this, topDp);
        return params;
    }

    private void showIdle(String message, String note) {
        status.setText(message);
        status.setTextColor(IndigoTheme.TEXT);
        detail.setText(note);
        progress.setVisibility(View.GONE);
        folderButton.setVisibility(View.VISIBLE);
        zipButton.setVisibility(View.VISIBLE);
        playButton.setVisibility(AnilGame.find(this) != null ? View.VISIBLE : View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showWorking(String message) {
        status.setText(message);
        status.setTextColor(IndigoTheme.TEXT);
        detail.setText("");
        progress.setVisibility(View.VISIBLE);
        folderButton.setVisibility(View.GONE);
        zipButton.setVisibility(View.GONE);
        playButton.setVisibility(View.GONE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void showError(String message, String note) {
        showIdle(message, note);
        status.setTextColor(IndigoTheme.RED);
    }

    // ----------------------------------------------------------- import

    private void pick(int request) {
        Intent intent;
        if (request == PICK_FOLDER) {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/zip", "application/x-zip-compressed", "application/octet-stream"});
        }
        try {
            startActivityForResult(intent, request);
        } catch (android.content.ActivityNotFoundException error) {
            showError(Lang.t("Este dispositivo no tiene selector de archivos.", "This device has no file picker."), "");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode != PICK_FOLDER && requestCode != PICK_ZIP) || resultCode != RESULT_OK
                || data == null || data.getData() == null)
            return;
        Uri uri = data.getData();
        AnilPreparation.Source source = requestCode == PICK_FOLDER
                ? new SafTreeSource(getContentResolver(), uri)
                : AnilPreparation.zip(() -> {
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new java.io.IOException(Lang.t("No se puede abrir el ZIP.",
                            "Cannot open the ZIP."));
                    return in;
                });
        start(source);
    }

    private void start(AnilPreparation.Source source) {
        if (sWorker != null) return;
        File destination = AnilGame.preparedFolder(this);
        File games = destination.getParentFile();
        if (games.getUsableSpace() < REQUIRED_FREE_BYTES) {
            showError(String.format(Locale.ROOT,
                    Lang.t("Necesitas al menos %d MB libres para preparar el juego.",
                    "You need at least %d MB free to prepare the game."), REQUIRED_FREE_BYTES / (1024 * 1024)), "");
            return;
        }
        showWorking(Lang.t("Preparando el juego. Puede tardar unos minutos…",
                "Preparing the game. It can take a few minutes…"));
        android.content.Context app = getApplicationContext();
        sCancel = false;
        Thread worker = new Thread(() -> {
            String error = null;
            String note = "";
            AnilPreparation.Summary summary = null;
            try {
                AnilPreparation preparation = new AnilPreparation(AnilGame.editions(app), AnilGame.profile(app));
                // Hidden names, so a copy left by an interrupted re-import is never adopted.
                File fresh = new File(games, "." + destination.getName() + "-new");
                File previous = AnilGame.previousFolder(app);
                AnilGame.restoreInterruptedSwap(app);
                removeLeftover(fresh);
                removeLeftover(previous);
                File target = destination.exists() ? fresh : destination;
                summary = preparation.prepare(source, target, (bytes, files, path) -> {
                    main.post(() -> {
                        if (detail != null)
                            detail.setText(String.format(Locale.ROOT, Lang.t("%d archivos · %d MB", "%d files · %d MB"),
                                    files, bytes / (1024 * 1024)));
                    });
                    return !sCancel;
                });
                if (target == fresh) swap(fresh, destination, previous);
            } catch (AnilBundles.PreparationException failure) {
                // The message already says what to do; the cause, if any, is for the log.
                error = failure.getMessage();
                if (failure.getCause() != null) Log.w(TAG, "Preparation refused", failure);
            } catch (java.io.IOException | RuntimeException failure) {
                Log.w(TAG, "Preparation failed", failure);
                error = Lang.t("No se pudo preparar el juego. Comprueba el espacio libre y vuelve a intentarlo.",
                        "The game could not be prepared. Check the free space and try again.");
                note = Lang.t("Detalle: ", "Detail: ") + failure.getMessage();
            } finally {
                sWorker = null;
            }
            String finalError = error;
            String finalNote = note;
            AnilPreparation.Summary finalSummary = summary;
            main.post(() -> finished(finalError, finalNote, finalSummary));
        }, "IndigoPreparation");
        sWorker = worker;
        worker.start();
    }

    /**
     * Puts the freshly prepared copy in place of the current one. If the second
     * rename fails, the current copy goes back, so the player always keeps a
     * copy that starts.
     */
    private static void swap(File fresh, File destination, File previous) throws java.io.IOException {
        if (!destination.renameTo(previous))
            throw new java.io.IOException(Lang.t("No se pudo apartar la copia anterior.",
                    "The previous copy could not be moved aside."));
        if (!fresh.renameTo(destination)) {
            boolean restored = previous.renameTo(destination);
            throw new java.io.IOException(restored
                    ? Lang.t("No se pudo colocar la copia nueva; se conserva la anterior.",
                            "The new copy could not be put in place; the previous one is kept.")
                    : Lang.t("No se pudo colocar la copia nueva.", "The new copy could not be put in place."));
        }
        AnilPreparation.deleteTree(previous);
        if (previous.exists()) Log.w(TAG, "The previous copy could not be removed; it is removed next time");
    }

    private static void removeLeftover(File folder) throws java.io.IOException {
        if (!folder.exists()) return;
        AnilPreparation.deleteTree(folder);
        if (folder.exists()) throw new java.io.IOException(Lang.t("No se pudo borrar ",
                "Could not delete ") + folder.getName());
    }

    private void finished(String error, String note, AnilPreparation.Summary summary) {
        if (isFinishing() || isDestroyed()) return;
        if (error != null) {
            showError(error, note);
            return;
        }
        // The new copy may be the other edition: the game language seen so far no longer counts.
        GameSettings.setLanguage(this, GameSettings.GAME_LANGUAGE, "");
        if (AnilGame.rememberEdition(this)) buildWizard();
        showIdle(Lang.t("Juego preparado. ¡Listo para jugar!", "Game prepared. Ready to play!"),
                summary == null ? "" : String.format(Locale.ROOT, Lang.t("%d archivos · %d MB", "%d files · %d MB"),
                        summary.files, summary.bytes / (1024 * 1024)));
    }
}
