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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Snapshot of one live decision in the game's original battle UI. */
public final class BattleState {
    public final String battleId;
    public final String decisionId;
    public final String phase;
    public final int turn;
    public final int actorIndex;
    public final String actorName;
    /** Where the Pokémon whose turn it is stands in the player's party, or -1 when it is not the player's. */
    public final int actorParty;
    public final String prompt;
    public final String cursorToken;
    public final boolean canCancel;
    /** The command menu's mode (regular, Safari Zone...), which picks its button pictures; -1 elsewhere. */
    public final int mode;
    public final List<Option> options;

    private BattleState(JSONObject data) throws JSONException {
        battleId = string(data, "battleId", 96, false);
        decisionId = nullableString(data, "decisionId", 96);
        phase = string(data, "phase", 32, false);
        turn = integer(data, "turn", 0, Integer.MAX_VALUE);
        actorIndex = integer(data, "actorIndex", -1, 31);
        actorName = nullableString(data, "actorName", 128);
        actorParty = data.has("actorParty") && !data.isNull("actorParty") ? integer(data, "actorParty", 0, 5) : -1;
        prompt = nullableString(data, "prompt", 200);
        cursorToken = data.has("cursorToken") ? nullableString(data, "cursorToken", 96) : null;
        canCancel = flag(data, "canCancel");
        mode = data.has("mode") && !data.isNull("mode") ? integer(data, "mode", 0, 9) : -1;
        JSONArray entries = array(data, "options", 128);
        List<Option> parsed = new ArrayList<>(entries.length());
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < entries.length(); i++) {
            Option option = new Option(object(entries.get(i), "battle option"));
            if (!tokens.add(option.token)) throw new JSONException("Duplicate battle option");
            parsed.add(option);
        }
        if (decisionId == null && (canCancel || !parsed.isEmpty())) {
            throw new JSONException("Battle options require a decision");
        }
        options = Collections.unmodifiableList(parsed);
    }

    static BattleState parse(JSONObject root) throws JSONException {
        return root.isNull("battle") ? null : new BattleState(object(root.get("battle"), "battle"));
    }

    Option option(String token) {
        for (Option option : options) {
            if (option.token.equals(token)) return option;
        }
        return null;
    }

    public static final class Option {
        public final String token;
        public final String label;
        public final String detail;
        public final boolean enabled;
        public final boolean delegate;
        /** A move's type row in Graphics/UI/types.png, or -1. */
        public final int typeIcon;
        /** A move's PP, or -1 when the choice is not a move. */
        public final int pp;
        public final int maxPp;
        /** An item's id, for its picture in Graphics/Items, or null. */
        public final String item;
        /** The Bag's pocket this choice opens (from 1), or -1; and whether it is the one shown. */
        public final int pocket;
        public final boolean current;

        private Option(JSONObject data) throws JSONException {
            token = string(data, "token", 96, false);
            label = string(data, "label", 128, false);
            detail = data.has("detail") ? nullableString(data, "detail", 240) : null;
            enabled = flag(data, "enabled");
            delegate = data.has("delegate") && flag(data, "delegate");
            typeIcon = data.has("typeIcon") && !data.isNull("typeIcon") ? integer(data, "typeIcon", 0, 63) : -1;
            maxPp = data.has("maxPp") ? integer(data, "maxPp", 0, 999) : -1;
            pp = data.has("pp") && maxPp >= 0 ? integer(data, "pp", 0, maxPp) : -1;
            item = data.has("item") ? nullableString(data, "item", 64) : null;
            pocket = data.has("pocket") && !data.isNull("pocket") ? integer(data, "pocket", 1, 32) : -1;
            current = data.has("current") && flag(data, "current");
        }
    }
}
