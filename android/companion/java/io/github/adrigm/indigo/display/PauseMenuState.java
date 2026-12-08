// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import static io.github.adrigm.indigo.display.TeamSnapshot.array;
import static io.github.adrigm.indigo.display.TeamSnapshot.flag;
import static io.github.adrigm.indigo.display.TeamSnapshot.integer;
import static io.github.adrigm.indigo.display.TeamSnapshot.object;
import static io.github.adrigm.indigo.display.TeamSnapshot.string;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Añil's pause menu as the game offers it right now: the entries it would
 * show, the shortcuts the player has unlocked, and the status line. The game
 * decides every condition; the panel only shows what it receives.
 */
public final class PauseMenuState {
    static final Set<String> ENTRIES = new HashSet<>(Arrays.asList(
            "pokedex", "party", "bag", "card", "save", "options", "title"));
    static final Set<String> SHORTCUTS = new HashSet<>(Arrays.asList("rider", "vial", "radar", "repel"));

    public static final class Choice {
        public final String id;
        public final String label;
        /** Only for toggles such as the infinite repel: whether it is on. */
        public final boolean on;

        private Choice(JSONObject data, Set<String> known) throws JSONException {
            id = string(data, "id", 32, false);
            if (!known.contains(id)) throw new JSONException("Unknown menu choice");
            label = string(data, "label", 64, false);
            on = data.has("on") && flag(data, "on");
        }
    }

    public final List<Choice> entries;
    public final List<Choice> shortcuts;
    public final Integer levelCap;
    public final Integer lives;
    public final boolean night;
    /** Whether a Nuzlocke challenge is running or chosen: its rules can be read. */
    public final boolean challenge;
    /** 0 for the male player, 1 for the female one, as the game counts them. */
    public final int gender;

    private PauseMenuState(JSONObject data) throws JSONException {
        entries = choices(array(data, "entries", 8), ENTRIES);
        shortcuts = choices(array(data, "shortcuts", 4), SHORTCUTS);
        levelCap = data.isNull("levelCap") ? null : integer(data, "levelCap", 1, 1000);
        lives = data.isNull("lives") ? null : integer(data, "lives", 0, 999);
        night = data.has("night") && flag(data, "night");
        challenge = data.has("challenge") && flag(data, "challenge");
        gender = data.isNull("gender") ? 0 : integer(data, "gender", 0, 1);
    }

    private static List<Choice> choices(JSONArray values, Set<String> known) throws JSONException {
        List<Choice> result = new ArrayList<>(values.length());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < values.length(); i++) {
            Choice choice = new Choice(object(values.get(i), "menu choice"), known);
            if (!seen.add(choice.id)) throw new JSONException("Duplicate menu choice");
            result.add(choice);
        }
        return Collections.unmodifiableList(result);
    }

    public Choice find(String id) {
        for (Choice choice : entries) if (choice.id.equals(id)) return choice;
        for (Choice choice : shortcuts) if (choice.id.equals(id)) return choice;
        return null;
    }

    static PauseMenuState parse(JSONObject root) throws JSONException {
        return root.isNull("menu") ? null : new PauseMenuState(object(root.get("menu"), "menu"));
    }
}
