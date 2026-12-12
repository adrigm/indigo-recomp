// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.recovery;

import io.github.adrigm.indigo.display.Lang;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Private transactions. The live directory is never edited file by file. */
final class SaveStore {
    // Protect prepared plans across Activity recreation; a new process may prune
    // abandoned staging, while every retained original/ directory is permanent.
    private static final Set<String> ACTIVE_TRANSACTIONS = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    interface Guard { void check() throws IOException; }
    interface DirectorySync { void sync(File directory) throws IOException; }
    interface Work<T> { T run() throws IOException; }

    static final class ImportPlan {
        final File transaction;
        final List<SaveArchive.Slot> slots;
        final int conflicts;
        final Tree original;
        final boolean hadOriginal;
        ImportPlan(File transaction, List<SaveArchive.Slot> slots, int conflicts, Tree original, boolean hadOriginal) {
            this.transaction = transaction; this.slots = slots; this.conflicts = conflicts;
            this.original = original; this.hadOriginal = hadOriginal;
        }
    }

    private final File files, saves, recovery, pending;
    private final String target;
    private final Guard guard;
    private final DirectorySync sync;

    SaveStore(File files, Guard guard, DirectorySync sync) throws IOException {
        this(files, SaveArchive.PROFILE, guard, sync);
    }

    /** {@code profile} is the edition's folder under saves, such as indigo-anil-en. */
    SaveStore(File files, String profile, Guard guard, DirectorySync sync) throws IOException {
        this.files = files.getCanonicalFile();
        this.target = SaveArchive.target(profile);
        this.saves = new File(this.files, "saves/" + profile);
        this.recovery = new File(this.files, "save-recovery/" + profile);
        this.pending = new File(recovery, "pending");
        this.guard = guard;
        this.sync = sync;
        directory(recovery);
        directory(saves.getParentFile());
    }

    void recover() throws IOException { locked(() -> { recoverLocked(); return null; }); }

    boolean recoveryRequired() { return pending.exists(); }

    void exportZip(File destination) throws IOException {
        locked(() -> {
            recoverLocked(); guard.check();
            List<SaveArchive.Slot> slots = SaveArchive.inspect(saves);
            SaveArchive.space(recovery, SaveArchive.total(slots) + 2 * 1024 * 1024);
            SaveArchive.exportZip(saves, destination, target);
            guard.check();
            return null;
        });
    }

    ImportPlan prepare(InputStream archive) throws IOException {
        return locked(() -> {
            recoverLocked(); guard.check();
            File transaction = transaction();
            try {
                File zip = new File(transaction, "archive.zip");
                SaveArchive.copy(archive, zip, SaveArchive.MAX_ARCHIVE);
                return prepareLocked(transaction, zip);
            } catch (IOException failure) { try { discardLocked(transaction); } catch (IOException cleanup) { failure.addSuppressed(cleanup); } throw failure; }
        });
    }

    ImportPlan prepareBackup(File backup) throws IOException {
        return locked(() -> {
            recoverLocked(); guard.check();
            checkBackup(backup);
            File transaction = transaction();
            try {
                File zip = new File(transaction, "archive.zip");
                SaveArchive.space(recovery, SaveArchive.total(SaveArchive.inspect(backup)) + 2 * 1024 * 1024);
                SaveArchive.exportZip(backup, zip, target);
                return prepareLocked(transaction, zip);
            } catch (IOException failure) { try { discardLocked(transaction); } catch (IOException cleanup) { failure.addSuppressed(cleanup); } throw failure; }
        });
    }

    private ImportPlan prepareLocked(File transaction, File zip) throws IOException {
        List<SaveArchive.Slot> slots = SaveArchive.readZip(zip, null, target);
        Tree current = tree(saves);
        boolean hadOriginal = saves.exists();
        SaveArchive.space(recovery, SaveArchive.total(slots) * 2 + current.bytes);
        File incoming = new File(transaction, "incoming");
        directory(incoming);
        SaveArchive.readZip(zip, incoming, target);
        guard.check();
        if (hadOriginal != saves.exists() || !current.same(tree(saves))) throw SaveArchive.problem(Lang.t("Las partidas cambiaron durante la comprobación. Vuelve a seleccionar la copia.", "The saves changed during the check. Choose the backup again."));
        int conflicts = 0;
        for (SaveArchive.Slot slot : slots) if (current.files.containsKey(slot.name)) conflicts++;
        return new ImportPlan(transaction, slots, conflicts, current, hadOriginal);
    }

