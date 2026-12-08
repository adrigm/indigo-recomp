// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import static io.github.adrigm.indigo.display.TeamSnapshot.array;
import static io.github.adrigm.indigo.display.TeamSnapshot.flag;
import static io.github.adrigm.indigo.display.TeamSnapshot.integer;
import static io.github.adrigm.indigo.display.TeamSnapshot.nullableString;
import static io.github.adrigm.indigo.display.TeamSnapshot.object;
import static io.github.adrigm.indigo.display.TeamSnapshot.string;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A Nuzlocke challenge's rules, as the game's rulebook lists them, and its counters. Read only. */
public final class ChallengeState {
    public static final class Rule {
        public final String id;
        /** The game's description, or null where the rulebook shows none. */
        public final String text;

        private Rule(JSONObject data) throws JSONException {
            id = string(data, "id", 32, false);
            text = data.has("text") ? nullableString(data, "text", 400) : null;
        }
    }

    /** False when no challenge is running or chosen: there are no rules to show. */
    public final boolean active;
    public final List<Rule> rules;
    /** Lives left, or null without the lives rule. */
    public final Integer lives;
    /** Resurrections given for each Gym Leader beaten; 0 without them. */
    public final int revives;
    public final int maxParty;
    /** False while the challenge is chosen but waits for the first Poké Ball. */
    public final boolean started;

    private ChallengeState(JSONObject data) throws JSONException {
        active = !data.has("active") || flag(data, "active");
        JSONArray values = array(data, "rules", 32);
        List<Rule> list = new ArrayList<>(values.length());
        for (int i = 0; i < values.length(); i++) list.add(new Rule(object(values.get(i), "rule")));
        rules = Collections.unmodifiableList(list);
        lives = !data.has("lives") || data.isNull("lives") ? null : integer(data, "lives", 0, 999);
        revives = data.has("revives") ? integer(data, "revives", 0, 99) : 0;
        maxParty = data.has("maxParty") ? integer(data, "maxParty", 0, 6) : 6;
        started = data.has("started") && flag(data, "started");
    }

    /** The challenge in a snapshot, or null; a malformed one is dropped without spoiling the rest. */
    static ChallengeState parse(JSONObject root) {
        if (!root.has("challenge") || root.isNull("challenge")) return null;
        try {
            return new ChallengeState(object(root.get("challenge"), "challenge"));
        } catch (JSONException error) {
            android.util.Log.w("IndigoDisplays", "challenge-rejected reason=" + error.getMessage());
            return null;
        }
    }
}
