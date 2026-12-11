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
 * The Pokédex as the game would show it now: the Pokédexes on offer, one
 * page of a list and one entry. Unseen species come with their number only,
 * and a species seen but not caught without its data, as in the game.
 */
public final class DexState {
    /** -1 is the National Pokédex. */
    public static final int NATIONAL = -1;

    public static final class Choice {
        /** The species in that Pokédex, 0 when unknown. */
        public final int dex, total, seen, owned;
        public final String name;

        Choice(JSONObject data) throws JSONException {
            dex = integer(data, "dex", -1, 62);
            name = string(data, "name", 64, false);
            total = data.has("total") ? integer(data, "total", 0, 99999) : 0;
            seen = integer(data, "seen", 0, 99999);
            owned = integer(data, "owned", 0, 99999);
        }
    }

    public static final class Row {
        public final int number;
        public final boolean seen, owned;
        public final String name, sprite;

        Row(JSONObject data) throws JSONException {
            number = integer(data, "number", 0, 99999);
            seen = flag(data, "seen");
            owned = seen && flag(data, "owned");
            name = seen ? string(data, "name", 64, true) : null;
            sprite = seen && data.has("sprite") ? nullableString(data, "sprite", 512) : null;
        }
    }

    /** A type the list can be filtered by: its row in the type pictures and its name. */
    public static final class TypeChoice {
        public final int row;
        public final String name;

        TypeChoice(JSONObject data) throws JSONException {
            row = integer(data, "row", 0, 63);
            name = string(data, "name", 32, true);
        }
    }

    /** Up to 40 rows of a Pokédex's list, from row {@code start} of {@code count}. */
    public static final class Page {
        public final int dex, start, count, seen, owned;
        public final String name;
        public final List<Row> rows;
        /** The filter the list was cut by ("fa" for none), and the types it can be cut by. */
        public final String filter;
        public final List<TypeChoice> types;

        Page(JSONObject data) throws JSONException {
            dex = integer(data, "dex", -1, 62);
            name = string(data, "name", 64, false);
            start = integer(data, "start", 0, 99999);
            count = integer(data, "count", 0, 99999);
            seen = integer(data, "seen", 0, 99999);
            owned = integer(data, "owned", 0, 99999);
            JSONArray values = array(data, "rows", 40);
            List<Row> parsed = new ArrayList<>(values.length());
            for (int i = 0; i < values.length(); i++) parsed.add(new Row(object(values.get(i), "row")));
            rows = Collections.unmodifiableList(parsed);
            filter = data.has("filter") ? string(data, "filter", 16, false) : "fa";
            List<TypeChoice> choices = new ArrayList<>();
            if (data.has("types") && !data.isNull("types")) {
                JSONArray typeValues = array(data, "types", 32);
                for (int i = 0; i < typeValues.length(); i++)
                    choices.add(new TypeChoice(object(typeValues.get(i), "type")));
            }
            types = Collections.unmodifiableList(choices);
        }
    }

    /** A place where a species lives, by the game's encounter tables, and how it is met there. */
    public static final class Place {
        public final String name;
        public final List<String> methods;

        Place(JSONObject data) throws JSONException {
            name = string(data, "name", 128, true);
            JSONArray values = array(data, "methods", 6);
            methods = Collections.unmodifiableList(TeamSnapshot.strings(values, 48));
        }
    }

    public static final class Entry {
        public final int dex, position, number;
        public final boolean owned;
        public final String name, sprite, category, text, footprint;
        /** The filter the entry's list was cut by. */
        public final String filter;
        /** The places the player has visited where it lives, and how many others there are; null when not told. */
        public final List<Place> places;
        public final int unvisited;
        /** Height in tenths of a metre and weight in tenths of a kilogram; 0 when not caught. */
        public final int height, weight;
        public final List<Integer> types;

        Entry(JSONObject data) throws JSONException {
            dex = integer(data, "dex", -1, 62);
            position = integer(data, "position", 0, 9999);
            number = integer(data, "number", 0, 99999);
            name = string(data, "name", 64, true);
            sprite = data.has("sprite") ? nullableString(data, "sprite", 512) : null;
            owned = flag(data, "owned");
            filter = data.has("filter") ? string(data, "filter", 16, false) : "fa";
            if (data.has("areas") && !data.isNull("areas")) {
                JSONObject areas = object(data.get("areas"), "areas");
                JSONArray values = array(areas, "places", 32);
                List<Place> parsed = new ArrayList<>(values.length());
                for (int i = 0; i < values.length(); i++) parsed.add(new Place(object(values.get(i), "place")));
                places = Collections.unmodifiableList(parsed);
                unvisited = integer(areas, "unvisited", 0, 9999);
            } else {
                places = null;
                unvisited = 0;
            }
            if (!owned) {
                category = text = footprint = null;
                height = weight = 0;
                types = Collections.emptyList();
                return;
            }
            category = string(data, "category", 64, true);
            height = integer(data, "height", 0, 99999);
            weight = integer(data, "weight", 0, 999999);
            text = string(data, "text", 600, true);
            footprint = data.has("footprint") ? nullableString(data, "footprint", 512) : null;
            JSONArray values = array(data, "types", 2);
            List<Integer> parsed = new ArrayList<>(values.length());
            for (int i = 0; i < values.length(); i++) parsed.add(values.isNull(i) ? -1 : integer(values, i, 0, 63));
            types = Collections.unmodifiableList(parsed);
        }
    }

    /** The Pokédexes on offer, or empty while the game has no Pokédex to show. */
    public final List<Choice> choices;
    public final Page page;
    public final Entry entry;

    private DexState(List<Choice> choices, Page page, Entry entry) {
        this.choices = choices;
        this.page = page;
        this.entry = entry;
    }

    /** The Pokédex parts of a snapshot, or null when it has none; malformed parts are dropped. */
    static DexState parse(JSONObject root) {
        if (!root.has("dexMenu")) return null;
        List<Choice> choices = new ArrayList<>();
        Page page = null;
        Entry entry = null;
        try {
            if (!root.isNull("dexMenu")) {
                JSONArray values = array(root, "dexMenu", 16);
                for (int i = 0; i < values.length(); i++) choices.add(new Choice(object(values.get(i), "dex")));
            }
            if (root.has("dex") && !root.isNull("dex")) page = new Page(object(root.get("dex"), "dex"));
            if (root.has("dexEntry") && !root.isNull("dexEntry"))
                entry = new Entry(object(root.get("dexEntry"), "dexEntry"));
        } catch (JSONException error) {
            android.util.Log.w("IndigoDisplays", "dex-rejected reason=" + error.getMessage());
            return new DexState(Collections.unmodifiableList(choices), null, null);
        }
        return new DexState(Collections.unmodifiableList(choices), page, entry);
    }
}
