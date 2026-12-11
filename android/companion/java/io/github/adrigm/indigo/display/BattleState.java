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
    /** The field as PokeDaisy's INFO view shows it, or null. */
    public final Info info;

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
        Info read = null;
        if (data.has("info") && !data.isNull("info")) {
            try {
                read = new Info(object(data.get("info"), "battle info"));
            } catch (JSONException error) {
                android.util.Log.w("IndigoDisplays", "battle-info-rejected reason=" + error.getMessage());
            }
        }
        info = read;
    }

    /** A Pokémon on the field. */
    public static final class Fighter {
        public final String name;
        public final int level;
        /** Rows in Graphics/UI/types.png. */
        public final List<Integer> types;
        /** A row in statuses.png, or -1. */
        public final int status;
        public final int hpPercent;
        /** The player's own: exact HP, and where it stands in the party (-1 if unknown). */
        public final int hp, totalHp, slot;
        public final String icon;

        private Fighter(JSONObject data) throws JSONException {
            name = string(data, "name", 64, true);
            level = integer(data, "level", 0, 999);
            types = rows(array(data, "types", 3));
            status = data.has("status") && !data.isNull("status") ? integer(data, "status", 0, 63) : -1;
            hpPercent = integer(data, "hpPercent", 0, 100);
            totalHp = data.has("totalHp") ? integer(data, "totalHp", 1, 99999) : -1;
            hp = data.has("hp") && totalHp > 0 ? integer(data, "hp", 0, totalHp) : -1;
            slot = data.has("slot") && !data.isNull("slot") ? integer(data, "slot", 0, 5) : -1;
            icon = data.has("icon") ? nullableString(data, "icon", 512) : null;
        }
    }

    /** One of the player's moves against the first opponent. */
    public static final class MoveInfo {
        public final String name;
        public final int typeIcon, pp, maxPp, power;
        /** Quarters of normal damage by type (0 immune, 2 half, 4 normal, 8 double...), or -1 when unknown. */
        public final int quarters;
        /** False for a status move, which does no damage. */
        public final boolean damaging;
        /** The estimated damage as a share of the opponent's HP, least and most, or null when not told. */
        public final int[] damage;
        /** Whether that damage knocks out what the opponent has left: 2 surely, 1 with a good roll, 0 not. */
        public final int ko;

        private MoveInfo(JSONObject data) throws JSONException {
            name = string(data, "name", 64, true);
            typeIcon = data.has("typeIcon") && !data.isNull("typeIcon") ? integer(data, "typeIcon", 0, 63) : -1;
            maxPp = integer(data, "maxPp", 0, 999);
            pp = integer(data, "pp", 0, 999);
            power = integer(data, "power", 0, 999);
            quarters = data.has("quarters") && !data.isNull("quarters") ? integer(data, "quarters", 0, 16) : -1;
            damaging = !data.has("damaging") || flag(data, "damaging");
            if (data.has("damage") && !data.isNull("damage")) {
                JSONArray range = array(data, "damage", 2);
                if (range.length() != 2) throw new JSONException("Damage needs two shares");
                int least = TeamSnapshot.integer(range, 0, 0, 999), most = TeamSnapshot.integer(range, 1, 0, 999);
                if (least > most) throw new JSONException("Damage range reversed");
                damage = new int[]{least, most};
                ko = data.has("ko") ? integer(data, "ko", 0, 2) : 0;
            } else {
                damage = null;
                ko = 0;
            }
        }
    }

    public static final class Info {
        public final List<Fighter> player, foe;
        public final List<MoveInfo> moves;
        /** Types the first opponent takes double (or more) from: {row, times}. */
        public final List<int[]> weak;
        public final List<Integer> resist, immune;

        private Info(JSONObject data) throws JSONException {
            player = fighters(array(data, "player", 3));
            foe = fighters(array(data, "foe", 3));
            JSONArray moveData = array(data, "moves", 4);
            List<MoveInfo> parsedMoves = new ArrayList<>();
            for (int i = 0; i < moveData.length(); i++) parsedMoves.add(new MoveInfo(object(moveData.get(i), "move")));
            moves = Collections.unmodifiableList(parsedMoves);
            JSONObject matchup = object(data.get("matchup"), "matchup");
            JSONArray weakData = array(matchup, "weak", 24);
            List<int[]> parsedWeak = new ArrayList<>();
            for (int i = 0; i < weakData.length(); i++) {
                JSONObject entry = object(weakData.get(i), "weak");
                parsedWeak.add(new int[]{integer(entry, "type", 0, 63), integer(entry, "times", 1, 4)});
            }
            weak = Collections.unmodifiableList(parsedWeak);
            resist = rows(array(matchup, "resist", 24));
            immune = rows(array(matchup, "immune", 24));
        }

        private static List<Fighter> fighters(JSONArray values) throws JSONException {
            List<Fighter> result = new ArrayList<>();
            for (int i = 0; i < values.length(); i++) result.add(new Fighter(object(values.get(i), "fighter")));
            return Collections.unmodifiableList(result);
        }
    }

    private static List<Integer> rows(JSONArray values) throws JSONException {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < values.length(); i++) result.add(TeamSnapshot.integer(values, i, 0, 63));
        return Collections.unmodifiableList(result);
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
        /** The Bag's pocket this choice opens (from 1), or -1; and whether it is the one shown (or the last ball thrown). */
        public final int pocket;
        public final boolean current;
        /** A party member the adapter thinks best to send out against the opponent. */
        public final boolean best;
        /** A Poké Ball of the Bag, offered beside the commands; {@link #current} marks the one thrown last. */
        public final boolean quick;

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
            best = data.has("best") && flag(data, "best");
            quick = data.has("quick") && flag(data, "quick");
        }
    }
}
