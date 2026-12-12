// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.Log;
import android.view.Display;

import java.util.ArrayList;
import java.util.List;

/** Resolves the preferred roles against Android's current display inventory. */
public final class DisplayRouting {
    static final String TAG = "IndigoDisplays";
    static final String EXTRA_PANEL_ENABLED = "indigo.panel_enabled";
    static final String EXTRA_PANEL_NAME = "indigo.panel_name";
    private static final String AUTOMATIC = "automatic";
    private static final String SINGLE = "single";
    private static final String PAIRED = "paired";

    private DisplayRouting() {}

    static List<Display> available(DisplayManager manager) {
        List<Display> displays = new ArrayList<>();
        for (Display display : manager.getDisplays()) {
            if (isAvailable(display)) {
                displays.add(display);
            }
        }
        return displays;
    }

    static boolean isAvailable(Display display) {
        return display != null && display.isValid()
                && (display.getFlags() & Display.FLAG_PRIVATE) == 0
                && (display.getState() == Display.STATE_ON || display.getState() == Display.STATE_UNKNOWN);
    }

    static int currentId(Activity activity) {
        return activity.getWindowManager().getDefaultDisplay().getDisplayId();
    }

    static Display panelTarget(DisplayManager manager, int gameId, String name) {
        List<Display> displays = available(manager);
        Display chosen = byName(displays, name);
        if (chosen != null && chosen.getDisplayId() != gameId)
            return chosen;
        // Prefer Android's presentation candidates, then other public displays.
        for (Display display : displays) {
            if (display.getDisplayId() != gameId
                    && (display.getFlags() & Display.FLAG_PRESENTATION) != 0)
                return display;
        }
        for (Display display : displays) {
            if (display.getDisplayId() != gameId)
                return display;
        }
        return null;
    }

    static boolean startOn(Activity activity, Intent intent, int displayId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return false;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && !((ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE))
                            .isActivityStartAllowedOnDisplay(activity, displayId, intent)) {
                return false;
            }
            ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId);
            activity.startActivity(intent, options.toBundle());
            return true;
        } catch (ActivityNotFoundException | SecurityException | IllegalArgumentException error) {
            Log.i(TAG, "Activity launch rejected for display=" + displayId);
            return false;
        }
    }

    public static void launchGame(Activity launcher, Intent intent) {
        SharedPreferences prefs = preferences(launcher);
        String mode = prefs.getString("mode", AUTOMATIC);
        intent.putExtra(EXTRA_PANEL_ENABLED, !SINGLE.equals(mode));
        if (SINGLE.equals(mode) || engineRunning(launcher)) {
            launcher.startActivity(intent);
            return;
        }

        DisplayManager manager = (DisplayManager) launcher.getSystemService(Context.DISPLAY_SERVICE);
        List<Display> displays = available(manager);
        if (PAIRED.equals(mode))
            intent.putExtra(EXTRA_PANEL_NAME, prefs.getString("panel", null));
        Display game = PAIRED.equals(mode) ? byName(displays, prefs.getString("game", null)) : null;
        int target = game == null ? Display.DEFAULT_DISPLAY : game.getDisplayId();
        if (target == currentId(launcher) || !startOn(launcher, intent, target))
            launcher.startActivity(intent);
    }

    private static boolean engineRunning(Activity launcher) {
        ActivityManager manager = (ActivityManager) launcher.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null)
            return false;
        String engine = launcher.getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (engine.equals(process.processName))
                return true;
        }
        return false;
    }

    public static void showSettings(Activity activity) {
        SharedPreferences prefs = preferences(activity);
        DisplayManager manager = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
        List<Display> displays = available(manager);
        List<String> labels = new ArrayList<>();
        List<Display[]> pairs = new ArrayList<>();
        labels.add(Lang.t("Automático", "Automatic"));
        labels.add(Lang.t("Una pantalla", "One screen"));
        String mode = prefs.getString("mode", AUTOMATIC);
        int selected = SINGLE.equals(mode) ? 1 : 0;
        for (Display game : displays) {
            for (Display panel : displays) {
                if (game.getDisplayId() == panel.getDisplayId())
                    continue;
                // Only persist names that unambiguously identify a role this session.
                if (byName(displays, game.getName()) == null || byName(displays, panel.getName()) == null)
                    continue;
                labels.add(Lang.t("Juego · ", "Game · ") + game.getName() + "\nPanel · " + panel.getName());
                pairs.add(new Display[] {game, panel});
                if (PAIRED.equals(mode) && game.getName().equals(prefs.getString("game", null))
                        && panel.getName().equals(prefs.getString("panel", null)))
                    selected = labels.size() - 1;
            }
        }
        new AlertDialog.Builder(activity)
                .setTitle(Lang.t("Pantallas del próximo arranque", "Screens from the next start"))
                .setSingleChoiceItems(labels.toArray(new String[0]), selected, (dialog, choice) -> {
                    SharedPreferences.Editor edit = prefs.edit().remove("game").remove("panel");
                    if (choice >= 2) {
                        Display[] pair = pairs.get(choice - 2);
                        edit.putString("mode", PAIRED).putString("game", pair[0].getName())
                                .putString("panel", pair[1].getName());
                    } else {
                        edit.putString("mode", choice == 1 ? SINGLE : AUTOMATIC);
                    }
                    edit.apply();
                    dialog.dismiss();
                })
                .setNegativeButton(Lang.t("Cancelar", "Cancel"), null)
                .show();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("indigo-display-roles", Context.MODE_PRIVATE);
    }

    private static Display byName(List<Display> displays, String name) {
        if (name == null)
            return null;
        Display result = null;
        for (Display display : displays) {
            if (!name.equals(display.getName()))
                continue;
            if (result != null)
                return null;
            result = display;
        }
        return result;
    }
}
