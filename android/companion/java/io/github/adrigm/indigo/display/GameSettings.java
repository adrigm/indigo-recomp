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
    /** In battle the bottom screen takes the controller whenever it offers a choice (default). */
    public static final String BATTLE_ON_PANEL = "indigo_battle_on_panel";
    /** The companion plays the game's cursor, choose and back sounds. */
    public static final String PANEL_SOUNDS = "indigo_panel_sounds";
    /** R1 passes the controller to the bottom screen and back (default); off, it is the game's R. */
    public static final String SHOULDER_PANEL = "indigo_shoulder_panel";
    /** L1 is the game's own L, its turbo (default); off, it passes the controller like R1. */
    public static final String L1_TURBO = "indigo_l1_turbo";
    /** The map fills a wide top screen, showing more of it; menus and battles stay 4:3 (default). */
    public static final String WIDE_MAP = "indigo_wide_map";
    /** L2 and R2, the lower ones, run while held (default). */
    public static final String TRIGGER_RUN = "indigo_trigger_run";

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

    public static boolean battleOnPanel(Context context) {
        return read(context).getBoolean(BATTLE_ON_PANEL, true);
    }

    public static boolean panelSounds(Context context) {
        return read(context).getBoolean(PANEL_SOUNDS, true);
    }

    public static boolean shoulderPanel(Context context) {
        return read(context).getBoolean(SHOULDER_PANEL, true);
    }

    public static boolean l1Turbo(Context context) {
        return read(context).getBoolean(L1_TURBO, true);
    }

    public static boolean wideMap(Context context) {
        return read(context).getBoolean(WIDE_MAP, true);
    }

    public static boolean triggerRun(Context context) {
        return read(context).getBoolean(TRIGGER_RUN, true);
    }

    /** Writes one of these settings from the panel; the game's process reads it back at once. */
    public static void set(Context context, String key, boolean value) {
        read(context).edit().putBoolean(key, value).commit();
    }
}
