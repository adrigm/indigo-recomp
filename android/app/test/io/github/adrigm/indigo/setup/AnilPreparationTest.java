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

            // Only the original distribution is accepted, not a copy prepared earlier.
            File again = new File(work, "games/anil-again");
            expectFailure(() -> preparation.prepare(AnilPreparation.directory(fromFolder), again, null),
                    "prepared copy refused as a source");
            check(!again.exists(), "refused prepared copy leaves nothing");

            // Refusals leave nothing behind.
            File refused = new File(work, "games/refused");
            expectFailure(() -> preparation.prepare(AnilPreparation.directory(new File(game, "Audio")), refused, null),
                    "source without scripts rejected");
            check(!refused.exists() && !new File(work, "games/.refused.preparing").exists(), "no partial copy left");
            expectFailure(() -> preparation.prepare(AnilPreparation.directory(work), fromFolder, null),
                    "existing destination preserved");

            refreshedProfile(fromFolder);
            legacyZip(work, game, preparation);
            symlinkedStorage(work, game, preparation);
            zipNameTable();
            englishEdition(work, fixtures, lock);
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
        AnilPreparation.Prepared record = AnilPreparation.Prepared.read(prepared);
        check(record.edition.equals("es-4.14") && record.language.equals("es")
                && record.saveFolder.equals("indigo-anil"), "record names the Spanish edition");
    }

    /**
     * The English translation: picked by its hashes among both editions, its
     * translation file kept, and its saves in a folder of their own. A copy
     * prepared before editions existed reads as the Spanish one.
     */
    private static void englishEdition(File work, Path fixtures, AnilBundles.Lock spanish) throws Exception {
        AnilBundles.Lock english = AnilBundlesTest.lock(fixtures.resolve("en/lock.properties"));
        File source = new File(work, "en-source");
        File game = new File(source, "Pokemon Indigo 4.0.2 EN-6");
        put(game, "1. Custom Steam and JoiPlay Covers/Icon.png", "cover");
        put(game, "Audio/BGM/Theme.ogg", "ogg");
        put(game, "Graphics/Pictures/title.png", "png");
        put(game, "Fonts/power green.ttf", "ttf");
        put(game, "Data/messages_english_game.dat", "english");
        put(game, "Data/messages_core.dat", "core");
        put(game, "Data/data_for_showdown/moves_en.txt", "no");
        put(game, "Data/messages_english_game.dat.bak", "no");
        Files.copy(fixtures.resolve("en/Scripts.rxdata"), new File(game, "Data/Scripts.rxdata").toPath());
        Files.copy(fixtures.resolve("en/PluginScripts.rxdata"), new File(game, "Data/PluginScripts.rxdata").toPath());

        AnilPreparation both = new AnilPreparation(java.util.Arrays.asList(spanish, english), profile());
        File zip = new File(work, "english.zip");
        zipTree(game, zip);
        File prepared = new File(work, "games/anil-en");
        AnilPreparation.Summary summary = both.prepare(
                AnilPreparation.zip(() -> new java.io.FileInputStream(zip)), prepared, null);
        check(summary.edition == english, "English edition recognised");
        check(new File(prepared, "Data/messages_english_game.dat").isFile(), "English translation copied");
        check(new File(prepared, "Data/messages_core.dat").isFile(), "core messages copied");
        check(!new File(prepared, "Data/data_for_showdown").exists(), "Showdown notes skipped");
        check(!new File(prepared, "Data/messages_english_game.dat.bak").exists(), "translation backup skipped");
        check(!new File(prepared, "1. Custom Steam and JoiPlay Covers").exists(), "covers skipped");
        check(summary.files == 5, "five English resources copied, got " + summary.files);
        check(AnilBundles.canonicalSha256(Files.readAllBytes(new File(prepared, AnilBundles.BASE).toPath()), false)
                .equals(english.baseOutputCanonicalSha256), "English base prepared like the PC");
        AnilPreparation.Prepared record = AnilPreparation.Prepared.read(prepared);
        check(record.edition.equals("en-4.0.2") && record.language.equals("en")
                && record.saveFolder.equals("indigo-anil-en"), "record names the English edition");

        File spanishOnly = new File(work, "games/anil-en-refused");
        expectFailure(() -> new AnilPreparation(spanish, profile()).prepare(AnilPreparation.directory(source),
                spanishOnly, null), "English copy refused where only Spanish is supported");
        check(!spanishOnly.exists(), "refused English copy leaves nothing");

        File old = new File(work, "games/old-record");
        put(old, AnilPreparation.MARKER, "{\n  \"schema\": \"indigo.anil.prepared.v2\",\n  \"launchable\": true\n}\n");
        check(AnilPreparation.Prepared.read(old) == AnilPreparation.Prepared.DEFAULT, "older record reads as Spanish");
        put(old, AnilPreparation.MARKER, "{\"edition\": \"en-4.0.2\", \"language\": \"en\", \"saveFolder\": \"../x\"}");
        check(AnilPreparation.Prepared.read(old) == AnilPreparation.Prepared.DEFAULT, "odd save folder ignored");
        check(AnilPreparation.Prepared.read(new File(work, "games/none")) == AnilPreparation.Prepared.DEFAULT,
                "no copy reads as Spanish");
    }

    /**
     * Windows tar.exe and the Explorer write names with accents in CP437
     * without the UTF-8 flag; macOS and Linux tools write UTF-8 without it.
     * Both must import, and a damaged ZIP must give a clear refusal.
     */
    private static void legacyZip(File work, File game, AnilPreparation preparation) throws Exception {
        File zip = new File(work, "legacy.zip");
        String top = game.getName() + "/";
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip), StandardCharsets.ISO_8859_1)) {
            // ISO-8859-1 writes each char as one raw byte and leaves the UTF-8 flag off.
            Files.walk(game.toPath()).filter(Files::isRegularFile).sorted().forEach(path -> {
                try {
                    out.putNextEntry(new ZipEntry(top + game.toPath().relativize(path).toString().replace('\\', '/')));
                    Files.copy(path, out);
                    out.closeEntry();
                } catch (IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
            });
            rawEntry(out, top, new byte[]{'P', 'l', 'u', 'g', 'i', 'n', 's', '/', 'M', 'e', 'n', (byte) 0xA3, '/', 'a', '.', 'r', 'b'}, "src");
            rawEntry(out, top, concat("Graphics/Pictures/pok".getBytes(StandardCharsets.US_ASCII), new byte[]{(byte) 0x82},
                    "ball.png".getBytes(StandardCharsets.US_ASCII)), "cp437");
            rawEntry(out, top, "Graphics/Pictures/añil.png".getBytes(StandardCharsets.UTF_8), "utf8");
        }
        File prepared = new File(work, "games/anil-legacy");
        AnilPreparation.Summary summary = preparation.prepare(
                AnilPreparation.zip(() -> new java.io.FileInputStream(zip)), prepared, null);
        check(summary.files == 9, "legacy ZIP copies nine resources, got " + summary.files);
        check(new File(prepared, "Graphics/Pictures/pokéball.png").isFile(), "CP437 name decoded");
        check(new File(prepared, "Graphics/Pictures/añil.png").isFile(), "unflagged UTF-8 name decoded");
        check(!new File(prepared, "Plugins").exists(), "legacy plugin sources skipped");

        byte[] whole = Files.readAllBytes(zip.toPath());
        File damaged = new File(work, "damaged.zip");
        Files.write(damaged.toPath(), java.util.Arrays.copyOf(whole, whole.length / 2));
        File refused = new File(work, "games/anil-damaged");
        try {
            preparation.prepare(AnilPreparation.zip(() -> new java.io.FileInputStream(damaged)), refused, null);
            throw new AssertionError("damaged ZIP accepted");
        } catch (AnilBundles.PreparationException expected) {
            check(expected.getMessage().contains("ZIP"), "damaged ZIP refused with a clear message");
        }
        check(!refused.exists() && !new File(work, "games/.anil-damaged.preparing").exists(), "damaged ZIP leaves nothing");
    }

    /**
     * Android keeps app files under /data/user/0, a link to /data/data. Files
     * there are not links themselves and must be deleted; links inside a tree
     * are removed without touching what they point to.
     */
    private static void symlinkedStorage(File work, File game, AnilPreparation preparation) throws Exception {
        File real = new File(work, "real");
        check(real.mkdirs(), "real storage created");
        File link = new File(work, "link");
        Files.createSymbolicLink(link.toPath(), real.toPath());
        File outside = new File(work, "outside");
        put(outside, "keep.txt", "keep");

        File tree = new File(link, "games/old");
        put(tree, "Graphics/a.png", "png");
        Files.createSymbolicLink(new File(tree, "escape").toPath(), outside.toPath());
        check(AnilPreparation.isSymlink(link), "the storage link is a link");
        check(!AnilPreparation.isSymlink(tree), "a folder under a linked path is not a link");
        AnilPreparation.deleteTree(tree);
        check(!new File(real, "games/old").exists(), "tree under a linked path deleted");
        check(new File(outside, "keep.txt").isFile(), "link target left alone");

        // A staging folder left by an interrupted import is cleared on the next try.
        put(new File(link, "games"), ".anil.preparing/Audio/x.ogg", "ogg");
        File prepared = new File(link, "games/anil");
        preparation.prepare(AnilPreparation.directory(game), prepared, null);
        check(new File(prepared, AnilBundles.BASE).isFile(), "prepared over a leftover staging folder");
        check(!new File(real, "games/.anil.preparing").exists(), "leftover staging folder removed");
    }

    private static void zipNameTable() {
        java.nio.charset.Charset jdk;
        try {
            jdk = java.nio.charset.Charset.forName("IBM437");
        } catch (RuntimeException unavailable) {
            return;
        }
        byte[] high = new byte[128];
        for (int i = 0; i < high.length; i++) high[i] = (byte) (0x80 + i);
        check(ZipNames.cp437(high).equals(new String(high, jdk)), "CP437 table matches the JDK");
        check(ZipNames.decode("Menú".getBytes(StandardCharsets.UTF_8)).equals("Menú"), "valid UTF-8 kept");
    }

    private static void rawEntry(ZipOutputStream out, String top, byte[] name, String content) throws IOException {
        out.putNextEntry(new ZipEntry(top + new String(name, StandardCharsets.ISO_8859_1)));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    private static byte[] concat(byte[]... parts) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }

    /** An update brings a new profile to a copy prepared by an older version. */
    private static void refreshedProfile(File prepared) throws Exception {
        check(AnilPreparation.refreshProfile(prepared, profile()) == 0, "same profile leaves the copy alone");
        AnilPreparation.Profile newer = profile();
        newer.androidRb = "# android, seconds".getBytes(StandardCharsets.UTF_8);
        check(AnilPreparation.refreshProfile(prepared, newer) == 1, "only the changed file is rewritten");
        check(new String(Files.readAllBytes(new File(prepared, "indigo-android.rb").toPath()), StandardCharsets.UTF_8)
                .equals("# android, seconds"), "new profile in place");
        check(!new File(prepared, ".indigo-android.rb.new").exists(), "no temporary file left");
        new File(prepared, "indigo-ruby/socket.rb").delete();
        check(AnilPreparation.refreshProfile(prepared, newer) == 1, "missing file restored");
        check(new File(prepared, "indigo-ruby/socket.rb").isFile(), "socket.rb back");
        check(AnilPreparation.refreshProfile(prepared, profile()) == 1, "back to the older profile");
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
