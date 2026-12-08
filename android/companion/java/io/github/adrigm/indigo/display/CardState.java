// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import static io.github.adrigm.indigo.display.TeamSnapshot.array;
import static io.github.adrigm.indigo.display.TeamSnapshot.integer;
import static io.github.adrigm.indigo.display.TeamSnapshot.nullableString;
import static io.github.adrigm.indigo.display.TeamSnapshot.object;
import static io.github.adrigm.indigo.display.TeamSnapshot.string;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What the trainer card shows, read on the game thread and never written. */
public final class CardState {
    public final String name;
    public final int id;
    /** The money as the game formats it, without the currency sign. */
    public final String money;
    public final int points, badgeCount;
    public final boolean[] badges = new boolean[8];
    public final long seconds;
    /** The adventure's start date as the game writes it, or null when the game has not set one. */
    public final String start;
    /** The player's picture in Graphics/Trainers, or null. */
    public final String sprite;
    /** The card's stars, which pick its picture (card_0 to card_5). */
    public final int stars;
    /** The name with the trainer's title, as the back shows it. */
    public final String fullName;
    /** The first Hall of Fame entry's date and play time, or null before it. */
    public final String fameDate, fameTime;
    public final int onlineWins, onlineLosses, onlineTrades;

    private CardState(JSONObject data) throws JSONException {
        name = string(data, "name", 32, true);
        id = integer(data, "id", 0, 0xFFFF);
        money = string(data, "money", 32, false);
        points = integer(data, "points", Integer.MIN_VALUE, Integer.MAX_VALUE);
        badgeCount = integer(data, "badgeCount", 0, 999);
        JSONArray earned = array(data, "badges", 8);
        for (int i = 0; i < earned.length(); i++) badges[i] = earned.optBoolean(i, false);
        seconds = integer(data, "seconds", 0, Integer.MAX_VALUE);
        start = data.has("start") ? nullableString(data, "start", 32) : null;
        sprite = data.has("sprite") ? nullableString(data, "sprite", 512) : null;
        stars = data.has("stars") ? integer(data, "stars", 0, 99) : 0;
        fullName = data.has("fullName") ? string(data, "fullName", 64, true) : name;
        JSONObject fame = data.has("fame") && !data.isNull("fame") ? object(data.get("fame"), "fame") : null;
        fameDate = fame == null ? null : string(fame, "date", 32, false);
        fameTime = fame == null ? null : string(fame, "time", 16, false);
        JSONObject online = data.has("online") ? object(data.get("online"), "online") : null;
        onlineWins = online == null ? 0 : integer(online, "wins", 0, Integer.MAX_VALUE);
        onlineLosses = online == null ? 0 : integer(online, "losses", 0, Integer.MAX_VALUE);
        onlineTrades = online == null ? 0 : integer(online, "trades", 0, Integer.MAX_VALUE);
    }

    /** The card in a snapshot, or null; a malformed one is dropped without spoiling the rest. */
    static CardState parse(JSONObject root) {
        if (!root.has("card") || root.isNull("card")) return null;
        try {
            return new CardState(object(root.get("card"), "card"));
        } catch (JSONException error) {
            android.util.Log.w("IndigoDisplays", "card-rejected reason=" + error.getMessage());
            return null;
        }
    }
}
