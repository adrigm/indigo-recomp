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
            toast("Espera a que termine la operación de partidas."); return;
        }
        if (store == null) { notice("No se puede acceder a la carpeta privada de partidas. No se ha borrado ningún archivo."); return; }
        if (blocked || store.recoveryRequired()) {
            run("Recuperando partidas…", () -> { store.recover(); return null; }, ignored -> { blocked = false; show(); });
            return;
        }
        try { requireGameStopped(); } catch (IOException e) { error(e); return; }
        new AlertDialog.Builder(activity)
            .setTitle("Copias de partidas")
            .setItems(new String[]{"Exportar partidas", "Importar copia", "Recuperar copia anterior"}, (dialog, choice) -> {
                if (choice == 0) pickExport();
                else if (choice == 1) pickImport();
                else chooseBackup();
            })
            .setNegativeButton("Cerrar", null).show();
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
        if (blocked || store == null) { notice("Primero debe completarse la recuperación pendiente de partidas."); return true; }
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { notice("Selecciona un documento con el selector de archivos de Android."); return true; }
        if (requestCode == REQUEST_EXPORT) {
            ProviderInfo provider = activity.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
            if (provider != null && provider.applicationInfo != null && provider.applicationInfo.uid == Process.myUid()) {
                notice("Guarda el ZIP fuera del almacenamiento interno de Indigo, por ejemplo en Descargas. Así podrás recuperarlo aunque desinstales la app.");
                return true;
            }
            run("Exportando partidas…", () -> { export(uri); return null; }, ignored -> notice("Copia exportada. Conserva este ZIP fuera de la app antes de desinstalarla."));
        } else {
            run("Comprobando copia…", () -> {
                try (InputStream input = activity.getContentResolver().openInputStream(uri)) {
                    if (input == null) throw SaveArchive.problem("No se puede abrir el documento seleccionado.");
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
        new AlertDialog.Builder(activity).setTitle("Importar copia")
            .setMessage("Selecciona un ZIP exportado por Indigo o por la herramienta de partidas del PC. Se comprobará antes de importar. El juego debe estar cerrado.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Elegir ZIP", (dialog, which) -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_IMPORT)).show();
    }

    private void pick(Intent intent, int request) {
        try {
            requireGameStopped(); pendingRequest = request;
            activity.startActivityForResult(intent, request);
        } catch (Exception failure) { pendingRequest = 0; error(failure); }
    }

    private void chooseBackup() {
        run("Buscando copias anteriores…", () -> store.backups(), backups -> {
            if (backups.isEmpty()) { notice("Las copias anteriores se crean al importar partidas. Todavía no hay ninguna."); return; }
            String[] labels = new String[backups.size()];
            SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());
            for (int i = 0; i < backups.size(); i++) labels[i] = date.format(new Date(backups.get(i).getParentFile().lastModified())) + " · " + (i + 1);
            new AlertDialog.Builder(activity).setTitle("Recuperar copia anterior")
                .setItems(labels, (dialog, which) -> run("Comprobando copia anterior…", () -> store.prepareBackup(backups.get(which)), this::confirmImport))
                .setNegativeButton("Cancelar", null).show();
        });
    }

    private void confirmImport(SaveStore.ImportPlan plan) {
        pendingPlan = plan;
        String message = plan.slots.size() + " archivo(s) de partida comprobado(s).\n\n"
            + (plan.conflicts == 0 ? "Se añadirán los slots de la copia." : plan.conflicts + " slot(s) coinciden con partidas actuales y usarán la versión importada.")
            + "\n\nLas partidas actuales se conservarán en una copia privada recuperable desde este menú. Los demás slots se mantienen."
            + "\n\nLa validación de formato y hashes no garantiza que el juego pueda cargar una partida.";
        confirmation = new AlertDialog.Builder(activity).setTitle("¿Importar estas partidas?").setMessage(message)
            .setCancelable(false)
            .setNegativeButton("Cancelar", (dialog, which) -> { pendingPlan = null; discard(plan); })
            .setPositiveButton("Importar", (dialog, which) -> {
                pendingPlan = null;
                run("Importando partidas…", () -> { store.commit(plan); return null; }, ignored -> notice("Partidas importadas. Si había partidas anteriores, se conservan en «Recuperar copia anterior»."));
            }).create();
        confirmation.show();
    }

    private void export(Uri uri) throws Exception {
        File parent = activity.getCacheDir().getCanonicalFile();
        File directory = new File(parent, "save-export-" + UUID.randomUUID());
        if (!directory.mkdir()) throw SaveArchive.problem("No se puede preparar la copia temporal.");
        File archive = new File(directory, "backup.zip");
        try {
            store.exportZip(archive);
            requireGameStopped();
            try (InputStream input = new FileInputStream(archive); OutputStream output = activity.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw SaveArchive.problem("No se puede escribir en el documento elegido.");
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
        if (!WORKERS.compareAndSet(0, 1)) { toast("Ya hay una operación de partidas en curso."); return; }
        progress = new AlertDialog.Builder(activity).setTitle("Copias de partidas").setMessage(message).setCancelable(false).create();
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
        if (processes == null) throw SaveArchive.problem("No se puede comprobar que el juego esté cerrado. Inténtalo de nuevo desde el lanzador.");
        String game = activity.getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (process.uid == Process.myUid() && game.equals(process.processName)) throw SaveArchive.problem("Cierra el juego antes de gestionar sus partidas.");
        }
    }

    private static void syncDirectory(File directory) throws IOException {
        FileDescriptor descriptor = null;
        try {
            // O_DIRECTORY is not exposed by every public Android SDK; a read-only
            // descriptor to the already validated directory supports fsync on Android.
            descriptor = Os.open(directory.getPath(), OsConstants.O_RDONLY, 0);
            Os.fsync(descriptor);
        } catch (ErrnoException e) { throw new IOException("No se ha podido sincronizar la transacción privada.", e); }
        finally { if (descriptor != null) try { Os.close(descriptor); } catch (ErrnoException ignored) {} }
    }

    private void error(Exception failure) {
        notice(failure instanceof SaveArchive.Problem ? failure.getMessage()
            : "No se ha completado la operación de partidas. No se han borrado tus partidas anteriores. Comprueba el documento y el espacio disponible.");
    }
    private void notice(String message) {
        if (!destroyed) new AlertDialog.Builder(activity).setTitle("Copias de partidas").setMessage(message).setPositiveButton("Aceptar", null).show();
    }
    private void toast(String message) { if (!destroyed) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
