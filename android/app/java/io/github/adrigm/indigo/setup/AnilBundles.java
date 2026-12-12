// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import io.github.adrigm.indigo.display.Lang;
import io.github.adrigm.indigo.setup.RubyMarshal.RArray;
import io.github.adrigm.indigo.setup.RubyMarshal.RHash;
import io.github.adrigm.indigo.setup.RubyMarshal.Str;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Removes the desktop updater and Discord from the two script bundles of the
 * user's copy of Añil, as tools/anil/prepare_bundles.rb does on the PC.
 *
 * <p>The bundle lock lists the supported editions: the Spanish download and
 * the fan translation into English, each with its own hashes. Inputs are
 * accepted only with the exact SHA-256 of one edition. The
 * result is checked against a canonical digest computed once from the PC
 * transformer: the bundles with every script inflated, written with Marshal.
 * Nothing in the bundles is evaluated.
 */
public final class AnilBundles {
    public static final String BASE = "Data/Scripts.rxdata";
    public static final String PLUGINS = "Data/PluginScripts.rxdata";

    private AnilBundles() {}

    /** One supported edition of the game, as tools/anil/bundle-lock.json pins it. */
    public static final class Lock {
        public String id = "es-4.14";
        public String label = "Pokémon Añil v4.14";
        /** The language the edition's own texts are written in: es or en. */
        public String language = "es";
        /** Folder under files/saves that keeps this edition's saves apart. */
        public String saveFolder = "indigo-anil";
        public String baseSha256;
        public int baseEntries;
        public String pluginsSha256;
        public int pluginEntries;
        public List<String> excludedPlugins = new ArrayList<>();
        /** Canonical digests of the PC transformer's output; empty skips the check (tests only). */
        public String baseOutputCanonicalSha256 = "";
        public String pluginsOutputCanonicalSha256 = "";
    }

    public static final class Result {
        public final byte[] base;
        public final byte[] plugins;
        public final String baseCanonicalSha256;
        public final String pluginsCanonicalSha256;

        Result(byte[] base, byte[] plugins, String baseCanonical, String pluginsCanonical) {
            this.base = base;
            this.plugins = plugins;
            this.baseCanonicalSha256 = baseCanonical;
            this.pluginsCanonicalSha256 = pluginsCanonical;
        }
    }

    public static final class PreparationException extends Exception {
        PreparationException(String message) { super(message); }
        PreparationException(String message, Throwable cause) { super(message, cause); }
    }

    private static final List<Pattern> UPDATER = Arrays.asList(
            Pattern.compile("^\\s*PokeUpdater\\.check_for_updates\\(\\).*$"),
            Pattern.compile("^\\s*cmd_update\\s*=\\s*-1\\s*$"),
            // The English edition ships this line commented out in Multi Save.
            Pattern.compile("^\\s*#?\\s*commands\\[cmd_update\\s*=\\s*commands\\.length\\].*PokeUpdater.*$"),
            Pattern.compile("^\\s*when cmd_update\\s*$"),
            Pattern.compile("^\\s*PokeUpdater\\.validate_game_version_and_update\\(true\\).*$"));
    private static final List<Pattern> TITLE_DISCORD = Arrays.asList(Pattern.compile(
            "^\\s*\\$DiscordRPC&\\.start_rich_presence\\s+if\\s+\\$DiscordRPC\\s+&&\\s+!\\$joiplay\\s*$"));
    private static final Pattern FORBIDDEN = Pattern.compile(
            "PokeUpdater|\\$DiscordRPC|DiscordAPI_XP|DiscordAPI\\.new|\\bcmd_update\\b");
    private static final String MULTI_SAVE = "Multi Save";
    private static final String TITLE = "Pantalla de Título Animada";
    private static final String TITLE_INTRO = "[000] Scripts/Scene Intro.rb";

    /** The edition whose exact input hashes these bundles have. */
    public static Lock edition(List<Lock> editions, byte[] baseBytes, byte[] pluginBytes)
            throws PreparationException {
        String base = sha256(baseBytes);
        String plugins = sha256(pluginBytes);
        for (Lock lock : editions)
            if (lock.baseSha256.equals(base) && lock.pluginsSha256.equals(plugins)) return lock;
        throw new PreparationException(unsupported());
    }

    static String unsupported() {
        return Lang.t("Esta copia del juego no es compatible. Indigo funciona con la descarga de Pokémon Añil v4.14 "
                        + "(versión interna 4.1.1) o con Pokémon Indigo 4.0.2 EN-6, la traducción al inglés.",
                "This copy of the game is not supported. Indigo works with Pokémon Indigo 4.0.2 EN-6, the English "
                        + "translation, or with the Pokémon Añil v4.14 download (internal version 4.1.1).");
    }

