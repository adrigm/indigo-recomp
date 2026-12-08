// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Settings the game reads while it runs. Ajustes writes them from the app's
 * main process and the game runs in its own process, which keeps a copy of
 * the file in memory; reading them this way picks up changes made since.
 */
public final class GameSettings {
    /** Same file as {@code com.hatkid.mkxpz.Prefs}. */
    private static final String FILE = "mkxpz_prefs";
    public static final String SWAP_AB = "indigo_swap_ab";
    /** B on the map opens the pause menu on the bottom screen (default) or the original one on top. */
    public static final String B_OPENS_PANEL = "indigo_b_opens_panel";
    /** The companion plays the game's cursor, choose and back sounds. */
    public static final String PANEL_SOUNDS = "indigo_panel_sounds";
    /** The bottom panel's look: one of {@link #panelThemeIds}. */
    public static final String PANEL_THEME = "indigo_panel_theme";

    private GameSettings() {}

    @SuppressWarnings("deprecation")
    public static SharedPreferences read(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_MULTI_PROCESS);
    }

    public static boolean swapAB(Context context) {
        return read(context).getBoolean(SWAP_AB, false);
    }

    public static boolean bOpensPanel(Context context) {
        return read(context).getBoolean(B_OPENS_PANEL, true);
    }

    public static boolean panelSounds(Context context) {
        return read(context).getBoolean(PANEL_SOUNDS, true);
    }

    /** The chosen panel theme's id; Añil's when none was chosen or it is unknown. */
    public static String panelTheme(Context context) {
        return PanelTheme.byId(read(context).getString(PANEL_THEME, PanelTheme.ANIL)).id;
    }

    public static String[] panelThemeIds() {
        return PanelTheme.ids();
    }

    public static String panelThemeName(String id) {
        return PanelTheme.byId(id).name;
    }

    public static String panelThemeDescription(String id) {
        return PanelTheme.byId(id).description;
    }
}
