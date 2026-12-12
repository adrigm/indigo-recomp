// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.setup;

import io.github.adrigm.indigo.display.Lang;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the private, launchable copy of Añil inside the app from the user's
 * own distribution, as tools/prepare-anil.ps1 does on the PC.
 *
 * <p>Only game resources are copied: audio, graphics, fonts, data tables and
 * maps, and the soundfont. Executables, the original updater, Discord, saves
 * and loose script sources are skipped. The two script bundles are rewritten
 * by {@link AnilBundles}. The source is read once, in any order, so a folder
 * picked with the system file picker and a streamed ZIP behave the same.
 */
public final class AnilPreparation {
    public static final String MARKER = "indigo-prepared.json";

    /** One file of the source, with its path inside the source (forward slashes). */
    public interface Entry {
        String path();
        long size();
        InputStream open() throws IOException;
    }

    /** Receives the source files one at a time. */
    public interface Source {
        void forEach(EntryConsumer consumer) throws IOException, AnilBundles.PreparationException;
    }

    public interface EntryConsumer {
        void accept(Entry entry) throws IOException, AnilBundles.PreparationException;
    }

    public interface Progress {
        /** Called on the preparing thread; return false to cancel. */
        boolean update(long copiedBytes, int copiedFiles, String currentPath);
    }

    /** Files that the Android profile adds, with their content. */
    public static final class Profile {
        public byte[] mkxpJson;
        public byte[] androidRb;
        public byte[] socketRb;
        public byte[] ipaddrRb;
        public String appVersion = "";
    }

    public static final class Summary {
        public int files;
        public long bytes;
        public int skipped;
        /** The edition the source turned out to be. */
        public AnilBundles.Lock edition;
    }

    /** What a prepared copy's record says about the edition it holds. */
    public static final class Prepared {
        public final String edition;
        public final String language;
        public final String saveFolder;

        Prepared(String edition, String language, String saveFolder) {
            this.edition = edition;
            this.language = language;
            this.saveFolder = saveFolder;
        }

        /** The Spanish edition, which copies prepared before 0.4 hold. */
        public static final Prepared DEFAULT = new Prepared("es-4.14", "es", "indigo-anil");

        /**
         * Reads the record of a prepared copy. A missing or older record, or a
         * value out of shape, gives the Spanish edition and its save folder.
         */
        public static Prepared read(File folder) {
            File marker = new File(folder, MARKER);
            if (!marker.isFile() || marker.length() > 64 * 1024) return DEFAULT;
            String text;
            try {
                text = new String(readFile(marker), StandardCharsets.UTF_8);
            } catch (IOException unreadable) {
                return DEFAULT;
            }
            String edition = field(text, "edition", "[a-z0-9.-]{1,32}");
            String language = field(text, "language", "[a-z]{2}");
            String saveFolder = field(text, "saveFolder", "[a-z0-9-]{1,40}");
            if (edition == null || language == null || saveFolder == null) return DEFAULT;
            return new Prepared(edition, language, saveFolder);
        }

        private static String field(String json, String name, String shape) {
            Matcher match = Pattern.compile("\"" + name + "\"\\s*:\\s*\"(" + shape + ")\"").matcher(json);
            return match.find() ? match.group(1) : null;
        }
    }

    /** A folder on a normal file system, for tests and for already-imported copies. */
    public static Source directory(File root) {
        return consumer -> walk(root, "", consumer);
    }

    private static void walk(File folder, String prefix, EntryConsumer consumer)
            throws IOException, AnilBundles.PreparationException {
        File[] children = folder.listFiles();
        if (children == null) return;
        Arrays.sort(children);
        for (File child : children) {
            if (isSymlink(child)) continue;
            String path = prefix + child.getName();
            if (child.isDirectory()) {
                walk(child, path + "/", consumer);
            } else if (child.isFile()) {
                consumer.accept(new Entry() {
                    public String path() { return path; }
                    public long size() { return child.length(); }
                    public InputStream open() throws IOException { return new java.io.FileInputStream(child); }
                });
            }
        }
    }