    public static Result transform(byte[] baseBytes, byte[] pluginBytes, Lock lock)
            throws PreparationException {
        if (!sha256(baseBytes).equals(lock.baseSha256) || !sha256(pluginBytes).equals(lock.pluginsSha256))
            throw new PreparationException(unsupported());
        RArray base = list(load(baseBytes));
        RArray plugins = list(load(pluginBytes));
        RArray originalBase = list(load(baseBytes));
        RArray originalPlugins = list(load(pluginBytes));
        for (Object entry : base) requireScriptEntry(entry);
        for (Object entry : plugins) requirePluginEntry(entry);
        check(base.size() == lock.baseEntries, "Base entry count changed.");
        check(plugins.size() == lock.pluginEntries, "Plugin entry count changed.");

        RArray load = null;
        for (Object entry : base)
            if (str(entry, 1).is("UI_Load")) {
                check(load == null, "Expected one UI_Load script.");
                load = (RArray) entry;
            }
        check(load != null, "Expected one UI_Load script.");
        load.set(2, Str.binary(deflate(removeLines(inflate(str(load, 2).bytes), UPDATER))));

        RArray multi = unique(plugins, MULTI_SAVE);
        RArray multiScripts = (RArray) multi.get(2);
        check(multiScripts.size() == 1 && str(multiScripts.get(0), 0).is("Multi Save.rb"),
                "Expected one Multi Save script.");
        RArray multiScript = (RArray) multiScripts.get(0);
        multiScript.set(1, Str.binary(deflate(removeLines(inflate(str(multiScript, 1).bytes), UPDATER))));

        RArray title = unique(plugins, TITLE);
        RArray intro = null;
        for (Object script : (RArray) title.get(2))
            if (str(script, 0).is(TITLE_INTRO)) {
                check(intro == null, "Expected one animated title intro script.");
                intro = (RArray) script;
            }
        check(intro != null, "Expected one animated title intro script.");
        intro.set(1, Str.binary(deflate(removeLines(inflate(str(intro, 1).bytes), TITLE_DISCORD))));

        for (String name : lock.excludedPlugins) unique(plugins, name);
        plugins.removeIf(entry -> lock.excludedPlugins.contains(str(entry, 0).utf8()));
        List<String> expected = new ArrayList<>();
        for (Object entry : originalPlugins) {
            String name = str(entry, 0).utf8();
            if (!lock.excludedPlugins.contains(name)) expected.add(name);
        }
        List<String> actual = new ArrayList<>();
        for (Object entry : plugins) actual.add(str(entry, 0).utf8());
        check(actual.equals(expected), "Plugin order changed.");

        for (Object entry : base) forbidden(inflate(str(entry, 2).bytes));
        for (Object entry : plugins)
            for (Object script : (RArray) ((RArray) entry).get(2)) forbidden(inflate(str(script, 1).bytes));

        byte[] baseOut = dump(base);
        byte[] pluginsOut = dump(plugins);
        String baseCanonical = canonicalSha256(baseOut, false);
        String pluginsCanonical = canonicalSha256(pluginsOut, true);
        if (!lock.baseOutputCanonicalSha256.isEmpty())
            check(baseCanonical.equals(lock.baseOutputCanonicalSha256), "Prepared base scripts differ from the reference.");
        if (!lock.pluginsOutputCanonicalSha256.isEmpty())
            check(pluginsCanonical.equals(lock.pluginsOutputCanonicalSha256), "Prepared plugins differ from the reference.");
        // Unchanged entries must still match their originals after the round trip.
        check(Arrays.equals(canonicalEntries(originalBase), canonicalEntries(base)),
                "Unrelated base script changed.");
        return new Result(baseOut, pluginsOut, baseCanonical, pluginsCanonical);
    }

    /**
     * SHA-256 of a bundle with every script blob inflated and the whole
     * structure written again with Marshal. tools/anil/canonical_digest.rb
     * computes the same value in Ruby.
     */
    public static String canonicalSha256(byte[] bundle, boolean plugins) throws PreparationException {
        RArray entries = list(load(bundle));
        for (Object entry : entries) {
            if (plugins) {
                requirePluginEntry(entry);
                for (Object script : (RArray) ((RArray) entry).get(2))
                    ((RArray) script).set(1, Str.binary(inflate(str(script, 1).bytes)));
            } else {
                requireScriptEntry(entry);
                ((RArray) entry).set(2, Str.binary(inflate(str(entry, 2).bytes)));
            }
        }
        return sha256(dump(entries));
    }

