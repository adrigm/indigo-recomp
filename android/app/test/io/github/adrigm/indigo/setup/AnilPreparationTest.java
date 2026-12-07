// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Prepares a synthetic game tree from a folder and from a ZIP. */
public final class AnilPreparationTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path fixtures = Paths.get(args[0]);
        File work = Files.createTempDirectory("indigo-prep-test").toFile();
        try {
            File game = new File(work, "Pokemon Anil v4.14");
            put(game, "Game.exe", "MZ");
            put(game, "poke_updater/updater.exe", "MZ");
            put(game, "Audio/BGM/Tema.ogg", "ogg");
            put(game, "Audio/SE/clic.WAV", "wav");
            put(game, "Audio/BGM/readme.txt", "no");
            put(game, "Graphics/Pictures/fondo.png", "png");
            put(game, "Graphics/Pictures/Thumbs.db", "no");
            put(game, "Fonts/power green.ttf", "ttf");
            put(game, "Data/species.dat", "dat");
            put(game, "Data/Map001.rxdata", "map");
            put(game, "Data/ScriptsBackup.rxdata", "old");
            put(game, "Data/Scripts/001_Settings/002_Settings.rb", "src");
            put(game, "Plugins/x/meta.txt", "src");
            put(game, "soundfont.sf2", "sf2");
            Files.copy(fixtures.resolve("Scripts.rxdata"), new File(game, "Data/Scripts.rxdata").toPath());
            Files.copy(fixtures.resolve("PluginScripts.rxdata"), new File(game, "Data/PluginScripts.rxdata").toPath());

            AnilBundles.Lock lock = AnilBundlesTest.lock(fixtures.resolve("lock.properties"));
            AnilPreparation preparation = new AnilPreparation(lock, profile());

            File fromFolder = new File(work, "games/anil");
            AnilPreparation.Summary folder = preparation.prepare(AnilPreparation.directory(work), fromFolder, null);
            verify(fromFolder, folder, lock);

            File zip = new File(work, "anil.zip");
            zipTree(game, zip);
            File fromZip = new File(work, "games/anil-zip");
            AnilPreparation.Summary zipped = preparation.prepare(
                    AnilPreparation.zip(() -> new java.io.FileInputStream(zip)), fromZip, null);
            verify(fromZip, zipped, lock);
            check(Files.mismatch(new File(fromFolder, AnilBundles.PLUGINS).toPath(),
                    new File(fromZip, AnilBundles.PLUGINS).toPath()) == -1, "folder and ZIP agree");

            // A copy prepared earlier is recognised and kept as it is.
            File again = new File(work, "games/anil-again");
            AnilPreparation.Summary reused = preparation.prepare(AnilPreparation.directory(fromFolder), again, null);
            check(reused.alreadyPrepared, "prepared copy recognised");
            check(Files.mismatch(new File(fromFolder, AnilBundles.BASE).toPath(),
                    new File(again, AnilBundles.BASE).toPath()) == -1, "prepared bundles kept");

            // Refusals leave nothing behind.
            File refused = new File(work, "games/refused");
            expectFailure(() -> preparation.prepare(AnilPreparation.directory(new File(game, "Audio")), refused, null),
                    "source without scripts rejected");
            check(!refused.exists() && !new File(work, "games/.refused.preparing").exists(), "no partial copy left");
            expectFailure(() -> preparation.prepare(AnilPreparation.directory(work), fromFolder, null),
                    "existing destination preserved");
            check(AnilPreparation.relativePath("../Data/x", new String[]{null}) == null || false, "unreachable");
        } catch (AnilBundles.PreparationException expected) {
            check(expected.getMessage().contains("no admitido"), "parent path rejected");
        } finally {
            AnilPreparation.deleteTree(work);
        }
        System.out.println("AnilPreparationTest: " + assertions + " assertions passed (synthetic data only)");
    }

    private static void verify(File prepared, AnilPreparation.Summary summary, AnilBundles.Lock lock) throws Exception {
        for (String path : new String[]{"Audio/BGM/Tema.ogg", "Audio/SE/clic.WAV", "Graphics/Pictures/fondo.png",
                "Fonts/power green.ttf", "Data/species.dat", "Data/Map001.rxdata", "soundfont.sf2",
                "mkxp.json", "indigo-android.rb", "indigo-ruby/socket.rb", "indigo-ruby/ipaddr.rb", "Game.ini",
                AnilBundles.BASE, AnilBundles.PLUGINS, AnilPreparation.MARKER})
            check(new File(prepared, path).isFile(), "present " + path);
        for (String path : new String[]{"Game.exe", "poke_updater", "Audio/BGM/readme.txt", "Graphics/Pictures/Thumbs.db",
                "Data/ScriptsBackup.rxdata", "Data/Scripts", "Plugins"})
            check(!new File(prepared, path).exists(), "skipped " + path);
        check(summary.files == 7, "seven resources copied, got " + summary.files);
        check(AnilBundles.canonicalSha256(Files.readAllBytes(new File(prepared, AnilBundles.PLUGINS).toPath()), true)
                .equals(lock.pluginsOutputCanonicalSha256), "plugins prepared like the PC");
    }

    private static AnilPreparation.Profile profile() {
        AnilPreparation.Profile profile = new AnilPreparation.Profile();
        profile.mkxpJson = "{}".getBytes(StandardCharsets.UTF_8);
        profile.androidRb = "# android".getBytes(StandardCharsets.UTF_8);
        profile.socketRb = "# socket".getBytes(StandardCharsets.UTF_8);
        profile.ipaddrRb = "# ipaddr".getBytes(StandardCharsets.UTF_8);
        profile.appVersion = "test";
        return profile;
    }

    private static void put(File root, String path, String content) throws IOException {
        File file = new File(root, path);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static void zipTree(File root, File zip) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip), StandardCharsets.UTF_8)) {
            Files.walk(root.toPath()).filter(Files::isRegularFile).sorted().forEach(path -> {
                try {
                    out.putNextEntry(new ZipEntry(root.getName() + "/" + root.toPath().relativize(path).toString().replace('\\', '/')));
                    Files.copy(path, out);
                    out.closeEntry();
                } catch (IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
            });
        }
    }

    interface Action { void run() throws Exception; }

    private static void expectFailure(Action action, String name) throws Exception {
        try {
            action.run();
        } catch (AnilBundles.PreparationException | IOException expected) {
            check(true, name);
            return;
        }
        throw new AssertionError("Expected failure: " + name);
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        assertions++;
    }
}
