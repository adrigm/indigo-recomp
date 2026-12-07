// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.util.Log;

import java.util.Collections;

/**
 * The icon's long-press menu. The icon itself always opens the game, so this
 * is how the player reaches Ajustes, Copias de partidas and the re-import
 * while the game is closed.
 */
final class AppShortcuts {
    private static final String SETTINGS = "indigo-settings";

    private AppShortcuts() {}

    static void publish(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return;
        try {
            ShortcutManager manager = (ShortcutManager) context.getSystemService(Context.SHORTCUT_SERVICE);
            if (manager == null) return;
            for (ShortcutInfo existing : manager.getDynamicShortcuts())
                if (SETTINGS.equals(existing.getId())) return;
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setClassName(context.getPackageName(), SettingsActivity.class.getName());
            ShortcutInfo settings = new ShortcutInfo.Builder(context, SETTINGS)
                    .setShortLabel("Ajustes")
                    .setLongLabel("Ajustes de Indigo")
                    .setIcon(Icon.createWithResource(context, context.getApplicationInfo().icon))
                    .setIntent(intent)
                    .build();
            manager.setDynamicShortcuts(Collections.singletonList(settings));
        } catch (RuntimeException failure) {
            // Launchers without shortcuts, or the system's rate limit: the in-game menu still has Ajustes.
            Log.w("IndigoHome", "Could not publish the Ajustes shortcut", failure);
        }
    }
}