    // ------------------------------------------------------------- helpers

    private static byte[] canonicalEntries(RArray base) throws PreparationException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Object entry : base) {
            if (str(entry, 1).is("UI_Load")) continue;
            byte[] code = inflate(str(entry, 2).bytes);
            out.write(code, 0, code.length);
            out.write(0);
        }
        return out.toByteArray();
    }

    static byte[] removeLines(byte[] code, List<Pattern> patterns) throws PreparationException {
        // ISO-8859-1 maps bytes one to one, so the text round-trips exactly.
        List<String> lines = splitLines(new String(code, StandardCharsets.ISO_8859_1));
        for (Pattern pattern : patterns) {
            int matches = 0;
            for (String line : lines) if (pattern.matcher(line).find()) matches++;
            check(matches == 1, "Expected exactly one patch anchor, found " + matches + ".");
            lines.removeIf(line -> pattern.matcher(line).find());
        }
        return String.join("", lines).getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Ruby's String#lines: each line keeps its trailing "\n". */
    static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++)
            if (text.charAt(i) == '\n') {
                lines.add(text.substring(start, i + 1));
                start = i + 1;
            }
        if (start < text.length()) lines.add(text.substring(start));
        return lines;
    }

    private static void forbidden(byte[] code) throws PreparationException {
        check(!FORBIDDEN.matcher(new String(code, StandardCharsets.ISO_8859_1)).find(),
                "Desktop integration reference remains in an executable bundle.");
    }

    private static RArray unique(RArray plugins, String name) throws PreparationException {
        RArray found = null;
        for (Object entry : plugins)
            if (str(entry, 0).is(name)) {
                check(found == null, "Expected one plugin: " + name + ".");
                found = (RArray) entry;
            }
        check(found != null, "Expected one plugin: " + name + ".");
        return found;
    }

    private static void requireScriptEntry(Object entry) throws PreparationException {
        check(entry instanceof RArray && ((RArray) entry).size() == 3
                && ((RArray) entry).get(0) instanceof Long && ((RArray) entry).get(1) instanceof Str
                && ((RArray) entry).get(2) instanceof Str, "Unexpected base script structure.");
    }

    private static void requirePluginEntry(Object entry) throws PreparationException {
        boolean ok = entry instanceof RArray && ((RArray) entry).size() == 3
                && ((RArray) entry).get(0) instanceof Str && ((RArray) entry).get(1) instanceof RHash
                && ((RArray) entry).get(2) instanceof RArray;
        if (ok)
            for (Object script : (RArray) ((RArray) entry).get(2))
                ok &= script instanceof RArray && ((RArray) script).size() == 2
                        && ((RArray) script).get(0) instanceof Str && ((RArray) script).get(1) instanceof Str;
        check(ok, "Unexpected plugin structure.");
    }

    private static Str str(Object entry, int index) {
        return (Str) ((RArray) entry).get(index);
    }

    private static RArray list(Object value) throws PreparationException {
        check(value instanceof RArray, "A script bundle must be an Array.");
        return (RArray) value;
    }

    private static Object load(byte[] bytes) throws PreparationException {
        try {
            return RubyMarshal.load(bytes);
        } catch (RubyMarshal.FormatException error) {
            throw new PreparationException("Unreadable script bundle: " + error.getMessage());
        }
    }

    private static byte[] dump(Object value) throws PreparationException {
        try {
            return RubyMarshal.dump(value);
        } catch (RubyMarshal.FormatException error) {
            throw new PreparationException("Cannot write script bundle: " + error.getMessage());
        }
    }

    static byte[] inflate(byte[] data) throws PreparationException {
        Inflater inflater = new Inflater();
        inflater.setInput(data);
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 4);
        byte[] buffer = new byte[64 * 1024];
        try {
            while (!inflater.finished()) {
                int count = inflater.inflate(buffer);
                if (count == 0 && !inflater.finished() && (inflater.needsInput() || inflater.needsDictionary()))
                    throw new PreparationException("Truncated compressed script.");
                out.write(buffer, 0, count);
                if (out.size() > 64 * 1024 * 1024) throw new PreparationException("Script too large.");
            }
            check(inflater.getRemaining() == 0, "Trailing data after a compressed script.");
        } catch (DataFormatException error) {
            throw new PreparationException("Invalid compressed script.");
        } finally {
            inflater.end();
        }
        return out.toByteArray();
    }

    static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length / 2 + 64);
        byte[] buffer = new byte[64 * 1024];
        while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();
        return out.toByteArray();
    }

    public static String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void check(boolean condition, String message) throws PreparationException {
        if (!condition) throw new PreparationException(message);
    }
}