    /**
     * A ZIP read as a stream, such as one opened with the system file picker.
     * Names without the UTF-8 flag are decoded by {@link ZipNames}, so a ZIP
     * made by Windows tar.exe or the Explorer reads as well as any other.
     */
    public static Source zip(StreamOpener opener) {
        return consumer -> {
            ZipTail tail = new ZipTail(opener.open());
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    new java.io.BufferedInputStream(tail, 1 << 16), ZipNames.CHARSET)) {
                java.util.zip.ZipEntry entry;
                while (true) {
                    entry = nextEntry(zip);
                    if (entry == null) {
                        // The reader also stops quietly where a cut-off download ends,
                        // so only the end record that closes every ZIP proves it is whole.
                        if (!tail.endsWithEndRecord()) throw damagedZip(null);
                        break;
                    }
                    if (entry.isDirectory()) continue;
                    String path = entry.getName();
                    long size = entry.getSize();
                    InputStream body = new java.io.FilterInputStream(zip) {
                        @Override public int read() throws IOException {
                            try { return super.read(); } catch (IOException error) { throw new DamagedZip(error); }
                        }
                        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                            try { return super.read(buffer, offset, length); }
                            catch (IOException error) { throw new DamagedZip(error); }
                        }
                        @Override public void close() { /* the ZIP stream stays open */ }
                    };
                    try {
                        consumer.accept(new Entry() {
                            public String path() { return path; }
                            public long size() { return size; }
                            public InputStream open() { return body; }
                        });
                    } catch (DamagedZip damaged) {
                        throw damagedZip(damaged.getCause());
                    }
                }
            }
        };
    }

    /**
     * Remembers the last bytes of the ZIP read through it, enough to hold the
     * end-of-central-directory record with the longest comment.
     */
    private static final class ZipTail extends java.io.FilterInputStream {
        private static final int END_RECORD = 22;
        private final byte[] ring = new byte[END_RECORD + 0xFFFF];
        private long total;

        ZipTail(InputStream in) { super(in); }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value >= 0) keep(new byte[]{(byte) value}, 0, 1);
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0) keep(buffer, offset, count);
            return count;
        }

        @Override public long skip(long count) throws IOException {
            byte[] buffer = new byte[(int) Math.min(count, 1 << 16)];
            int read = read(buffer, 0, buffer.length);
            return Math.max(read, 0);
        }

        private void keep(byte[] buffer, int offset, int count) {
            if (count > ring.length) {
                offset += count - ring.length;
                total += count - ring.length;
                count = ring.length;
            }
            while (count > 0) {
                int at = (int) (total % ring.length);
                int chunk = Math.min(count, ring.length - at);
                System.arraycopy(buffer, offset, ring, at, chunk);
                offset += chunk;
                count -= chunk;
                total += chunk;
            }
        }

        /** Reads the rest of the stream and looks for the end record that closes the archive. */
        boolean endsWithEndRecord() {
            byte[] buffer = new byte[1 << 16];
            try {
                while (read(buffer, 0, buffer.length) >= 0) { /* drain the central directory */ }
            } catch (IOException error) {
                return false;
            }
            int length = (int) Math.min(total, ring.length);
            byte[] end = new byte[length];
            for (int i = 0; i < length; i++) end[i] = ring[(int) ((total - length + i) % ring.length)];
            for (int at = length - END_RECORD; at >= 0; at--) {
                if (end[at] != 'P' || end[at + 1] != 'K' || end[at + 2] != 5 || end[at + 3] != 6) continue;
                int comment = (end[at + 20] & 0xFF) | (end[at + 21] & 0xFF) << 8;
                if (at + END_RECORD + comment == length) return true;
            }
            return false;
        }
    }

    /** A read from the ZIP failed, as opposed to a write to the prepared copy. */
    private static final class DamagedZip extends IOException {
        DamagedZip(IOException cause) { super(cause.getMessage(), cause); }
    }

    private static AnilBundles.PreparationException damagedZip(Throwable cause) {
        return new AnilBundles.PreparationException(
                Lang.t("No se puede leer el ZIP: puede estar incompleto o dañado. Vuelve a crearlo o elige la carpeta del juego.", "Cannot read the ZIP: it may be incomplete or damaged. Download or create it again, or choose the game's folder."),
                cause);
    }

    private static java.util.zip.ZipEntry nextEntry(java.util.zip.ZipInputStream zip)
            throws IOException, AnilBundles.PreparationException {
        try {
            return zip.getNextEntry();
        } catch (IOException | IllegalArgumentException damaged) {
            throw damagedZip(damaged);
        }
    }

    public interface StreamOpener {
        InputStream open() throws IOException;
    }

    static final Set<String> DATA_NAMES = lower(Arrays.asList(
            "Actors.rxdata", "Animations.rxdata", "Armors.rxdata", "Classes.rxdata", "CommonEvents.rxdata",
            "Enemies.rxdata", "Items.rxdata", "MapInfos.rxdata", "PkmnAnimations.rxdata", "Skills.rxdata",
            "States.rxdata", "System.rxdata", "Tilesets.rxdata", "Troops.rxdata", "Weapons.rxdata",
            "abilities.dat", "berry_plants.dat", "dungeon_parameters.dat", "dungeon_tilesets.dat", "encounters.dat",
            "items.dat", "map_connections.dat", "map_metadata.dat", "messages_core.dat", "messages_game.dat",
            "metadata.dat", "move2anim.dat", "moves.dat", "phone.dat", "player_metadata.dat", "regional_dexes.dat",
            "ribbons.dat", "species_metrics.dat", "species.dat", "town_map.dat", "trainer_lists.dat",
            "trainer_types.dat", "trainers.dat", "types.dat"));
    private static final Set<String> AUDIO = lower(Arrays.asList(".ogg", ".wav", ".mp3", ".mid", ".midi", ".flac", ".opus"));
    private static final Set<String> GRAPHICS = lower(Arrays.asList(".png", ".jpg", ".jpeg", ".bmp", ".gif"));
    private static final Set<String> FONTS = lower(Arrays.asList(".ttf", ".otf"));
    private static final Pattern MAP = Pattern.compile("Map[0-9]{3}\\.rxdata");
    /** Translations, such as messages_english_game.dat in the English edition. */
    private static final Pattern MESSAGES = Pattern.compile("messages_[a-z]+_(?:core|game)\\.dat");
    private static final Set<String> ROOTS = new HashSet<>(Arrays.asList("audio", "graphics", "fonts", "data"));
    private static final long BUNDLE_LIMIT = 64L * 1024 * 1024;

    private final List<AnilBundles.Lock> editions;
    private final Profile profile;

    /** Accepts any of {@code editions}; the bundles' hashes pick one. */
    public AnilPreparation(List<AnilBundles.Lock> editions, Profile profile) {
        this.editions = new ArrayList<>(editions);
        this.profile = profile;
    }

    public AnilPreparation(AnilBundles.Lock lock, Profile profile) {
        this(Collections.singletonList(lock), profile);
    }

    /**
     * Prepares {@code source} into {@code destination}, which must not exist.
     * Work happens in a sibling staging folder that is renamed at the end, so
     * an interrupted preparation never leaves a half-prepared game behind.
     */
    public Summary prepare(Source source, File destination, Progress progress)
            throws IOException, AnilBundles.PreparationException {
        if (destination.exists())
            throw new AnilBundles.PreparationException(Lang.t("Ya hay una copia preparada en ese destino.",
                    "There is already a prepared copy there."));
        File parent = destination.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs()))
            throw new IOException(Lang.t("No se puede crear la carpeta de juegos.", "Cannot create the games folder."));
        File staging = new File(parent, "." + destination.getName() + ".preparing");
        if (staging.exists()) deleteTree(staging);
        if (!staging.mkdirs()) throw new IOException(Lang.t("No se puede crear la carpeta temporal.",
                "Cannot create the temporary folder."));

        Summary summary = new Summary();
        byte[][] bundles = new byte[2][];
        String[] prefix = {null};
        try {
            source.forEach(entry -> {
                String relative = relativePath(entry.path(), prefix);
                if (relative == null) {
                    summary.skipped++;
                    return;
                }
                if (relative.equals(AnilBundles.BASE) || relative.equals(AnilBundles.PLUGINS)) {
                    bundles[relative.equals(AnilBundles.BASE) ? 0 : 1] = readLimited(entry);
                    return;
                }
                if (!allowed(relative)) {
                    summary.skipped++;
                    return;
                }
                File target = safeChild(staging, relative);
                File folder = target.getParentFile();
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException(Lang.t("No se puede crear ",
                        "Cannot create ") + folder);
                long written;
                try (InputStream in = entry.open(); OutputStream out = new FileOutputStream(target)) {
                    written = copy(in, out);
                }
                if (entry.size() >= 0 && written != entry.size())
                    throw new IOException(Lang.t("Copia incompleta: ", "Incomplete copy: ") + relative);
                summary.files++;
                summary.bytes += written;
                if (progress != null && !progress.update(summary.bytes, summary.files, relative))
                    throw new AnilBundles.PreparationException(Lang.t("Preparación cancelada.",
                            "Preparation cancelled."));
            });
            if (bundles[0] == null || bundles[1] == null)
                throw new AnilBundles.PreparationException(
                        Lang.t("No encuentro los scripts de Añil (Data/Scripts.rxdata). Elige la carpeta del juego o su ZIP.", "The game's scripts (Data/Scripts.rxdata) are not there. Choose the game's folder or its ZIP."));
            for (String required : Arrays.asList("Audio/", "Graphics/", "Fonts/"))
                if (!hasChild(staging, required))
                    throw new AnilBundles.PreparationException(Lang.t("Falta la carpeta ",
                            "The game's ") + required + Lang.t(" del juego.", " folder is missing."));

            AnilBundles.Lock lock = AnilBundles.edition(editions, bundles[0], bundles[1]);
            AnilBundles.Result result = AnilBundles.transform(bundles[0], bundles[1], lock);
            summary.edition = lock;
            write(staging, AnilBundles.BASE, result.base);
            write(staging, AnilBundles.PLUGINS, result.plugins);
            write(staging, "mkxp.json", profile.mkxpJson);
            write(staging, "indigo-android.rb", profile.androidRb);
            write(staging, "indigo-ruby/socket.rb", profile.socketRb);
            write(staging, "indigo-ruby/ipaddr.rb", profile.ipaddrRb);
            write(staging, "Game.ini", ("[Game]\nScripts=Data/Scripts.rxdata\nTitle=Pokemon Anil\n"
                    + "RTP1=\nRTP2=\nRTP3=\n").getBytes(StandardCharsets.UTF_8));
            write(staging, MARKER, manifest(summary, lock).getBytes(StandardCharsets.UTF_8));
            if (!staging.renameTo(destination))
                throw new IOException(Lang.t("No se pudo completar la copia preparada.",
                        "The prepared copy could not be completed."));
            return summary;
        } catch (IOException | AnilBundles.PreparationException | RuntimeException error) {
            deleteTree(staging);
            throw error;
        }
    }

    /**
     * Maps a source path to its path inside the game, or null when it lies
     * outside the game's resource folders. The first resource folder seen fixes
     * the source's top folder, such as "Pokemon Anil v4.14/" inside a ZIP.
     */
    static String relativePath(String path, String[] prefix) throws AnilBundles.PreparationException {
        String normalized = path.replace('\\', '/');
        while (normalized.startsWith("./")) normalized = normalized.substring(2);
        if (normalized.isEmpty() || normalized.endsWith("/") || normalized.startsWith("/"))
            return null;
        List<String> parts = Arrays.asList(normalized.split("/"));
        for (String part : parts)
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\0') >= 0)
                throw new AnilBundles.PreparationException(Lang.t("Nombre de archivo no admitido: ",
                        "File name not supported: ") + path);
        int root = -1;
        for (int i = 0; i < parts.size(); i++) {
            String lower = parts.get(i).toLowerCase(Locale.ROOT);
            if ((ROOTS.contains(lower) && i < parts.size() - 1)
                    || (lower.equals("soundfont.sf2") && i == parts.size() - 1)) {
                root = i;
                break;
            }
        }
        if (root < 0) return null;
        String top = String.join("/", parts.subList(0, root));
        if (prefix[0] == null) prefix[0] = top;
        else if (!prefix[0].equals(top)) return null;
        return String.join("/", parts.subList(root, parts.size()));
    }

    static boolean allowed(String relative) {
        int slash = relative.indexOf('/');
        String folder = slash < 0 ? "" : relative.substring(0, slash).toLowerCase(Locale.ROOT);
        String name = relative.substring(relative.lastIndexOf('/') + 1);
        String lowerName = name.toLowerCase(Locale.ROOT);
        int dot = lowerName.lastIndexOf('.');
        String extension = dot < 0 ? "" : lowerName.substring(dot);
        switch (folder) {
            case "audio": return AUDIO.contains(extension);
            case "graphics": return GRAPHICS.contains(extension);
            case "fonts": return FONTS.contains(extension);
            case "data":
                return relative.indexOf('/', slash + 1) < 0
                        && (DATA_NAMES.contains(lowerName) || MAP.matcher(name).matches()
                            || MESSAGES.matcher(lowerName).matches());
            default:
                return relative.equalsIgnoreCase("soundfont.sf2");
        }
    }

    private String manifest(Summary summary, AnilBundles.Lock lock) {
        return "{\n  \"schema\": \"indigo.anil.prepared.v2\",\n"
                + "  \"launchable\": true,\n"
                + "  \"profile\": \"anil-fixed-android\",\n"
                + "  \"preparedBy\": \"android\",\n"
                + "  \"edition\": \"" + lock.id + "\",\n"
                + "  \"language\": \"" + lock.language + "\",\n"
                + "  \"saveFolder\": \"" + lock.saveFolder + "\",\n"
                + "  \"appVersion\": \"" + profile.appVersion.replaceAll("[^0-9A-Za-z.+-]", "") + "\",\n"
                + "  \"baseSha256\": \"" + lock.baseSha256 + "\",\n"
                + "  \"pluginsSha256\": \"" + lock.pluginsSha256 + "\",\n"
                + "  \"fileCount\": " + summary.files + ",\n"
                + "  \"totalBytes\": " + summary.bytes + "\n}\n";
    }

    // ---------------------------------------------------------------- files

    private static byte[] readLimited(Entry entry) throws IOException, AnilBundles.PreparationException {
        if (entry.size() > BUNDLE_LIMIT) throw new AnilBundles.PreparationException(Lang.t("Bundle de scripts demasiado grande.", "Script bundle too large."));
        ByteArrayOutputStream out = new ByteArrayOutputStream(entry.size() > 0 ? (int) entry.size() : 1 << 20);
        try (InputStream in = entry.open()) {
            byte[] buffer = new byte[256 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) {
                out.write(buffer, 0, count);
                if (out.size() > BUNDLE_LIMIT)
                    throw new AnilBundles.PreparationException(Lang.t("Bundle de scripts demasiado grande.",
                            "Script bundle too large."));
            }
        }
        return out.toByteArray();
    }

    private static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[256 * 1024];
        long total = 0;
        int count;
        while ((count = in.read(buffer)) > 0) {
            out.write(buffer, 0, count);
            total += count;
        }
        return total;
    }

    /**
     * Brings a prepared copy's Android profile up to the app's. The copy keeps
     * the profile it was prepared with, and an update can change it (the clock
     * conversion of indigo-android.rb, for one). Only files that differ are
     * rewritten, each through a temporary file. Returns how many changed.
     */
    public static int refreshProfile(File prepared, Profile profile) throws IOException {
        int changed = 0;
        changed += refresh(prepared, "mkxp.json", profile.mkxpJson);
        changed += refresh(prepared, "indigo-android.rb", profile.androidRb);
        changed += refresh(prepared, "indigo-ruby/socket.rb", profile.socketRb);
        changed += refresh(prepared, "indigo-ruby/ipaddr.rb", profile.ipaddrRb);
        return changed;
    }

    private static int refresh(File root, String relative, byte[] content) throws IOException {
        if (content == null) throw new IOException(Lang.t("Falta un archivo del perfil Android: ",
                "A file of the Android profile is missing: ") + relative);
        File target = safeChild(root, relative);
        if (target.isFile() && target.length() == content.length && Arrays.equals(readFile(target), content))
            return 0;
        File folder = target.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException(Lang.t("No se puede crear ",
                "Cannot create ") + folder);
        File temporary = new File(folder, "." + target.getName() + ".new");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(content);
            out.getFD().sync();
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException(Lang.t("No se pudo actualizar ", "Could not update ") + relative);
        }
        return 1;
    }

    private static byte[] readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length(), 1 << 20));
            copy(in, out);
            return out.toByteArray();
        }
    }

    private static void write(File root, String relative, byte[] content) throws IOException {
        if (content == null) throw new IOException(Lang.t("Falta un archivo del perfil Android: ",
                "A file of the Android profile is missing: ") + relative);
        File target = safeChild(root, relative);
        File folder = target.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException(Lang.t("No se puede crear ",
                "Cannot create ") + folder);
        try (OutputStream out = new FileOutputStream(target)) {
            out.write(content);
        }
    }

    static File safeChild(File root, String relative) throws IOException {
        File target = new File(root, relative);
        String base = root.getCanonicalPath() + File.separator;
        if (!target.getCanonicalPath().startsWith(base)) throw new IOException(Lang.t("Ruta fuera del juego: ",
                "Path outside the game: ") + relative);
        return target;
    }

    private static boolean hasChild(File root, String folderPrefix) {
        File[] children = root.listFiles();
        if (children == null) return false;
        String wanted = folderPrefix.substring(0, folderPrefix.length() - 1);
        for (File child : children)
            if (child.isDirectory() && child.getName().equalsIgnoreCase(wanted)) {
                String[] inside = child.list();
                return inside != null && inside.length > 0;
            }
        return false;
    }

    public static void deleteTree(File file) {
        File[] children = file.isDirectory() && !isSymlink(file) ? file.listFiles() : null;
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /**
     * True when {@code file} itself is a symbolic link. Only the last part of
     * the path counts: app storage sits under links such as /data/user/0, so
     * comparing the whole canonical path would call every file a link.
     */
    static boolean isSymlink(File file) {
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent == null) return false;
            File resolved = new File(parent.getCanonicalFile(), file.getName());
            return !resolved.getCanonicalFile().equals(resolved.getAbsoluteFile());
        } catch (IOException error) {
            return true;
        }
    }

    private static Set<String> lower(List<String> names) {
        Set<String> out = new HashSet<>();
        for (String name : names) out.add(name.toLowerCase(Locale.ROOT));
        return out;
    }
}
