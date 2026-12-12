// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Plain-JVM test: which files of the imported copy the companion may read. */
public final class GameFilesTest {
    private static int passed;

    public static void main(String[] args) throws IOException {
        Path base = Files.createTempDirectory("indigo-game-files");
        Path root = base.resolve("anil");
        Path outside = base.resolve("outside");
        Files.createDirectories(outside);
        touch(outside.resolve("secret.png"));
        touch(root.resolve("Graphics/UI/party/Panel_Rect.png"));
        touch(root.resolve("Graphics/UI/types.png"));
        touch(root.resolve("Fonts/Power Green.TTF"));
        touch(root.resolve("Graphics/Pictures/DP Pause Menu/playercardA.png"));
        touch(root.resolve("Data/Scripts.rxdata"));
        touch(root.resolve("Audio/SE/GUI sel cursor.ogg"));
        touch(root.resolve("Graphics/Plugins/Enhanced Pokemon UI/shiny_leaf.png"));
        Files.createDirectories(root.resolve("Graphics/Items"));
        Files.createSymbolicLink(root.resolve("Graphics/Items/LINK.png"), outside.resolve("secret.png"));
        Files.createSymbolicLink(root.resolve("Graphics/Windowskins"), outside);

        GameFiles files = new GameFiles(root.toFile());
        check(name(files.find("Graphics/UI/Party", "panel_rect", ".png")), "Panel_Rect.png", "subfolder and name without case");
        check(name(files.find(GameFiles.UI, "TYPES", ".png")), "types.png", "UI folder");
        check(name(files.find(GameFiles.FONTS, "power green", ".ttf", ".otf")), "Power Green.TTF", "font extension without case");
        check(name(files.find(GameFiles.PAUSE_MENU, "PlayercardA", ".png")), "playercardA.png", "pause menu icons");
        check(name(files.find(GameFiles.SE, "GUI sel cursor", ".ogg", ".wav")), "GUI sel cursor.ogg", "menu sound");
        check(name(files.find(GameFiles.PLUGINS + "/Enhanced Pokemon UI", "Shiny_Leaf", ".png")), "shiny_leaf.png",
                "a plugin's own pictures");
        check(files.find(GameFiles.PLUGINS, "shiny_leaf", ".png"), null, "the plugins folder itself");
        check(files.find("Data", "Scripts", ".rxdata"), null, "folders outside the list");
        check(files.find("Graphics/UI/../../Data", "Scripts", ".rxdata"), null, "climbing out of a folder");
        check(files.find("Graphics/UI/Party/Deeper", "panel_rect", ".png"), null, "two levels below UI");
        check(files.find(GameFiles.UI, "../types", ".png"), null, "a name with a path");
        check(files.find(GameFiles.ITEMS, "LINK", ".png"), null, "a link that leaves the copy");
        check(files.find(GameFiles.WINDOWSKINS, "secret", ".png"), null, "a linked folder that leaves the copy");
        check(new GameFiles(null).find(GameFiles.UI, "types", ".png"), null, "no imported copy");

        // The English edition's interface pictures, kept apart in one flat folder.
        png(root.resolve("Graphics/UI/Party/overlay_lv.png"), 24, 14);
        png(root.resolve("Graphics/UI/Pokedex/icon_types.png"), 96, 608);
        png(root.resolve("Graphics/UI/Battle/cursor_command.png"), 260, 552);
        png(root.resolve("Graphics/Translations/English/overlay_lv.png"), 22, 14);
        png(root.resolve("Graphics/Translations/English/icon_types.png"), 100, 608);
        png(root.resolve("Graphics/Translations/English/cursor_command.png"), 260, 414);
        png(root.resolve("Graphics/Translations/English/sel_arrow.png"), 16, 16);
        GameFiles english = new GameFiles(root.toFile());
        check(relative(root, english.find("Graphics/UI/Party", "overlay_lv", true, ".png")),
                "Graphics/Translations/English/overlay_lv.png", "the English level label");
        check(relative(root, english.find("Graphics/UI/Pokedex", "ICON_TYPES", true, ".png")),
                "Graphics/Translations/English/icon_types.png", "English type labels a little wider");
        check(relative(root, english.find("Graphics/UI/Party", "overlay_lv", false, ".png")),
                "Graphics/UI/Party/overlay_lv.png", "the Spanish one with the app in Spanish");
        check(relative(root, english.find("Graphics/UI/Battle", "cursor_command", true, ".png")),
                "Graphics/UI/Battle/cursor_command.png", "not when the rows would move");
        check(english.find(GameFiles.UI, "sel_arrow", true, ".png"), null, "only in place of a picture the copy has");
        check(english.find(GameFiles.TRANSLATIONS, "overlay_lv", ".png"), null, "the folder is not readable directly");
        check(GameFiles.pngHeight(root.resolve("Graphics/UI/Party/Panel_Rect.png").toFile()), -1, "not a PNG");
        check(String.join("|", GameFiles.picture("Graphics/Pokemon/Icons shiny/PIKACHU_1.png")),
                "Graphics/Pokemon/Icons shiny|PIKACHU_1", "a reported icon path");
        check(String.join("|", GameFiles.picture("Graphics/Pokemon/Front shiny/PIKACHU_female.png")),
                "Graphics/Pokemon/Front shiny|PIKACHU_female", "a reported summary sprite");
        check(GameFiles.picture("Graphics/Pokemon/Back/PIKACHU.png"), null, "a picture folder outside the list");
        check(GameFiles.picture("Graphics/Pokemon/Icons/../../Data/x.png"), null, "a reported path that climbs");
        check(GameFiles.picture("Graphics/Pokemon/Icons/PIKACHU.gif"), null, "not a PNG");
        System.out.println(passed + " comprobaciones de lectura de recursos correctas");
    }

    /** A file with just the start of a PNG: its signature and its size. */
    private static void png(Path path, int width, int height) throws IOException {
        Files.createDirectories(path.getParent());
        java.nio.ByteBuffer header = java.nio.ByteBuffer.allocate(33);
        header.put(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R'});
        header.putInt(width).putInt(height).put(new byte[]{8, 6, 0, 0, 0, 0, 0, 0, 0});
        Files.write(path, header.array());
    }

    private static String relative(Path root, File file) {
        return file == null ? null : root.relativize(file.toPath()).toString().replace(File.separatorChar, '/');
    }

    private static void touch(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, new byte[]{1});
    }

    private static String name(File file) {
        return file == null ? null : file.getName();
    }

    private static void check(Object actual, Object expected, String what) {
        if (actual == null ? expected != null : !actual.equals(expected))
            throw new AssertionError(what + ": got " + actual + ", expected " + expected);
        passed++;
    }
}
