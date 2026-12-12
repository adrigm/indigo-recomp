// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.recovery;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.widget.Toast;

import io.github.adrigm.indigo.display.GameSettings;
import io.github.adrigm.indigo.display.Lang;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Launcher-only SAF access to the prepared Añil profile, including nondebuggable releases.
 *
 * Wire onActivityResult/onSaveInstanceState/onDestroy to the matching methods below.
 * Check isBusy() in EVERY launcher entry point that starts the game. Construction
 * checks the durable journal before allowing any launch. No storage permission is needed.
 */
public final class SaveRecovery {
    /** The Spanish edition's save folder; {@link #profile} gives the one in use. */
    public static final String PROFILE = SaveArchive.PROFILE;
    public static final int REQUEST_EXPORT = 0x6A10;
    public static final int REQUEST_IMPORT = 0x6A11;
    private static final String STATE_REQUEST = "indigo.saveRecovery.request";
    private static final String STATE_DEFERRED_URI = "indigo.saveRecovery.deferredUri";
    private static final String STATE_DEFERRED_RESULT = "indigo.saveRecovery.deferredResult";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final AtomicInteger WORKERS = new AtomicInteger();
    private final Activity activity;
    private SaveStore store;
    private int pendingRequest;
    private Uri deferredUri;
    private int deferredResult;
    private boolean destroyed, initialized, blocked;
    private AlertDialog progress, confirmation;
    private SaveStore.ImportPlan pendingPlan;

