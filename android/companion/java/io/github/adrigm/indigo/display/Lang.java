// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import java.util.Locale;

/**
 * The language of the app's own texts: Spanish or English. Each text sits in
 * the code as a pair, {@code Lang.t("Guardar", "Save")}, because the bottom
 * screen draws most of its text itself, without Android resources.
 *
 * <p>The choice follows the game unless the player fixes it in Ajustes: the
 * language the running game reports (the English edition lets the player pick
 * Español or English), else the edition of the prepared copy, else the
 * device's. {@link GameSettings#refreshLanguage} applies it from the shared
 * settings. Plain Java, so the preparation's JVM tests can use it.
 */
public final class Lang {
    public static final String AUTO = "auto";
    public static final String SPANISH = "es";
    public static final String ENGLISH = "en";

    private static volatile boolean english;

    private Lang() {}

    public static boolean english() {
        return english;
    }

    /** The code of the language in use: es or en. */
    public static String code() {
        return english ? ENGLISH : SPANISH;
    }

    public static void use(String code) {
        english = ENGLISH.equals(code);
    }

    /** The text in the language in use. */
    public static String t(String spanish, String english) {
        return Lang.english ? english : spanish;
    }

    /** {@link #t} with {@link String#format} arguments. */
    public static String f(String spanish, String english, Object... arguments) {
        return String.format(Locale.ROOT, t(spanish, english), arguments);
    }

    /**
     * The language to use: the player's choice, or with {@code auto} the
     * game's, the edition's or the device's, in that order. Anything but
     * Spanish on the device gives English.
     */
    public static String resolve(String choice, String game, String edition, String device) {
        if (SPANISH.equals(choice) || ENGLISH.equals(choice)) return choice;
        if (SPANISH.equals(game) || ENGLISH.equals(game)) return game;
        if (SPANISH.equals(edition) || ENGLISH.equals(edition)) return edition;
        return SPANISH.equals(device) ? SPANISH : ENGLISH;
    }

    /** A language name as Essentials gives it, such as "english" or "español", as a code; "" if unknown. */
    public static String fromGame(String name) {
        String lower = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("english") || lower.equals("en")) return ENGLISH;
        if (lower.startsWith("espa") || lower.startsWith("spanish") || lower.equals("es")) return SPANISH;
        return "";
    }
}