    /** Preserve all current files (including unknown files); incoming slots replace only their copies. */
    void commit(ImportPlan plan) throws IOException {
        try { locked(() -> {
            recoverLocked(); guard.check(); checkTransaction(plan.transaction);
            File incoming = new File(plan.transaction, "incoming");
            if (!SaveArchive.same(plan.slots,
                    SaveArchive.inspect(incoming))) throw SaveArchive.problem(Lang.t("Las partidas preparadas han cambiado.", "The prepared saves have changed."));
            Tree original = tree(saves);
            boolean hadOriginal = saves.exists();
            if (hadOriginal != plan.hadOriginal || !plan.original.same(original)) throw SaveArchive.problem(Lang.t("Las partidas han cambiado desde la confirmación. Vuelve a seleccionar la copia.", "The saves have changed since you confirmed. Choose the backup again."));
            SaveArchive.space(recovery, original.bytes + SaveArchive.total(plan.slots));
            File replacement = new File(plan.transaction, "replacement");
            if (replacement.exists() || !replacement.mkdir()) throw SaveArchive.problem(Lang.t("La transacción ya se ha utilizado.", "The transaction has already been used."));
            copyTree(saves, replacement);
            if (!original.same(tree(saves)) || !original.same(tree(replacement))) throw SaveArchive.problem(Lang.t("Las partidas cambiaron durante la preparación. Cierra el juego.", "The saves changed during the preparation. Close the game."));
            for (SaveArchive.Slot slot : plan.slots) {
                File target = new File(replacement, slot.name);
                if (target.exists() && (!target.isFile() || !target.delete())) throw SaveArchive.problem(Lang.t("No se puede sustituir una copia temporal de slot.", "Cannot replace a temporary slot copy."));
                try (InputStream input = new FileInputStream(new File(incoming, slot.name))) {
                    SaveArchive.copy(input, target, SaveArchive.MAX_FILE);
                }
            }
            // The final merged directory must remain manageable by the same tools.
            Tree ready = tree(replacement);
            for (SaveArchive.Slot slot : plan.slots) {
                if (!(slot.size + ":" + slot.hash).equals(ready.files.get(slot.name))) throw SaveArchive.problem(Lang.t("La copia preparada no supera la verificación final.", "The prepared copy fails the final check."));
            }
            writeIndex(new File(plan.transaction, "replacement.index"), ready);
            syncTree(replacement);
            sync.sync(plan.transaction);
            guard.check();
            if (hadOriginal != saves.exists() || !original.same(tree(saves))) throw SaveArchive.problem(Lang.t("Las partidas cambiaron antes de importar. No se han sustituido.", "The saves changed before the import. They have not been replaced."));
            writePending(plan.transaction.getName(), hadOriginal);
            File backup = new File(plan.transaction, "original");
            if (hadOriginal) move(saves, backup);
            try {
                move(replacement, saves);
            } catch (IOException failure) {
                // With no new live directory, put the entire original directory back.
                // If this also fails the durable journal keeps launch blocked until recovery.
                if (!saves.exists() && backup.exists()) {
                    try { move(backup, saves); clearPending(); } catch (IOException rollback) { failure.addSuppressed(rollback); }
                }
                throw failure;
            }
            if (!ready.same(tree(saves))) throw SaveArchive.problem(Lang.t("La promoción requiere recuperación; las partidas anteriores siguen conservadas.", "Putting the saves in place needs recovery; the earlier saves are still kept."));
            clearPending();
            // These are expendable copies; the entire previous live directory stays in original/.
            try { cleanupCopies(plan.transaction); } catch (IOException ignored) { /* Harmless extra copies can be pruned next process start. */ }
            ACTIVE_TRANSACTIONS.remove(plan.transaction.getPath());
            return null;
        }); } catch (IOException failure) {
            try { discard(plan); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    void discard(ImportPlan plan) throws IOException {
        locked(() -> { discardLocked(plan.transaction); return null; });
    }

    private void discardLocked(File transaction) throws IOException {
        checkTransaction(transaction);
        if (pending.exists() || new File(transaction, "original").exists()) return;
        cleanupCopies(transaction);
        removeCopy(new File(transaction, "replacement.index"));
        ACTIVE_TRANSACTIONS.remove(transaction.getPath());
        String[] children = transaction.list();
        if (children != null && children.length == 0) transaction.delete();
    }

    private void cleanupCopies(File transaction) throws IOException {
        checkTransaction(transaction);
        removeCopy(new File(transaction, "archive.zip"));
        removeCopy(new File(transaction, "incoming"));
        // A replacement may be left after a canceled or failed transaction; never delete original/.
        removeCopy(new File(transaction, "replacement"));
    }

    private void removeCopy(File file) throws IOException {
        SaveArchive.safe(file);
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw SaveArchive.problem(Lang.t("No se puede retirar una copia temporal.",
                    "Cannot remove a temporary copy."));
            for (File child : children) removeCopy(child);
        }
        if (!file.delete()) throw SaveArchive.problem(Lang.t("No se puede retirar una copia temporal.",
                "Cannot remove a temporary copy."));
    }

    List<File> backups() throws IOException {
        return locked(() -> {
            recoverLocked(); guard.check();
            List<File> result = new ArrayList<>();
            File[] transactions = recovery.listFiles();
            if (transactions == null) throw SaveArchive.problem(Lang.t("No se pueden leer las copias anteriores.",
                    "Cannot read the earlier backups."));
            for (File transaction : transactions) {
                if (!transaction.getName().matches("transaction-[a-f0-9-]{36}")) continue;
                File original = new File(transaction, "original");
                if (original.isDirectory()) { checkBackup(original); result.add(original); }
            }
            Collections.sort(result, (a, b) -> Long.compare(b.getParentFile().lastModified(), a.getParentFile().lastModified()));
            return result;
        });
    }

    private void recoverLocked() throws IOException {
        if (!pending.exists()) { pruneAbandoned(); return; }
        guard.check();
        SaveArchive.safe(pending);
        if (!pending.isFile() || pending.length() > 100) throw SaveArchive.problem(Lang.t("El registro de recuperación necesita revisión. No se han borrado partidas.", "The recovery record needs a look. No saves have been deleted."));
        String id;
        boolean hadOriginal;
        try (DataInputStream input = new DataInputStream(new FileInputStream(pending))) {
            id = input.readUTF(); hadOriginal = input.readBoolean();
            if (input.read() != -1) throw SaveArchive.problem(Lang.t("Registro de recuperación no válido.",
                    "Recovery record not valid."));
        }
        if (!id.matches("transaction-[a-f0-9-]{36}")) throw SaveArchive.problem(Lang.t("Transacción de recuperación no válida.", "Recovery transaction not valid."));
        File transaction = new File(recovery, id);
        checkTransaction(transaction);
        File original = new File(transaction, "original"), replacement = new File(transaction, "replacement");
        SaveArchive.safe(saves); SaveArchive.safe(original); SaveArchive.safe(replacement);
        if (!saves.exists()) {
            if (original.exists()) { move(original, saves); clearPending(); return; }
            if (!hadOriginal && replacement.isDirectory()) { clearPending(); return; }
        } else if (saves.isDirectory()) {
            if (!replacement.exists() && (original.isDirectory() || !hadOriginal)) {
                Tree expected = readIndex(new File(transaction, "replacement.index"));
                if (expected.same(tree(saves))) { clearPending(); return; }
            }
            if (hadOriginal && !original.exists() && replacement.isDirectory()) { clearPending(); return; }
        }
        throw SaveArchive.problem(Lang.t("Hay una importación interrumpida que necesita revisión. Las copias se conservan; no inicies el juego.", "An interrupted import needs a look. The backups are kept; do not start the game."));
    }

    private void pruneAbandoned() throws IOException {
        File[] transactions = recovery.listFiles();
        if (transactions == null) throw SaveArchive.problem(Lang.t("No se puede comprobar el área privada de recuperación.", "Cannot check the private recovery area."));
        for (File transaction : transactions) {
            if (!transaction.getName().matches("transaction-[a-f0-9-]{36}") || ACTIVE_TRANSACTIONS.contains(transaction.getPath())) continue;
            checkTransaction(transaction);
            if (new File(transaction, "original").exists()) {
                // A permanent backup may have expendable staging left after process death.
                cleanupCopies(transaction);
            } else discardLocked(transaction);
        }
    }

    private <T> T locked(Work<T> work) throws IOException {
        File lockFile = new File(recovery, "operation.lock"); SaveArchive.safe(lockFile);
        try (RandomAccessFile file = new RandomAccessFile(lockFile, "rw"); FileChannel channel = file.getChannel()) {
            FileLock lock;
            try { lock = channel.tryLock(); } catch (OverlappingFileLockException e) { throw SaveArchive.problem(Lang.t("Ya hay una operación de partidas en curso.", "A save operation is already running.")); }
            if (lock == null) throw SaveArchive.problem(Lang.t("Ya hay una operación de partidas en curso.",
                    "A save operation is already running."));
            try { return work.run(); } finally { lock.release(); }
        }
    }

    private File transaction() throws IOException {
        File transaction = new File(recovery, "transaction-" + UUID.randomUUID());
        if (!transaction.mkdir()) throw SaveArchive.problem(Lang.t("No se puede crear una transacción privada.",
                "Cannot create a private transaction."));
        ACTIVE_TRANSACTIONS.add(transaction.getPath());
        return transaction;
    }

    private void checkTransaction(File transaction) throws IOException {
        SaveArchive.safe(transaction);
        if (!transaction.getParentFile().equals(recovery) || !transaction.getName().matches("transaction-[a-f0-9-]{36}") || !transaction.isDirectory()) throw SaveArchive.problem(Lang.t("Transacción privada no válida.", "Private transaction not valid."));
    }

    private void checkBackup(File backup) throws IOException {
        SaveArchive.safe(backup);
        checkTransaction(backup.getParentFile());
        if (!backup.getName().equals("original") || !backup.isDirectory()) throw SaveArchive.problem(Lang.t("Copia anterior no válida.", "Earlier backup not valid."));
    }

    private void writePending(String transaction, boolean hadOriginal) throws IOException {
        if (pending.exists()) throw SaveArchive.problem(Lang.t("Ya hay una importación pendiente de recuperación.",
                "An import is already waiting for recovery."));
        File temporary = new File(recovery, "pending-" + UUID.randomUUID());
        try (FileOutputStream stream = new FileOutputStream(temporary); DataOutputStream output = new DataOutputStream(stream)) {
            output.writeUTF(transaction); output.writeBoolean(hadOriginal); output.flush(); stream.getFD().sync();
        }
        move(temporary, pending);
    }

    private void clearPending() throws IOException {
        if (!pending.delete()) throw SaveArchive.problem(Lang.t("No se ha podido cerrar el registro de recuperación.",
                "Could not close the recovery record."));
        sync.sync(recovery);
    }

    private void move(File from, File to) throws IOException {
        SaveArchive.safe(from); SaveArchive.safe(to);
        if (to.exists() || !from.renameTo(to)) throw SaveArchive.problem(Lang.t("No se puede promover la carpeta de partidas de forma segura.", "Cannot put the saves folder in place safely."));
        sync.sync(from.getParentFile());
        sync.sync(to.getParentFile());
    }

    private void directory(File directory) throws IOException {
        SaveArchive.safe(directory);
        if (!directory.exists() && !directory.mkdirs()) throw SaveArchive.problem(Lang.t("No se puede crear la carpeta privada de recuperación.", "Cannot create the private recovery folder."));
        if (!directory.isDirectory()) throw SaveArchive.problem(Lang.t("La ruta privada no es una carpeta.",
                "The private path is not a folder."));
    }

    private void copyTree(File source, File destination) throws IOException {
        if (!source.exists()) return;
        SaveArchive.safe(source);
        File[] children = source.listFiles();
        if (children == null) throw SaveArchive.problem(Lang.t("No se pueden copiar las partidas actuales.",
                "Cannot copy the current saves."));
        for (File child : children) {
            SaveArchive.safe(child);
            File target = new File(destination, child.getName());
            if (child.isDirectory()) { if (!target.mkdir()) throw SaveArchive.problem(Lang.t("No se puede preparar una subcarpeta.", "Cannot prepare a subfolder.")); copyTree(child, target); }
            else if (child.isFile()) { try (InputStream input = new FileInputStream(child)) { SaveArchive.copy(input, target, SaveArchive.MAX_FILE); } }
            else throw SaveArchive.problem(Lang.t("Tipo de archivo de partida no admitido.",
                    "Save file type not supported."));
        }
    }

    private void syncTree(File directory) throws IOException {
        File[] children = directory.listFiles();
        if (children == null) throw SaveArchive.problem(Lang.t("No se puede sincronizar la copia preparada.",
                "Cannot sync the prepared copy."));
        for (File child : children) if (child.isDirectory()) syncTree(child);
        sync.sync(directory);
    }

    private static final class Tree {
        final Map<String, String> files = new TreeMap<>();
        long bytes;
        boolean same(Tree other) { return bytes == other.bytes && files.equals(other.files); }
    }

    private Tree tree(File directory) throws IOException { return tree(directory, SaveArchive.MAX_TOTAL); }
    private Tree tree(File directory, long limit) throws IOException {
        Tree result = new Tree();
        SaveArchive.safe(directory);
        if (!directory.exists()) return result;
        if (!directory.isDirectory()) throw SaveArchive.problem(Lang.t("La ruta de partidas no es una carpeta.",
                "The saves path is not a folder."));
        walk(directory, "", 0, result, new HashSet<>(), limit);
        return result;
    }

    private void walk(File directory, String prefix, int depth, Tree tree, Set<String> names, long limit) throws IOException {
        if (depth > 16) throw SaveArchive.problem(Lang.t("Demasiadas subcarpetas de partidas.",
                "Too many saves subfolders."));
        File[] children = directory.listFiles();
        if (children == null) throw SaveArchive.problem(Lang.t("No se puede leer una carpeta de partidas.",
                "Cannot read a saves folder."));
        for (File file : children) {
            SaveArchive.safe(file);
            String name = prefix + file.getName();
            if (tree.files.size() >= SaveArchive.MAX_SLOTS || !names.add(name.toLowerCase(Locale.ROOT))) throw SaveArchive.problem(Lang.t("Demasiados archivos de partida o nombres ambiguos.", "Too many save files or ambiguous names."));
            if (file.isDirectory()) { tree.files.put(name, "directory"); walk(file, name + "/", depth + 1, tree, names, limit); }
            else if (file.isFile()) {
                long length = file.length();
                if (length > SaveArchive.MAX_FILE || (tree.bytes += length) > limit) throw SaveArchive.problem(Lang.t("Las partidas actuales superan el límite de recuperación.", "The current saves are over the recovery limit."));
                MessageDigest hash;
                try { hash = MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
                long readTotal = 0;
                try (InputStream input = new FileInputStream(file)) {
                    byte[] buffer = new byte[65536]; int read;
                    while ((read = input.read(buffer)) != -1) { readTotal += read; if (readTotal > length) throw SaveArchive.problem(Lang.t("Un archivo de partida cambió.", "A save file changed.")); hash.update(buffer, 0, read); }
                }
                if (readTotal != length) throw SaveArchive.problem(Lang.t("Un archivo de partida cambió.",
                        "A save file changed."));
                StringBuilder hex = new StringBuilder();
                for (byte b : hash.digest()) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
                tree.files.put(name, length + ":" + hex);
            } else throw SaveArchive.problem(Lang.t("Archivo de partida especial no admitido.",
                    "Special save file not supported."));
        }
    }

    private void writeIndex(File file, Tree tree) throws IOException {
        if (!file.createNewFile()) throw SaveArchive.problem(Lang.t("El índice de la transacción ya existe.",
                "The transaction index already exists."));
        try (FileOutputStream stream = new FileOutputStream(file); DataOutputStream output = new DataOutputStream(stream)) {
            output.writeLong(tree.bytes); output.writeInt(tree.files.size());
            for (Map.Entry<String, String> entry : tree.files.entrySet()) { output.writeUTF(entry.getKey()); output.writeUTF(entry.getValue()); }
            output.flush(); stream.getFD().sync();
        }
    }

    private Tree readIndex(File file) throws IOException {
        SaveArchive.safe(file);
        if (!file.isFile() || file.length() > 4 * 1024 * 1024) throw SaveArchive.problem(Lang.t("Índice de recuperación no válido.", "Recovery index not valid."));
        Tree tree = new Tree();
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            tree.bytes = input.readLong(); int count = input.readInt();
            if (tree.bytes < 0 || tree.bytes > SaveArchive.MAX_TOTAL || count < 0 || count > SaveArchive.MAX_SLOTS) throw SaveArchive.problem(Lang.t("Índice fuera de límites.", "Index out of bounds."));
            for (int i = 0; i < count; i++) if (tree.files.put(input.readUTF(),
                    input.readUTF()) != null) throw SaveArchive.problem(Lang.t("Índice duplicado.",
                    "Duplicate index."));
            if (input.read() != -1) throw SaveArchive.problem(Lang.t("Datos extra en el índice.",
                    "Extra data in the index."));
        }
        return tree;
    }
}
