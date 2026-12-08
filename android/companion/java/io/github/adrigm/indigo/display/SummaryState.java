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

/**
 * One party member as the game's summary screen shows it: read on the game
 * thread from a copy of the Pokémon, never written. Absent parts (an egg has
 * only its notes) stay null or empty.
 */
public final class SummaryState {
    public final int slot;
    public final String id;
    public final boolean egg;
    public final String name;
    /** The Poké Ball's item id, for Summary/icon_ball_<id>. */
    public final String ball;
    /** The big front sprite's path in the copy, or null. */
    public final String sprite;
    public final String metMap, metDate, hatchMap, hatchDate, nature;
    /** The line under the nature on Notas, from the IVs, in the game's words; or null. */
    public final String characteristic;
    public final int metMethod, metLevel;
    public final int eggSteps;

    public final String species;
    public final int level, gender;
    public final boolean shiny, superShiny, pokerusCured, shadow, hideNature;
    public final int statusIcon;
    public final List<Integer> types;
    public final List<Integer> markings;
    public final int shinyLeaf;
    public final String owner;
    public final int ownerGender, ownerId;
    public final int exp, nextExp, expFraction;
    public final String item, itemId, itemText;
    public final int happiness;

    public final int hp;
    /** HP, Attack, Defense, Sp. Atk, Sp. Def, Speed. */
    public final int[] stats, base, iv, ev;
    /** The statistics the nature raises and lowers (0-5), or -1. */
    public final int natureUp, natureDown;
    public final String ability, abilityText;
    public final int hiddenPower;
    public final List<Move> moves;
    /** Attacking types that hit twice or four times as hard, by the game's type chart: {type row, 2 or 4}. */
    public final List<int[]> weak;

    public static final class Move {
        public final String name, text;
        public final int type, category, power, accuracy, pp, maxPp;

        Move(JSONObject data) throws JSONException {
            name = string(data, "name", 64, false);
            text = string(data, "text", 400, true);
            type = optional(data, "type", 0, 63, -1);
            category = integer(data, "category", 0, 2);
            power = integer(data, "power", 0, 999);
            accuracy = integer(data, "accuracy", 0, 999);
            maxPp = integer(data, "maxPp", 0, 999);
            pp = integer(data, "pp", 0, 999);
        }
    }

