// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Finds files of the player's imported copy for the companion's look: fonts,
 * window frames, interface pictures, icons and menu sounds. Nothing of the
 * game travels with the app; it is all read from the copy at run time.
 *
 * <p>Only the folders listed here can be read, names are matched without case
 * (the game asks for "PlayercardA" and the file is "playercardA.png"), and a
 * file must stay inside the copy after following links.
 */
final class GameFiles {
    static final String FONTS = "Fonts";
    static final String WINDOWSKINS = "Graphics/Windowskins";
    static final String UI = "Graphics/UI";
    static final String PICTURES = "Graphics/Pictures";
    static final String ITEMS = "Graphics/Items";
    static final String ICONS = "Graphics/Pokemon/Icons";
    static final String SHINY_ICONS = "Graphics/Pokemon/Icons shiny";
    static final String EGGS = "Graphics/Pokemon/Eggs";
    static final String FRONT = "Graphics/Pokemon/Front";
    static final String FRONT_SHINY = "Graphics/Pokemon/Front shiny";
    static final String FOOTPRINTS = "Graphics/Pokemon/Footprints";
    static final String TRAINERS = "Graphics/Trainers";
    /** Plugins' own pictures, one folder each ("Graphics/Plugins/Enhanced Pokemon UI"). */
    static final String PLUGINS = "Graphics/Plugins";
    static final String SE = "Audio/SE";
    static final String PAUSE_MENU = "Graphics/Pictures/DP Pause Menu";

    /** Folders readable directly or, for UI, Pictures and Plugins, through one level of subfolders. */
    private static final Set<String> ROOTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            FONTS, WINDOWSKINS, UI, PICTURES, ITEMS, ICONS, SHINY_ICONS, EGGS, FRONT, FRONT_SHINY, FOOTPRINTS, TRAINERS, SE)));
    private static final String NAME = "[A-Za-z0-9 _.'()+-]{1,64}";

    private final File root;
    private final Map<String, Map<String, File>> listings = new HashMap<>();
    private String rootPath;

    GameFiles(File root) {
        this.root = root;
    }

    /**
     * The file {@code name} with one of {@code extensions} (".png", ".ttf"...)
     * in {@code folder}, or null. {@code folder} is one of the constants above,
     * optionally followed by one subfolder of UI, Pictures or Plugins ("Graphics/UI/Party").
     */
    synchronized File find(String folder, String name, String... extensions) {
        if (root == null || folder == null || name == null || !name.matches(NAME) || !allowed(folder))
            return null;
        Map<String, File> names = listing(folder);
        String key = name.toLowerCase(Locale.ROOT);
        for (String extension : extensions) {
            File file = names.get(key + extension.toLowerCase(Locale.ROOT));
            if (file != null) return file;
        }
        return null;
    }

    /**
     * Splits a picture path the game reported ("Graphics/Pokemon/Icons/PIKACHU.png")
     * into an allowed folder and a name without extension, or returns null.
     */
    static String[] picture(String path) {
        if (path == null || !path.toLowerCase(Locale.ROOT).endsWith(".png")) return null;
        int slash = path.lastIndexOf('/');
        if (slash <= 0) return null;
        String folder = path.substring(0, slash);
        String name = path.substring(slash + 1, path.length() - 4);
        return allowed(folder) && name.matches(NAME) ? new String[]{folder, name} : null;
    }

    private static boolean allowed(String folder) {
        if (ROOTS.contains(folder)) return true;
        for (String parent : new String[]{UI, PICTURES, PLUGINS}) {
            if (folder.startsWith(parent + "/")) {
                String child = folder.substring(parent.length() + 1);
                return child.matches(NAME) && !child.contains("..") && !child.contains("/");
            }
        }
        return false;
    }

    /** Lists a folder once, resolving each part of its path without case. */
    private Map<String, File> listing(String folder) {
        Map<String, File> names = listings.get(folder);
        if (names != null) return names;
        names = new HashMap<>();
        try {
            if (rootPath == null) rootPath = root.getCanonicalPath() + File.separator;
            File directory = root;
            for (String part : folder.split("/")) {
                directory = child(directory, part);
                if (directory == null) break;
            }
            File[] files = directory == null ? null : directory.listFiles();
            if (files != null)
                for (File file : files)
                    if (file.isFile() && inside(file))
                        names.put(file.getName().toLowerCase(Locale.ROOT), file);
        } catch (IOException ignored) {
            // An unreadable folder leaves the companion with its own look.
        }
        listings.put(folder, names);
        return names;
    }

    private File child(File directory, String part) throws IOException {
        File exact = new File(directory, part);
        if (exact.isDirectory() && inside(exact)) return exact;
        File[] entries = directory.listFiles(File::isDirectory);
        if (entries == null) return null;
        for (File entry : entries)
            if (entry.getName().equalsIgnoreCase(part) && inside(entry)) return entry;
        return null;
    }

    private boolean inside(File file) throws IOException {
        return file.getCanonicalPath().startsWith(rootPath);
    }
}