    private interface Task<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T value); }

    public SaveRecovery(Activity activity, Bundle savedInstanceState) {
        String host = activity.getClass().getName();
        if (!"com.hatkid.mkxpz.launcher.LauncherActivity".equals(host)
                && !"io.github.adrigm.indigo.app.SettingsActivity".equals(host)) {
            throw new IllegalArgumentException("SaveRecovery is only available from the launcher or settings");
        }
        this.activity = activity;
        // The launcher can be the first screen of a restored process.
        GameSettings.refreshLanguage(activity);
        if (savedInstanceState != null) {
            int restored = savedInstanceState.getInt(STATE_REQUEST, 0);
            if (restored == REQUEST_EXPORT || restored == REQUEST_IMPORT) pendingRequest = restored;
            String uri = savedInstanceState.getString(STATE_DEFERRED_URI);
            if (pendingRequest != 0 && uri != null) {
                deferredUri = Uri.parse(uri);
                deferredResult = savedInstanceState.getInt(STATE_DEFERRED_RESULT, Activity.RESULT_CANCELED);
            }
        }
        // A recreated launcher queues its check after any operation from its old instance.
        WORKERS.incrementAndGet();
        IO.execute(() -> {
            Exception failure = null;
            try {
                store = new SaveStore(activity.getFilesDir(), profile(activity), this::requireGameStopped,
                        SaveRecovery::syncDirectory);
                store.recover();
            } catch (Exception e) { failure = e; }
            Exception outcome = failure;
            activity.runOnUiThread(() -> {
                initialized = true;
                blocked = outcome != null;
                WORKERS.decrementAndGet();
                if (!destroyed && outcome != null) {
                    pendingRequest = 0; deferredUri = null;
                    error(outcome);
                } else drainDeferredResult();
            });
        });
    }

    /** Also true while an unresolved recovery journal prevents a safe launch. */
    public boolean isBusy() {
        return !initialized || blocked || WORKERS.get() > 0 || pendingRequest != 0 || pendingPlan != null;
    }

    public void show() {
        if (!initialized || WORKERS.get() != 0 || pendingRequest != 0 || pendingPlan != null) {
            toast(Lang.t("Espera a que termine la operación de partidas.",
                    "Wait for the save operation to finish.")); return;
        }
        if (store == null) { notice(Lang.t("No se puede acceder a la carpeta privada de partidas. No se ha borrado ningún archivo.", "Cannot reach the private saves folder. No file has been deleted.")); return; }
        if (blocked || store.recoveryRequired()) {
            run(Lang.t("Recuperando partidas…", "Recovering saves…"), () -> { store.recover(); return null; },
                    ignored -> { blocked = false; show(); });
            return;
        }
        try { requireGameStopped(); } catch (IOException e) { error(e); return; }
        new AlertDialog.Builder(activity)
            .setTitle(Lang.t("Copias de partidas", "Save backups"))
            .setItems(new String[]{Lang.t("Exportar partidas", "Export saves"),
                    Lang.t("Importar copia", "Import a backup"),
                    Lang.t("Recuperar copia anterior", "Restore an earlier backup")}, (dialog, choice) -> {
                if (choice == 0) pickExport();
                else if (choice == 1) pickImport();
                else chooseBackup();
            })
            .setNegativeButton(Lang.t("Cerrar", "Close"), null).show();
    }

    public void onSaveInstanceState(Bundle state) {
        state.putInt(STATE_REQUEST, pendingRequest);
        if (deferredUri != null) {
            state.putString(STATE_DEFERRED_URI, deferredUri.toString());
            state.putInt(STATE_DEFERRED_RESULT, deferredResult);
        }
    }

    public void onDestroy() {
        destroyed = true;
        if (progress != null) progress.dismiss();
        if (confirmation != null) confirmation.dismiss();
        SaveStore.ImportPlan abandoned = pendingPlan;
        pendingPlan = null;
        if (abandoned != null) discard(abandoned);
        // Never interrupt a rename transaction when an Activity is recreated.
    }

    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_EXPORT && requestCode != REQUEST_IMPORT) return false;
        boolean expected = pendingRequest == requestCode;
        if (expected && (!initialized || WORKERS.get() > 0) && data != null && data.getData() != null) {
            // SAF may return before the recreated launcher's asynchronous journal check.
            deferredUri = data.getData(); deferredResult = resultCode;
            drainDeferredResult();
            return true;
        }
        pendingRequest = 0;
        if (!expected || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        if (blocked || store == null) { notice(Lang.t("Primero debe completarse la recuperación pendiente de partidas.",
                "The pending save recovery has to finish first.")); return true; }
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { notice(Lang.t("Selecciona un documento con el selector de archivos de Android.", "Choose a document with Android's file picker.")); return true; }
        if (requestCode == REQUEST_EXPORT) {
            ProviderInfo provider = activity.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
            if (provider != null && provider.applicationInfo != null && provider.applicationInfo.uid == Process.myUid()) {
                notice(Lang.t("Guarda el ZIP fuera del almacenamiento interno de Indigo, por ejemplo en Descargas. Así podrás recuperarlo aunque desinstales la app.", "Save the ZIP outside Indigo's own storage, in Downloads for example. That way you keep it even if you uninstall the app."));
                return true;
            }
            run(Lang.t("Exportando partidas…", "Exporting saves…"), () -> { export(uri); return null; },
                    ignored -> notice(Lang.t("Copia exportada. Conserva este ZIP fuera de la app antes de desinstalarla.", "Backup exported. Keep this ZIP outside the app before you uninstall it.")));
        } else {
            run(Lang.t("Comprobando copia…", "Checking the backup…"), () -> {
                try (InputStream input = activity.getContentResolver().openInputStream(uri)) {
                    if (input == null) throw SaveArchive.problem(Lang.t("No se puede abrir el documento seleccionado.",
                            "Cannot open the chosen document."));
                    return store.prepare(input);
                }
            }, this::confirmImport);
        }
        return true;
    }

    private void drainDeferredResult() {
        if (destroyed || deferredUri == null || !initialized) return;
        if (WORKERS.get() > 0) {
            activity.getWindow().getDecorView().postDelayed(this::drainDeferredResult, 100);
            return;
        }
        Uri uri = deferredUri; deferredUri = null;
        onActivityResult(pendingRequest, deferredResult, new Intent().setData(uri));
    }

    private void pickExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_TITLE, profile(activity) + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".zip");
        pick(intent, REQUEST_EXPORT);
    }

    private void pickImport() {
        new AlertDialog.Builder(activity).setTitle(Lang.t("Importar copia", "Import a backup"))
            .setMessage(Lang.t("Selecciona un ZIP exportado por Indigo o por la herramienta de partidas del PC. Se comprobará antes de importar. El juego debe estar cerrado.", "Choose a ZIP exported by Indigo or by the PC saves tool. It is checked before importing. The game must be closed."))
            .setNegativeButton(Lang.t("Cancelar", "Cancel"), null)
            .setPositiveButton(Lang.t("Elegir ZIP", "Choose ZIP"),
                    (dialog, which) -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_IMPORT)).show();
    }

    private void pick(Intent intent, int request) {
        try {
            requireGameStopped(); pendingRequest = request;
            activity.startActivityForResult(intent, request);
        } catch (Exception failure) { pendingRequest = 0; error(failure); }
    }

    private void chooseBackup() {
        run(Lang.t("Buscando copias anteriores…", "Looking for earlier backups…"), () -> store.backups(), backups -> {
            if (backups.isEmpty()) { notice(Lang.t("Las copias anteriores se crean al importar partidas. Todavía no hay ninguna.", "Earlier backups are made when you import saves. There are none yet.")); return; }
            String[] labels = new String[backups.size()];
            SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());
            for (int i = 0; i < backups.size(); i++) labels[i] = date.format(new Date(backups.get(i).getParentFile().lastModified())) + " · " + (i + 1);
            new AlertDialog.Builder(activity).setTitle(Lang.t("Recuperar copia anterior", "Restore an earlier backup"))
                .setItems(labels,
                        (dialog, which) -> run(Lang.t("Comprobando copia anterior…", "Checking the earlier backup…"),
                        () -> store.prepareBackup(backups.get(which)), this::confirmImport))
                .setNegativeButton(Lang.t("Cancelar", "Cancel"), null).show();
        });
    }

    private void confirmImport(SaveStore.ImportPlan plan) {
        pendingPlan = plan;
        String message = plan.slots.size() + Lang.t(" archivo(s) de partida comprobado(s).\n\n",
                " save file(s) checked.\n\n")
            + (plan.conflicts == 0 ? Lang.t("Se añadirán los slots de la copia.",
                    "The backup's slots will be added.") : plan.conflicts + Lang.t(" slot(s) coinciden con partidas actuales y usarán la versión importada.", " slot(s) match current saves and will take the imported version."))
            + Lang.t("\n\nLas partidas actuales se conservarán en una copia privada recuperable desde este menú. Los demás slots se mantienen.", "\n\nThe current saves are kept in a private backup you can restore from this menu. The other slots stay as they are.")
            + Lang.t("\n\nLa validación de formato y hashes no garantiza que el juego pueda cargar una partida.",
                    "\n\nChecking the format and hashes does not guarantee that the game can load a save.");
        confirmation = new AlertDialog.Builder(activity).setTitle(Lang.t("¿Importar estas partidas?",
                "Import these saves?")).setMessage(message)
            .setCancelable(false)
            .setNegativeButton(Lang.t("Cancelar", "Cancel"), (dialog, which) -> { pendingPlan = null; discard(plan); })
            .setPositiveButton(Lang.t("Importar", "Import"), (dialog, which) -> {
                pendingPlan = null;
                run(Lang.t("Importando partidas…", "Importing saves…"), () -> { store.commit(plan); return null; },
                        ignored -> notice(Lang.t("Partidas importadas. Si había partidas anteriores, se conservan en «Recuperar copia anterior».", "Saves imported. Any earlier saves are kept in “Restore an earlier backup”.")));
            }).create();
        confirmation.show();
    }

    private void export(Uri uri) throws Exception {
        File parent = activity.getCacheDir().getCanonicalFile();
        File directory = new File(parent, "save-export-" + UUID.randomUUID());
        if (!directory.mkdir()) throw SaveArchive.problem(Lang.t("No se puede preparar la copia temporal.",
                "Cannot prepare the temporary copy."));
        File archive = new File(directory, "backup.zip");
        try {
            store.exportZip(archive);
            requireGameStopped();
            try (InputStream input = new FileInputStream(archive); OutputStream output = activity.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw SaveArchive.problem(Lang.t("No se puede escribir en el documento elegido.",
                        "Cannot write to the chosen document."));
                byte[] buffer = new byte[65536]; int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.flush();
            }
        } finally {
            // Only our cache ZIP, never the native saves or a retained original/ backup.
            if (archive.exists()) archive.delete();
            directory.delete();
        }
    }

    private void discard(SaveStore.ImportPlan plan) {
        WORKERS.incrementAndGet();
        IO.execute(() -> {
            try { store.discard(plan); } catch (IOException ignored) { /* Only disposable staging is retained. */ }
            finally { WORKERS.decrementAndGet(); }
        });
    }

    private <T> void run(String message, Task<T> task, Result<T> result) {
        if (!WORKERS.compareAndSet(0,
                1)) { toast(Lang.t("Ya hay una operación de partidas en curso.",
                "A save operation is already running.")); return; }
        progress = new AlertDialog.Builder(activity).setTitle(Lang.t("Copias de partidas",
                "Save backups")).setMessage(message).setCancelable(false).create();
        progress.show();
        IO.execute(() -> {
            T value = null; Exception failure = null;
            try { value = task.run(); } catch (Exception e) { failure = e; }
            T outcome = value; Exception problem = failure;
            activity.runOnUiThread(() -> {
                WORKERS.decrementAndGet();
                blocked = store != null && store.recoveryRequired();
                if (destroyed) { if (outcome instanceof SaveStore.ImportPlan) discard((SaveStore.ImportPlan) outcome); return; }
                if (progress != null) { progress.dismiss(); progress = null; }
                if (problem != null) error(problem); else result.accept(outcome);
            });
        });
    }

    /**
     * Completes or rolls back an interrupted save import before the game opens,
     * as the launcher did on start. Runs on the caller's thread; returns false
     * when the saves need attention from Copias de partidas.
     */
    public static boolean recoverBeforeLaunch(Context context) {
        try {
            new SaveStore(context.getFilesDir(), profile(context), () -> requireGameStopped(context),
                    SaveRecovery::syncDirectory).recover();
            return true;
        } catch (Exception failure) {
            android.util.Log.w("IndigoSaves", "Save recovery before launch failed", failure);
            return false;
        }
    }

    /** The save folder of the edition the prepared copy holds: each edition keeps its own saves. */
    public static String profile(Context context) {
        return io.github.adrigm.indigo.app.AnilGame.saveFolder(context);
    }

    /** True while the game process is running. */
    public static boolean gameRunning(Context context) {
        try {
            requireGameStopped(context);
            return false;
        } catch (IOException running) {
            return true;
        }
    }

    private void requireGameStopped() throws IOException {
        requireGameStopped(activity);
    }

    private static void requireGameStopped(Context activity) throws IOException {
        ActivityManager manager = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes == null) throw SaveArchive.problem(Lang.t("No se puede comprobar que el juego esté cerrado. Inténtalo de nuevo desde el lanzador.", "Cannot check that the game is closed. Try again from the launcher."));
        String game = activity.getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (process.uid == Process.myUid() && game.equals(process.processName)) throw SaveArchive.problem(Lang.t("Cierra el juego antes de gestionar sus partidas.", "Close the game before managing its saves."));
        }
    }

    private static void syncDirectory(File directory) throws IOException {
        FileDescriptor descriptor = null;
        try {
            // O_DIRECTORY is not exposed by every public Android SDK; a read-only
            // descriptor to the already validated directory supports fsync on Android.
            descriptor = Os.open(directory.getPath(), OsConstants.O_RDONLY, 0);
            Os.fsync(descriptor);
        } catch (ErrnoException e) { throw new IOException(Lang.t("No se ha podido sincronizar la transacción privada.",
                "Could not sync the private transaction."), e); }
        finally { if (descriptor != null) try { Os.close(descriptor); } catch (ErrnoException ignored) {} }
    }

    private void error(Exception failure) {
        notice(failure instanceof SaveArchive.Problem ? failure.getMessage()
            : Lang.t("No se ha completado la operación de partidas. No se han borrado tus partidas anteriores. Comprueba el documento y el espacio disponible.", "The save operation did not finish. Your earlier saves have not been deleted. Check the document and the free space."));
    }
    private void notice(String message) {
        if (!destroyed) new AlertDialog.Builder(activity).setTitle(Lang.t("Copias de partidas",
                "Save backups")).setMessage(message).setPositiveButton(Lang.t("Aceptar", "OK"), null).show();
    }
    private void toast(String message) { if (!destroyed) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
