// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

/** Plain-JVM test: which language the app's texts take, and how a pair is read. */
public final class LangTest {
    private static int passed;

    public static void main(String[] args) {
        check(Lang.resolve(Lang.ENGLISH, "es", "es", "es"), "en", "the player's choice comes first");
        check(Lang.resolve(Lang.SPANISH, "en", "en", "en"), "es", "Español chosen in Ajustes");
        check(Lang.resolve(Lang.AUTO, "en", "es", "es"), "en", "automatic follows the running game");
        check(Lang.resolve(Lang.AUTO, "", "en", "es"), "en", "then the edition of the prepared copy");
        check(Lang.resolve(Lang.AUTO, "", "", "es"), "es", "then a Spanish device");
        check(Lang.resolve(Lang.AUTO, "", "", "fr"), "en", "any other device language gives English");
        check(Lang.resolve("nonsense", "zz", "", "es"), "es", "unknown values are skipped");

        check(Lang.fromGame("english"), "en", "English message file");
        check(Lang.fromGame(" Español "), "es", "Spanish message file");
        check(Lang.fromGame("ESPAÑOL"), "es", "upper case");
        check(Lang.fromGame("deutsch"), "", "a language the app has no texts for");
        check(Lang.fromGame(null), "", "nothing reported");

        Lang.use(Lang.ENGLISH);
        check(Lang.code(), "en", "English in use");
        check(Lang.t("Guardar", "Save"), "Save", "English text of a pair");
        check(Lang.f("%d de %d", "%d of %d", 2, 6), "2 of 6", "English format");
        check(Boolean.toString(Lang.gameEnglish()), "true", "before the game reports, the game's texts follow the app");
        Lang.reportGame("es");
        check(Boolean.toString(Lang.gameEnglish()), "false", "the game reported Spanish");
        Lang.reportGame(null);
        check(Boolean.toString(Lang.gameEnglish()), "false", "no report keeps the last one");
        Lang.reportGame("");
        check(Boolean.toString(Lang.gameEnglish()), "false", "the Spanish edition, with no choice");
        Lang.reportGame("en");
        check(Boolean.toString(Lang.gameEnglish()), "true", "the game in English");
        Lang.use("fr");
        check(Lang.code(), "es", "only en turns English on");
        check(Lang.f("Página %d", "Page %d", 3), "Página 3", "Spanish format");
        System.out.println(passed + " comprobaciones del idioma de la app correctas");
    }

    private static void check(String actual, String expected, String what) {
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError(what + ": got " + actual + ", expected " + expected);
        passed++;
    }
}
