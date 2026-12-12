// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Entry point from the existing Android.bridge JNI binding. */
public final class PartyBridge {
    private static final byte[] OFF = {'0'};
    private static final byte[] ON = {'1'};
    private static final byte[] MEASURE_OFF = {'-', '2'};
    private static final byte[] OK = {'o', 'k'};
    private static final byte[] RETRY = {'r', 'e', 't', 'r', 'y'};
    private static final byte[] NO = {'n', 'o'};
    private static final Pattern METRICS = Pattern.compile(
            "(?:[A-Za-z][A-Za-z0-9]*=[0-9]+)(?: [A-Za-z][A-Za-z0-9]*=[0-9]+){1,13}");
    private static volatile boolean benchmark;

    private PartyBridge() {}

    public static void setBenchmark(boolean enabled) {
        benchmark = enabled;
    }

    public static byte[] dispatch(String command, byte[] data) {
        if ("indigo.party.enabled".equals(command)) {
            if (!TeamFeed.enabled())
                return benchmark ? MEASURE_OFF : OFF;
            return ((benchmark ? "2:" : "1:") + TeamFeed.epoch() + ExplorationBridge.selection())
                    .getBytes(StandardCharsets.US_ASCII);
        }
        if ("indigo.party.snapshot".equals(command))
            return "ok".equals(TeamFeed.offer(data)) ? OK : RETRY;
        if ("indigo.explore.take".equals(command))
            return ExplorationBridge.take();
        if ("indigo.explore.result".equals(command))
            return ExplorationBridge.respond(data);
        // B on the map: "ok" when the bottom-screen panel shows the pause menu instead.
        if ("indigo.menu.request".equals(command))
            return GameDisplays.requestPauseMenu() ? OK : NO;
        // L2 or R2 held on the controller: the game runs as with its own run button.
        if ("indigo.run.held".equals(command))
            return GameDisplays.runHeld() ? ON : OFF;
        // The app's language, "es" or "en", for the texts the adapters write for the panel.
        if ("indigo.language".equals(command))
            return Lang.code().getBytes(StandardCharsets.US_ASCII);
        // Ajustes › Mapa arriba: "1" while the map may fill a wide top screen.
        if ("indigo.widescreen".equals(command))
            return GameDisplays.wideMap() ? ON : OFF;
        if ("indigo.party.metrics".equals(command)) {
            if (benchmark && data != null && data.length <= 240) {
                String metrics = new String(data, StandardCharsets.US_ASCII);
                if (METRICS.matcher(metrics).matches())
                    Log.i("IndigoParty", metrics);
            }
            return OK;
        }
        return null;
    }
}
