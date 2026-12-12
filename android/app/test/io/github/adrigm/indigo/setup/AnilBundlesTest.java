// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Properties;

/**
 * Plain-JVM checks for the Android preparation, run against the synthetic
 * fixtures from tools/anil/test_fixtures.rb, or with --real against a game
 * folder and the project's bundle lock.
 */
public final class AnilBundlesTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("--real")) {
            real(Paths.get(args[1]), Paths.get(args[2]));
            return;
        }
        Path fixtures = Paths.get(args[0]);
        roundTrips(fixtures.resolve("roundtrip"));
        AnilBundles.Lock lock = lock(fixtures.resolve("lock.properties"));
        byte[] base = Files.readAllBytes(fixtures.resolve("Scripts.rxdata"));
        byte[] plugins = Files.readAllBytes(fixtures.resolve("PluginScripts.rxdata"));

        AnilBundles.Result result = AnilBundles.transform(base, plugins, lock);
        check(result.baseCanonicalSha256.equals(lock.baseOutputCanonicalSha256), "base matches the Ruby transformer");
        check(result.pluginsCanonicalSha256.equals(lock.pluginsOutputCanonicalSha256), "plugins match the Ruby transformer");
        check(!new String(result.plugins, StandardCharsets.ISO_8859_1).contains("Discord Rich Presence API"),
                "excluded plugin removed");

        byte[] tampered = base.clone();
        tampered[tampered.length - 1] ^= 1;
        rejects(() -> AnilBundles.transform(tampered, plugins, lock), "modified input rejected");
        AnilBundles.Lock wrong = lock(fixtures.resolve("lock.properties"));
        wrong.pluginsOutputCanonicalSha256 = "0".repeat(64);
        rejects(() -> AnilBundles.transform(base, plugins, wrong), "different output rejected");

        english(fixtures, lock, base, plugins);

        byte[] missing = AnilBundles.removeLines("a\nwhen cmd_update\nb".getBytes(StandardCharsets.ISO_8859_1),
                Arrays.asList(java.util.regex.Pattern.compile("^\\s*when cmd_update\\s*$")));
        check(new String(missing, StandardCharsets.ISO_8859_1).equals("a\nb"), "line removal keeps the rest");
        rejects(() -> AnilBundles.removeLines("a\n".getBytes(StandardCharsets.ISO_8859_1),
                Arrays.asList(java.util.regex.Pattern.compile("^when$"))), "missing anchor rejected");
        System.out.println("AnilBundlesTest: " + assertions + " assertions passed (synthetic data only)");
    }

    /**
     * The English edition: its own hashes, the updater's menu line commented
     * out in Multi Save, and no battle AI plugin. The hashes pick the edition.
     */
    private static void english(Path fixtures, AnilBundles.Lock spanish, byte[] spanishBase, byte[] spanishPlugins)
            throws Exception {
        AnilBundles.Lock english = lock(fixtures.resolve("en/lock.properties"));
        byte[] base = Files.readAllBytes(fixtures.resolve("en/Scripts.rxdata"));
        byte[] plugins = Files.readAllBytes(fixtures.resolve("en/PluginScripts.rxdata"));
        check(english.language.equals("en") && english.saveFolder.equals("indigo-anil-en"), "English lock fields");
        java.util.List<AnilBundles.Lock> both = Arrays.asList(spanish, english);
        check(AnilBundles.edition(both, base, plugins) == english, "English bundles pick the English edition");
        check(AnilBundles.edition(both, spanishBase, spanishPlugins) == spanish, "Spanish bundles pick the Spanish edition");
        rejects(() -> AnilBundles.edition(both, spanishBase, plugins), "mixed editions rejected");
        AnilBundles.Result result = AnilBundles.transform(base, plugins, english);
        check(result.baseCanonicalSha256.equals(english.baseOutputCanonicalSha256), "English base matches the Ruby transformer");
        check(result.pluginsCanonicalSha256.equals(english.pluginsOutputCanonicalSha256),
                "English plugins match the Ruby transformer");
        String text = new String(RubyMarshal.dump(RubyMarshal.load(result.plugins)), StandardCharsets.ISO_8859_1);
        check(!text.contains("Pokemon Essentials Game Updater"), "English updater removed");
        rejects(() -> AnilBundles.transform(base, plugins, spanish), "English bundles refused by the Spanish lock");
    }

    /** Checks the user's own copy without writing anything; prints digests only. */
    private static void real(Path game, Path lockFile) throws Exception {
        AnilBundles.Lock lock = lock(lockFile);
        byte[] base = Files.readAllBytes(game.resolve(AnilBundles.BASE));
        byte[] plugins = Files.readAllBytes(game.resolve(AnilBundles.PLUGINS));
        check(Arrays.equals(base, RubyMarshal.dump(RubyMarshal.load(base))), "real base round trip");
        check(Arrays.equals(plugins, RubyMarshal.dump(RubyMarshal.load(plugins))), "real plugins round trip");
        AnilBundles.Result result = AnilBundles.transform(base, plugins, lock);
        System.out.println("base canonical " + result.baseCanonicalSha256);
        System.out.println("plugins canonical " + result.pluginsCanonicalSha256);
        System.out.println("AnilBundlesTest --real: " + assertions + " assertions passed; output matches the reference");
    }

    private static void roundTrips(Path directory) throws Exception {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.bin")) {
            for (Path file : files) {
                byte[] original = Files.readAllBytes(file);
                byte[] again = RubyMarshal.dump(RubyMarshal.load(original));
                check(Arrays.equals(original, again), "Marshal round trip " + file.getFileName());
            }
        }
    }

    static AnilBundles.Lock lock(Path file) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        AnilBundles.Lock lock = new AnilBundles.Lock();
        lock.id = properties.getProperty("id", lock.id);
        lock.language = properties.getProperty("language", lock.language);
        lock.saveFolder = properties.getProperty("saveFolder", lock.saveFolder);
        lock.baseSha256 = properties.getProperty("baseSha256");
        lock.baseEntries = Integer.parseInt(properties.getProperty("baseEntries"));
        lock.pluginsSha256 = properties.getProperty("pluginsSha256");
        lock.pluginEntries = Integer.parseInt(properties.getProperty("pluginEntries"));
        lock.excludedPlugins = Arrays.asList(properties.getProperty("excludedPlugins").split("\\|"));
        lock.baseOutputCanonicalSha256 = properties.getProperty("baseOutputCanonicalSha256", "");
        lock.pluginsOutputCanonicalSha256 = properties.getProperty("pluginsOutputCanonicalSha256", "");
        return lock;
    }

    interface Action { void run() throws Exception; }

    private static void rejects(Action action, String name) throws Exception {
        try {
            action.run();
        } catch (AnilBundles.PreparationException expected) {
            check(true, name);
            return;
        }
        throw new AssertionError("Expected rejection: " + name);
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        assertions++;
    }
}