    private SummaryState(JSONObject data) throws JSONException {
        slot = integer(data, "slot", 0, 5);
        id = string(data, "id", 128, false);
        egg = flag(data, "egg");
        name = string(data, "name", 96, true);
        ball = picture(nullableString(data, "ball", 64));
        sprite = data.has("sprite") ? nullableString(data, "sprite", 512) : null;
        JSONObject memo = object(data.get("memo"), "memo");
        metMap = nullableString(memo, "metMap", 96);
        metDate = nullableString(memo, "metDate", 32);
        hatchMap = nullableString(memo, "hatchMap", 96);
        hatchDate = nullableString(memo, "hatchDate", 32);
        nature = nullableString(memo, "nature", 32);
        characteristic = memo.has("characteristic") ? nullableString(memo, "characteristic", 96) : null;
        metMethod = integer(memo, "metMethod", 0, 99);
        metLevel = integer(memo, "metLevel", 0, 999);
        eggSteps = egg ? integer(data, "eggSteps", 0, Integer.MAX_VALUE) : 0;
        if (egg) {
            species = null;
            level = gender = statusIcon = ownerGender = ownerId = exp = nextExp = expFraction = happiness = hp = 0;
            shiny = superShiny = pokerusCured = shadow = hideNature = false;
            types = markings = Collections.emptyList();
            shinyLeaf = 0;
            owner = item = itemId = itemText = ability = abilityText = null;
            stats = base = iv = ev = new int[6];
            natureUp = natureDown = hiddenPower = -1;
            moves = Collections.emptyList();
            weak = Collections.emptyList();
            return;
        }
        species = string(data, "species", 96, true);
        level = integer(data, "level", 0, 9999);
        gender = integer(data, "gender", 0, 2);
        shiny = flag(data, "shiny");
        superShiny = flag(data, "superShiny");
        statusIcon = optional(data, "statusIcon", 0, 63, -1);
        pokerusCured = flag(data, "pokerusCured");
        types = rows(array(data, "types", 4));
        markings = rows(array(data, "markings", 6));
        shinyLeaf = integer(data, "shinyLeaf", 0, 6);
        owner = string(data, "owner", 64, true);
        ownerGender = integer(data, "ownerGender", 0, 3);
        ownerId = integer(data, "ownerId", 0, 0xFFFF);
        exp = integer(data, "exp", 0, Integer.MAX_VALUE);
        nextExp = integer(data, "nextExp", -1, Integer.MAX_VALUE);
        expFraction = integer(data, "expFraction", 0, 1000);
        item = nullableString(data, "item", 64);
        itemId = picture(nullableString(data, "itemId", 64));
        itemText = nullableString(data, "itemText", 400);
        happiness = integer(data, "happiness", 0, 255);
        shadow = flag(data, "shadow");
        hideNature = flag(data, "hideNature");
        hp = integer(data, "hp", 0, 99999);
        stats = six(array(data, "stats", 6));
        base = six(array(data, "base", 6));
        iv = six(array(data, "iv", 6));
        ev = six(array(data, "ev", 6));
        natureUp = integer(data, "natureUp", -1, 5);
        natureDown = integer(data, "natureDown", -1, 5);
        ability = nullableString(data, "ability", 64);
        abilityText = nullableString(data, "abilityText", 400);
        hiddenPower = optional(data, "hiddenPower", 0, 63, -1);
        JSONArray entries = array(data, "moves", 4);
        List<Move> parsed = new ArrayList<>(entries.length());
        for (int i = 0; i < entries.length(); i++) parsed.add(new Move(object(entries.get(i), "move")));
        moves = Collections.unmodifiableList(parsed);
        List<int[]> weaknesses = new ArrayList<>();
        JSONArray weakList = data.has("weak") ? array(data, "weak", 18) : new JSONArray();
        for (int i = 0; i < weakList.length(); i++) {
            JSONObject entry = object(weakList.get(i), "weakness");
            weaknesses.add(new int[]{integer(entry, "type", 0, 63), integer(entry, "times", 2, 4)});
        }
        weak = Collections.unmodifiableList(weaknesses);
    }

    /** The summary in a snapshot, or null; a malformed one is dropped without spoiling the rest. */
    static SummaryState parse(JSONObject root) {
        if (!root.has("summary") || root.isNull("summary")) return null;
        try {
            return new SummaryState(object(root.get("summary"), "summary"));
        } catch (JSONException error) {
            android.util.Log.w("IndigoDisplays", "summary-rejected reason=" + error.getMessage());
            return null;
        }
    }

    /** A name used as part of a file name: kept only when it is a plain one. */
    private static String picture(String value) {
        return value != null && value.matches("[A-Za-z0-9_]{1,64}") ? value : null;
    }

    private static int optional(JSONObject data, String key, int minimum, int maximum, int absent)
            throws JSONException {
        return !data.has(key) || data.isNull(key) ? absent : integer(data, key, minimum, maximum);
    }

    private static List<Integer> rows(JSONArray values) throws JSONException {
        List<Integer> result = new ArrayList<>(values.length());
        for (int i = 0; i < values.length(); i++)
            result.add(values.isNull(i) ? -1 : integer(values, i, 0, 63));
        return Collections.unmodifiableList(result);
    }

    private static int[] six(JSONArray values) throws JSONException {
        if (values.length() != 6) throw new JSONException("Expected six statistics");
        int[] result = new int[6];
        for (int i = 0; i < 6; i++) result[i] = integer(values, i, 0, 99999);
        return result;
    }
}
