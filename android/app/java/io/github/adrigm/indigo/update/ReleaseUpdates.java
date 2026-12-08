// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.update;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/** Entry point from Ajustes. Every network operation follows a user action. */
public final class ReleaseUpdates {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final String PREFERENCES = "indigo_release_updates";
    private static final String INCLUDE_PREVIEW = "include_preview";
    private static final long CLOSE_TIMEOUT_MS = 5000;

    public static void show(Activity activity) {
        SharedPreferences preferences = activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        CheckBox preview = new CheckBox(activity);
        preview.setText("Incluir versiones preliminares");
        preview.setChecked(preferences.getBoolean(INCLUDE_PREVIEW, false));
        FrameLayout options = new FrameLayout(activity);
        int inset = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        options.setPadding(inset, 0, inset, 0);
        options.addView(preview);
        new AlertDialog.Builder(activity)
                .setTitle("Actualizaciones de Indigo")
                .setView(options)
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Releases", (dialog, which) -> openBrowser(activity, ReleaseCatalog.RELEASES))
                .setPositiveButton("Buscar", (dialog, which) -> {
                    boolean includePreview = preview.isChecked();
                    preferences.edit().putBoolean(INCLUDE_PREVIEW, includePreview).apply();
                    check(activity, includePreview);
                })
                .show();
    }

    private static void check(Activity activity, boolean includePreview) {
        run(activity, "Buscando actualizaciones…", () -> {
            ReleaseCatalog.Installed installed = UpdateApk.installed(activity);
            UpdateApk.prune(activity, installed.versionCode);
            return ReleaseCatalog.check(installed, includePreview);
        }, candidate -> {
            if (candidate == null) {
                new AlertDialog.Builder(activity)
                        .setTitle("Actualizaciones de Indigo")
                        .setMessage("No hay una versión compatible más reciente en este canal.")
                        .setPositiveButton("Aceptar", null)
                        .show();
                return;
            }
            offer(activity, candidate);
        });
    }

    private static void offer(Activity activity, ReleaseCatalog.Candidate candidate) {
        String size = String.format(Locale.getDefault(), "%.1f MB", candidate.size / 1000000.0);
        String summary = "Indigo " + candidate.versionName + " · " + size;
        if (!candidate.notes.isEmpty()) summary += "\n\n" + candidate.notes;
        new AlertDialog.Builder(activity)
                .setTitle("Actualización disponible")
                .setMessage(summary)
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Ver release", (dialog, which) -> openBrowser(activity, candidate.releaseUrl))
                .setPositiveButton("Descargar", (dialog, which) -> run(activity, "Descargando y verificando la APK…",
                        () -> UpdateApk.download(activity, UpdateApk.installed(activity), candidate),
                        apk -> ready(activity, candidate, apk)))
                .show();
    }

    private static void ready(Activity activity, ReleaseCatalog.Candidate candidate, File apk) {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("APK verificada")
                .setMessage("Guarda tu partida y cierra el juego antes de instalar Indigo " + candidate.versionName + ".")
                .setNegativeButton("Ahora no", null)
                .setNeutralButton("Ver release", (window, which) -> openBrowser(activity, candidate.releaseUrl))
                .setPositiveButton("Instalar", null)
                .show();
        boolean[] closeOffered = {false};
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!gameRunning(activity)) {
                install(activity, dialog, candidate, apk);
            } else if (!closeOffered[0]) {
                // Ajustes is usually opened over the game, and on launchers without
                // shortcuts there is no other way back to it once the game is closed.
                closeOffered[0] = true;
                dialog.setMessage("El juego sigue abierto. Para instalar hay que cerrarlo y se perderá lo que no hayas guardado.");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("Cerrar e instalar");
            } else {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                closeGame(activity, closed -> {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    if (closed) install(activity, dialog, candidate, apk);
                    else dialog.setMessage("No se pudo cerrar el juego. Ciérralo con Salir en su menú y vuelve a intentarlo.");
                });
            }
        });
    }

    private static void install(Activity activity, AlertDialog dialog, ReleaseCatalog.Candidate candidate, File apk) {
        if (!apk.isFile()) {
            dialog.dismiss();
            offer(activity, candidate);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(settings);
                dialog.setMessage("Permite instalar desde Indigo en Ajustes. Al volver, pulsa Instalar.");
                return;
            }
            Uri uri = UpdateApkProvider.uri(activity, apk);
            Intent install = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, UpdateApkProvider.APK_TYPE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            install.setClipData(ClipData.newRawUri("Indigo", uri));
            activity.startActivity(install);
            dialog.dismiss();
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            dialog.setMessage("Android no pudo abrir el instalador. Puedes abrir la release para instalarla manualmente.");
        }
    }

    /**
     * Ends the game's process, as Ajustes does before Copias de partidas, and
     * reports once the system no longer lists it.
     */
    private static void closeGame(Activity activity, Closed done) {
        ActivityManager manager = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        String game = activity.getPackageName() + ":game";
        if (processes != null)
            for (ActivityManager.RunningAppProcessInfo process : processes)
                if (process.uid == Process.myUid() && game.equals(process.processName))
                    Process.killProcess(process.pid);
        Handler main = new Handler(Looper.getMainLooper());
        long deadline = SystemClock.uptimeMillis() + CLOSE_TIMEOUT_MS;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!gameRunning(activity)) done.closed(true);
                else if (SystemClock.uptimeMillis() < deadline) main.postDelayed(this, 200);
                else done.closed(false);
            }
        }, 200);
    }

    private interface Closed {
        void closed(boolean closed);
    }

    private static boolean gameRunning(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes == null) return true;
        String gameProcess = context.getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (gameProcess.equals(process.processName)) return true;
        }
        return false;
    }

    private static void openBrowser(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(activity, "Android no encontró un navegador para abrir GitHub.", Toast.LENGTH_SHORT).show();
        }
    }

    private interface Result<T> {
        void show(T result);
    }

    private static <T> void run(Activity activity, String title, Callable<T> work, Result<T> onSuccess) {
        AtomicBoolean cancelled = new AtomicBoolean();
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setNegativeButton("Cancelar", null)
                .show();
        Future<?> future = IO.submit(() -> {
            try {
                T result = work.call();
                activity.runOnUiThread(() -> {
                    if (cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                    progress.dismiss();
                    onSuccess.show(result);
                });
            } catch (Exception failure) {
                activity.runOnUiThread(() -> {
                    if (cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                    progress.dismiss();
                    showError(activity, failure);
                });
            }
        });
        Runnable cancel = () -> {
            cancelled.set(true);
            future.cancel(true);
            progress.dismiss();
        };
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> cancel.run());
        progress.setOnCancelListener(dialog -> cancel.run());
    }

    private static void showError(Activity activity, Exception failure) {
        String message = failure.getLocalizedMessage();
        if (message == null || message.length() > 200) message = "Revisa la conexión y vuelve a intentarlo.";
        new AlertDialog.Builder(activity)
                .setTitle("No se pudo completar la actualización")
                .setMessage(message)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Releases", (dialog, which) -> openBrowser(activity, ReleaseCatalog.RELEASES))
                .show();
    }

    private ReleaseUpdates() {}
}
