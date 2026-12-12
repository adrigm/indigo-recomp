// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.recovery;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import java.util.concurrent.TimeUnit;

/** Host-only tests; all bytes are synthetic, never game scripts or real saves. */
public final class SaveRecoveryTest {
    private static int assertions;
    private static final byte[] OLD = {4, 8, 1, 2, 3};
    private static final byte[] NEW = {4, 8, 4, 5, 6, 7};
    private static Path work;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--verify-zip")) {
            List<SaveArchive.Slot> slots = SaveArchive.readZip(new File(args[1]).getCanonicalFile(), null);
            System.out.println("Verified ZIP: " + slots.size() + " slots, " + SaveArchive.total(slots) + " bytes");
            return;
        }
        if (args.length == 2 && args[0].equals("--prepare-and-exit")) {
            work = Paths.get(args[1]).toAbsolutePath().normalize();
            File root = dir("files"); File saves = new File(root, "saves/indigo-anil"); saves.mkdirs();
            write(new File(saves, "Game.rxdata"), OLD);
            prepare(store(root), "incoming.zip");
            return; // Simulates process exit after preparation, before a journal exists.
        }
        if (args.length != 1) throw new IllegalArgumentException("Pass an empty test workspace directory");
        work = Paths.get(args[0]).toAbsolutePath().normalize();
        Files.createDirectories(work);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(work)) {
            if (entries.iterator().hasNext()) throw new IllegalArgumentException("Test workspace must be empty");
        }
        roundTrip();
        malformedArchives();
        preserveAndRecover();
        recoverCrash("before-old-rename", 0);
        recoverCrash("after-old-rename", 1);
        recoverCrash("after-new-rename", 2);
        freshProfile();
        liveGameGuard();
        sourceChanged();
        liveChangedAfterConfirmation();
        abandonedProcess();
        symlinkRejected();
        separateEditions();
        System.out.println("SaveRecoveryTest: " + assertions + " assertions passed (synthetic data only)");
    }

    private static void roundTrip() throws Exception {
        File directory = dir("roundtrip/source");
        String[] names = {"Game.rxdata", "Partida 1.rxdata", "Partida 12.rxdata.bak", "Auto 1.rxdata", "Auto 2.rxdata.bak", "Auto 3.rxdata", "Backup42.rxdata"};
        for (String name : names) write(new File(directory, name), OLD);
        write(new File(directory, "ignored.dll"), new byte[]{9});
        File archive = file("roundtrip/export.zip");
        SaveArchive.exportZip(directory, archive);
        check(SaveArchive.readZip(archive, null).size() == names.length, "supported slots exported");
        File extracted = dir("roundtrip/extracted");
        check(SaveArchive.readZip(archive, extracted).size() == names.length, "export imports");
        for (String name : names) bytes(new File(extracted, name), OLD, "roundtrip bytes");
        check(!new File(extracted, "ignored.dll").exists(), "non-save resource omitted");
        check(Arrays.equals(Files.readAllBytes(new File(directory, names[0]).toPath()), OLD), "export source unchanged");
        fails(() -> SaveArchive.readZip(archive, extracted), "nonempty extraction refused");
        fails(() -> SaveArchive.exportZip(directory, archive), "existing export refused");
    }

    private static void malformedArchives() throws Exception {
        String valid = manifest("Game.rxdata", NEW, SaveArchive.TARGET);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("saves/Game.rxdata", NEW);
        reject("bad-hash", valid.replace(hash(NEW), hash(OLD)), entries);
        reject("wrong-profile", valid.replace(SaveArchive.TARGET, "files/saves/other"), entries);
        reject("truncated-size", valid.replace("\"sizeBytes\":6", "\"sizeBytes\":7"), entries);
        reject("large-size", valid.replace("\"sizeBytes\":6", "\"sizeBytes\":134217729"), entries);
        reject("duplicate-json-key", valid.replace("\"schema\":", "\"schema\":\"wrong\",\"schema\":"), entries);
        reject("wrong-header", manifest("Game.rxdata", new byte[]{1, 8, 7}, SaveArchive.TARGET), singleton("saves/Game.rxdata", new byte[]{1, 8, 7}));
        Map<String, byte[]> extra = new LinkedHashMap<>(entries);
        extra.put("../Game.rxdata", OLD);
        reject("traversal-extra", valid, extra);
        reject("traversal-manifest", valid.replace("Game.rxdata", "../Game.rxdata"), singleton("saves/../Game.rxdata", NEW));
        extra = new LinkedHashMap<>(entries); extra.put("saves/game.rxdata", NEW);
        reject("case-duplicate", valid, extra);
        extra = new LinkedHashMap<>(entries); extra.put("evil.exe", OLD);
        reject("unexpected-binary", valid, extra);
        reject("unrecognized-name", valid.replace("Game.rxdata", "Other.rxdata"), singleton("saves/Other.rxdata", NEW));
        reject("invalid-auto", valid.replace("Game.rxdata", "Auto 4.rxdata"), singleton("saves/Auto 4.rxdata", NEW));
        reject("nested-slot", valid.replace("Game.rxdata", "sub/Game.rxdata"), singleton("saves/sub/Game.rxdata", NEW));
        reject("missing-slot", valid, Collections.emptyMap());
        File empty = file("invalid/no-manifest.zip");
        zip(empty, null, entries);
        fails(() -> SaveArchive.readZip(empty, null), "manifest required");
        // Match Windows ConvertTo-Json formatting and optional UTF-8 BOM.
        File psStyle = file("invalid/windows-layout.zip");
        zip(psStyle, "\ufeff\r\n" + valid.replace(",", ",\r\n  "), entries);
        check(SaveArchive.readZip(psStyle, null).size() == 1, "Windows JSON/BOM accepted");
    }

    private static void preserveAndRecover() throws Exception {
        File root = dir("merge/files");
        File saves = new File(root, "saves/indigo-anil");
        saves.mkdirs();
        write(new File(saves, "Game.rxdata"), OLD);
        write(new File(saves, "Auto 1.rxdata"), OLD);
        // Corrupted unrelated slots and unknown metadata must still be preserved.
        write(new File(saves, "Backup999.rxdata"), new byte[]{9, 8, 7});
        File metadata = new File(saves, "metadata/keep.txt"); metadata.getParentFile().mkdir(); write(metadata, new byte[]{8, 7, 6});
        SaveStore store = store(root);
        SaveStore.ImportPlan plan = prepare(store, "merge/incoming.zip");
        check(plan.conflicts == 1, "conflict preview");
        bytes(new File(saves, "Game.rxdata"), OLD, "prepare leaves live untouched");
        store.commit(plan);
        bytes(new File(saves, "Game.rxdata"), NEW, "incoming promoted");
        bytes(new File(saves, "Auto 1.rxdata"), OLD, "unrelated slot kept");
        bytes(new File(saves, "Backup999.rxdata"), new byte[]{9, 8, 7}, "corrupt original slot retained");
        bytes(new File(saves, "metadata/keep.txt"), new byte[]{8, 7, 6}, "unknown original file kept");
        check(!store.recoveryRequired(), "commit journal closed");
        check(store.backups().size() == 1, "original backup offered");
        File backup = store.backups().get(0);
        bytes(new File(backup, "Game.rxdata"), OLD, "conflict original preserved");
        bytes(new File(backup, "metadata/keep.txt"), new byte[]{8, 7, 6}, "whole original directory preserved");
        check(!new File(plan.transaction, "incoming").exists(), "incoming copy removed after commit");
        fails(() -> store.commit(plan), "transaction cannot be replayed");

        File restoreRoot = dir("restore/files");
        File restoreSaves = new File(restoreRoot, "saves/indigo-anil"); restoreSaves.mkdirs();
        write(new File(restoreSaves, "Game.rxdata"), OLD);
        SaveStore restoreStore = store(restoreRoot);
        restoreStore.commit(prepare(restoreStore, "restore/incoming.zip"));
        SaveStore.ImportPlan restore = restoreStore.prepareBackup(restoreStore.backups().get(0));
        restoreStore.commit(restore);
        bytes(new File(restoreSaves, "Game.rxdata"), OLD, "local recovery restores old slot");
        check(restoreStore.backups().size() == 2, "recovery also preserves replaced version");
        boolean foundNew = false;
        for (File old : restoreStore.backups()) if (Arrays.equals(Files.readAllBytes(new File(old, "Game.rxdata").toPath()), NEW)) foundNew = true;
        check(foundNew, "newer version kept when recovering");
    }

    private static void recoverCrash(String name, int point) throws Exception {
        File root = dir(name + "/files");
        File saves = new File(root, "saves/indigo-anil"); saves.mkdirs();
        write(new File(saves, "Game.rxdata"), OLD);
        SaveStore.ImportPlan[] active = new SaveStore.ImportPlan[1];
        SaveStore crashing = new SaveStore(root, () -> {}, directory -> {
            if (active[0] == null) return;
            File transaction = active[0].transaction;
            boolean journal = new File(root, "save-recovery/indigo-anil/pending").exists();
            boolean old = new File(transaction, "original").exists();
            boolean replacement = new File(transaction, "replacement").exists();
            if (journal && ((point == 0 && !old && saves.exists() && replacement)
                || (point == 1 && old && !saves.exists()) || (point == 2 && old && saves.exists() && !replacement))) throw new Crash();
        });
        active[0] = prepare(crashing, name + "/incoming.zip");
        try { crashing.commit(active[0]); throw new AssertionError("Crash hook did not fire"); } catch (Crash expected) { assertions++; }
        SaveStore recovered = store(root);
        check(recovered.recoveryRequired(), "interrupted transaction journal exists");
        recovered.recover();
        check(!recovered.recoveryRequired(), "interrupted journal recovered");
        bytes(new File(saves, "Game.rxdata"), point == 2 ? NEW : OLD, "crash preserves a complete live version");
        if (point == 2) bytes(new File(recovered.backups().get(0), "Game.rxdata"), OLD, "post-promotion crash retains original");
        recovered.recover();
        check(!recovered.recoveryRequired(), "recovery idempotent");
    }

    private static void freshProfile() throws Exception {
        File root = dir("fresh/files"); SaveStore store = store(root);
        store.commit(prepare(store, "fresh/incoming.zip"));
        bytes(new File(root, "saves/indigo-anil/Game.rxdata"), NEW, "import works before game import");
        check(store.backups().isEmpty(), "no fictitious previous saves");
        SaveStore.ImportPlan canceled = prepare(store, "fresh/cancel.zip");
        store.discard(canceled);
        bytes(new File(root, "saves/indigo-anil/Game.rxdata"), NEW, "cancel keeps live data");
        check(!new File(canceled.transaction, "incoming").exists(), "canceled staged saves discarded");
    }

    private static void liveGameGuard() throws Exception {
        File root = dir("guard/files");
        boolean[] running = {false};
        SaveStore store = new SaveStore(root, () -> { if (running[0]) throw new IOException("game running"); }, directory -> {});
        SaveStore.ImportPlan plan = prepare(store, "guard/incoming.zip");
        running[0] = true;
        fails(() -> store.commit(plan), "live game blocks commit");
        fails(() -> store.exportZip(file("guard/export.zip")), "live game blocks export");
        check(!new File(root, "saves/indigo-anil").exists(), "guard never touched live directory");
    }

    private static void sourceChanged() throws Exception {
        File root = dir("mutation/files"); SaveStore store = store(root);
        SaveStore.ImportPlan plan = prepare(store, "mutation/incoming.zip");
        write(new File(plan.transaction, "incoming/Game.rxdata"), OLD);
        fails(() -> store.commit(plan), "modified staged data refused");
        check(!new File(root, "saves/indigo-anil").exists(), "modified stage never promoted");
    }

    private static void liveChangedAfterConfirmation() throws Exception {
        File root = dir("confirmed-mutation/files");
        File saves = new File(root, "saves/indigo-anil"); saves.mkdirs();
        write(new File(saves, "Game.rxdata"), OLD);
        SaveStore store = store(root);
        SaveStore.ImportPlan plan = prepare(store, "confirmed-mutation/incoming.zip");
        byte[] changed = {4, 8, 99};
        write(new File(saves, "Game.rxdata"), changed);
        fails(() -> store.commit(plan), "live change after confirmation refused");
        bytes(new File(saves, "Game.rxdata"), changed, "concurrently changed save preserved");
        check(!store.recoveryRequired() && store.backups().isEmpty(), "no promotion on confirmation mismatch");
        check(!new File(plan.transaction, "incoming").exists(), "failed plan staging removed");
    }

    private static void abandonedProcess() throws Exception {
        File childWork = dir("abandoned-child");
        String binary = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        File java = new File(System.getProperty("java.home"), "bin/" + binary);
        Process child = new ProcessBuilder(java.getPath(), "-cp", System.getProperty("java.class.path"),
            SaveRecoveryTest.class.getName(), "--prepare-and-exit", childWork.getPath()).redirectErrorStream(true).start();
        if (!child.waitFor(30, TimeUnit.SECONDS)) { child.destroyForcibly(); throw new AssertionError("Abandoned process fixture timed out"); }
        check(child.exitValue() == 0, "staging child process exited normally");
        File root = new File(childWork, "files");
        File area = new File(root, "save-recovery/indigo-anil");
        check(area.listFiles(file -> file.getName().startsWith("transaction-")).length == 1, "abandoned stage exists");
        SaveStore store = store(root); store.recover();
        check(area.listFiles(file -> file.getName().startsWith("transaction-")).length == 0, "new process prunes abandoned copies");
        bytes(new File(root, "saves/indigo-anil/Game.rxdata"), OLD, "pruning leaves native saves intact");
    }

    private static void symlinkRejected() throws Exception {
        File root = dir("symlink/files"); File external = file("symlink/external.rxdata"); write(external, OLD);
        File saves = new File(root, "saves/indigo-anil"); saves.mkdirs();
        try {
            Files.createSymbolicLink(new File(saves, "Game.rxdata").toPath(), external.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            System.out.println("Symlink host test skipped: OS does not permit creating symlinks"); return;
        }
        fails(() -> SaveArchive.inspect(saves), "symlink slot rejected");
        SaveStore store = store(root);
        fails(() -> prepare(store, "symlink/incoming.zip"), "symlink live directory refused");
        bytes(external, OLD, "external symlink target unchanged");
    }

    /**
     * The English edition keeps its saves in indigo-anil-en. Its copies go back
     * there and only there, and the Spanish saves are never touched.
     */
    private static void separateEditions() throws Exception {
        File root = dir("editions/files");
        File spanish = new File(root, "saves/indigo-anil"); spanish.mkdirs();
        File english = new File(root, "saves/indigo-anil-en"); english.mkdirs();
        write(new File(spanish, "Partida 1.rxdata"), OLD);
        write(new File(english, "Partida 1.rxdata"), NEW);
        SaveStore englishStore = new SaveStore(root, "indigo-anil-en", () -> {}, directory -> {});
        File export = file("editions/english.zip");
        englishStore.exportZip(export);
        check(SaveArchive.readZip(export, null, SaveArchive.target("indigo-anil-en")).size() == 1, "English copy names its folder");
        fails(() -> SaveArchive.readZip(export, null), "English copy refused for the Spanish saves");
        fails(() -> { try (InputStream input = new FileInputStream(export)) { store(root).prepare(input); } },
                "Spanish store refuses the English copy");
        SaveStore.ImportPlan plan;
        try (InputStream input = new FileInputStream(export)) { plan = englishStore.prepare(input); }
        englishStore.commit(plan);
        bytes(new File(english, "Partida 1.rxdata"), NEW, "English saves restored in place");
        bytes(new File(spanish, "Partida 1.rxdata"), OLD, "Spanish saves untouched");
        check(new File(root, "save-recovery/indigo-anil-en").isDirectory(), "English recovery area apart");
        try { SaveArchive.target("../indigo-anil"); throw new AssertionError("odd save folder accepted"); }
        catch (IllegalArgumentException expected) { assertions++; }
    }

    private static SaveStore store(File root) throws IOException { return new SaveStore(root, () -> {}, directory -> {}); }
    private static SaveStore.ImportPlan prepare(SaveStore store, String path) throws Exception {
        File archive = file(path); zip(archive, manifest("Game.rxdata", NEW, SaveArchive.TARGET), singleton("saves/Game.rxdata", NEW));
        try (InputStream input = new FileInputStream(archive)) { return store.prepare(input); }
    }
    private static void reject(String name, String manifest, Map<String, byte[]> entries) throws Exception {
        File archive = file("invalid/" + name + ".zip"); zip(archive, manifest, entries);
        fails(() -> SaveArchive.readZip(archive, null), name);
    }
    private static Map<String, byte[]> singleton(String name, byte[] bytes) { Map<String, byte[]> map = new LinkedHashMap<>(); map.put(name, bytes); return map; }
    private static void zip(File file, String manifest, Map<String, byte[]> entries) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) { zip.putNextEntry(new ZipEntry(entry.getKey())); zip.write(entry.getValue()); zip.closeEntry(); }
            if (manifest != null) { zip.putNextEntry(new ZipEntry(SaveArchive.MANIFEST)); zip.write(manifest.getBytes(StandardCharsets.UTF_8)); zip.closeEntry(); }
        }
    }
    private static String manifest(String name, byte[] bytes, String target) throws Exception {
        return "{\"schema\":\"" + SaveArchive.SCHEMA + "\",\"targetDirectory\":\"" + target + "\",\"files\":[{\"name\":\"" + name
            + "\",\"sizeBytes\":" + bytes.length + ",\"sha256\":\"" + hash(bytes) + "\",\"marshalHeader\":\"4.8\"}]}";
    }
    private static String hash(byte[] bytes) throws Exception {
        StringBuilder text = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return text.toString();
    }
    private static File dir(String relative) throws IOException { Path path = work.resolve(relative); Files.createDirectories(path); return path.toFile().getCanonicalFile(); }
    private static File file(String relative) throws IOException { Path path = work.resolve(relative); Files.createDirectories(path.getParent()); return path.toFile().getCanonicalFile(); }
    private static void write(File file, byte[] bytes) throws IOException { Files.write(file.toPath(), bytes); }
    private static void bytes(File file, byte[] expected, String message) throws IOException { check(Arrays.equals(Files.readAllBytes(file.toPath()), expected), message); }
    private interface Checked { void run() throws Exception; }
    private static void fails(Checked checked, String message) throws Exception { try { checked.run(); throw new AssertionError("Expected rejection: " + message); } catch (IOException expected) { assertions++; } }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); assertions++; }
    private static final class Crash extends Error {}
}
