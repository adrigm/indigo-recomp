// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import static io.github.adrigm.indigo.display.TeamSnapshot.array;
import static io.github.adrigm.indigo.display.TeamSnapshot.integer;
import static io.github.adrigm.indigo.display.TeamSnapshot.object;
import static io.github.adrigm.indigo.display.TeamSnapshot.string;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Inicio's trainer box and the status bar's money, read on the game thread and never written. */
public final class TrainerState {
    /** The money as the game formats it, without the currency sign. */
    public final String money;
    public final long seconds;
    public final int badgeCount;
    public final boolean[] badges = new boolean[8];
    /** National Pokédex counts, or -1 before the player has a Pokédex. */
    public final int seen, owned;

    private TrainerState(JSONObject data) throws JSONException {
        money = string(data, "money", 32, false);
        seconds = integer(data, "seconds", 0, Integer.MAX_VALUE);
        badgeCount = integer(data, "badgeCount", 0, 999);
        JSONArray earned = array(data, "badges", 8);
        for (int i = 0; i < earned.length(); i++) badges[i] = earned.optBoolean(i, false);
        seen = data.isNull("seen") ? -1 : integer(data, "seen", 0, 99999);
        owned = data.isNull("owned") ? -1 : integer(data, "owned", 0, 99999);
    }

    /** The play time as the game's card writes it: hours and minutes. */
    public String playTime() {
        long minutes = seconds / 60;
        return (minutes / 60) + ":" + (minutes % 60 < 10 ? "0" : "") + (minutes % 60);
    }

    /** The trainer in a snapshot, or null; a malformed one is dropped without spoiling the rest. */
    static TrainerState parse(JSONObject root) {
        if (!root.has("trainer") || root.isNull("trainer")) return null;
        try {
            return new TrainerState(object(root.get("trainer"), "trainer"));
        } catch (JSONException error) {
            android.util.Log.w("IndigoDisplays", "trainer-rejected reason=" + error.getMessage());
            return null;
        }
    }
}
