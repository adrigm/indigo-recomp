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

/** Regional position and one page of the bag, parsed on the snapshot feed. */
public final class ExplorationState {
    private ExplorationState() {}

    public static final class MapPosition {
        public final String area;
        public final String region;
        public final Integer regionId;
        public final Integer x;
        public final Integer y;
        public final Integer iconX;
        public final Integer iconY;
        public final String imagePath;
        public final List<Overlay> overlays;
        public final boolean visited;
        public final boolean mapUnlocked;
        public final String positionSource;
        /** The player's marker in Graphics/UI/Town Map, or null. */
        public final String playerIcon;
        /** The Town Map's names for the player's square: the place and its point of interest, or null. */
        public final String place;
        public final String details;
        /** Where the Pokérider can fly from here, or empty. */
        public final List<FlyPoint> fly;
        /** The wild Pokémon of the map the player is on, by how they are met, or empty. */
        public final List<EncounterGroup> encounters;

        private MapPosition(JSONObject data) throws JSONException {
            area = string(data, "area", 120, true);
            region = nullableString(data, "region", 120);
            regionId = coordinate(data, "regionId");
            x = coordinate(data, "x");
            y = coordinate(data, "y");
            iconX = coordinate(data, "iconX");
            iconY = coordinate(data, "iconY");
            imagePath = nullableString(data, "imagePath", 512);
            JSONArray entries = array(data, "overlays", 32);
            List<Overlay> layers = new ArrayList<>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                layers.add(new Overlay(object(entries.get(i), "overlay")));
            }
            overlays = Collections.unmodifiableList(layers);
            visited = flag(data, "visited");
            mapUnlocked = flag(data, "mapUnlocked");
            positionSource = string(data, "positionSource", 32, false);
            playerIcon = data.has("playerIcon") ? nullableString(data, "playerIcon", 512) : null;
            place = data.has("place") ? nullableString(data, "place", 128) : null;
            details = data.has("details") ? nullableString(data, "details", 128) : null;
            List<FlyPoint> points = new ArrayList<>();
            if (data.has("fly") && !data.isNull("fly")) {
                JSONArray values = array(data, "fly", 64);
                for (int i = 0; i < values.length(); i++) points.add(new FlyPoint(object(values.get(i), "fly")));
            }
            fly = Collections.unmodifiableList(points);
            List<EncounterGroup> groups = new ArrayList<>();
            if (data.has("encounters") && !data.isNull("encounters")) {
                JSONArray values = array(data, "encounters", 8);
                for (int i = 0; i < values.length(); i++)
                    groups.add(new EncounterGroup(object(values.get(i), "encounters")));
            }
            encounters = Collections.unmodifiableList(groups);
        }

        static MapPosition parse(JSONObject root) throws JSONException {
            return root.isNull("map") ? null : new MapPosition(object(root.get("map"), "map"));
        }
    }

    /** How some wild Pokémon are met on this map (Hierba, Surfeando...), and which. */
    public static final class EncounterGroup {
        public final String method;
        public final List<WildSpecies> species;

        private EncounterGroup(JSONObject data) throws JSONException {
            method = string(data, "method", 64, true);
            JSONArray values = array(data, "species", 16);
            List<WildSpecies> parsed = new ArrayList<>(values.length());
            for (int i = 0; i < values.length(); i++) parsed.add(new WildSpecies(object(values.get(i), "species")));
            species = Collections.unmodifiableList(parsed);
        }
    }

    /** A wild species: its icon, and its name only once seen, as the game's encounter list shows it. */
    public static final class WildSpecies {
        public final boolean seen, owned;
        public final String name, icon;

        private WildSpecies(JSONObject data) throws JSONException {
            seen = flag(data, "seen");
            owned = seen && flag(data, "owned");
            name = seen && data.has("name") ? nullableString(data, "name", 64) : null;
            icon = data.has("icon") ? nullableString(data, "icon", 512) : null;
        }
    }

    /** A Town Map point the Pokérider can fly to: its index in the region's points, its square and name. */
    public static final class FlyPoint {
        public final int id, x, y;
        /** The square's name and point of interest, as the fly screen shows them under its cursor. */
        public final String name, details;

        private FlyPoint(JSONObject data) throws JSONException {
            id = integer(data, "id", 0, 4095);
            x = integer(data, "x", 0, 4096);
            y = integer(data, "y", 0, 4096);
            name = data.isNull("name") ? null : string(data, "name", 128, true);
            details = !data.has("details") || data.isNull("details") ? null : string(data, "details", 128, true);
        }
    }

    public static final class Overlay {
        public final String imagePath;
        public final int x;
        public final int y;

        private Overlay(JSONObject data) throws JSONException {
            imagePath = string(data, "imagePath", 512, false);
            x = integer(data, "x", -131072, 131072);
            y = integer(data, "y", -131072, 131072);
        }
    }

    public static final class Bag {
        /** Items in one page of a pocket, as the game sends them (Exploration::PAGE_SIZE). */
        public static final int PAGE_SIZE = 40;
        public final List<Pocket> pockets;
        public final int pocket;
        public final int page;
        public final int pageCount;
        /** Items in the whole pocket, over all its pages. */
        public final int count;
        public final List<Item> items;

        private Bag(JSONObject data) throws JSONException {
            pocket = integer(data, "pocket", 0, 64);
            pageCount = integer(data, "pageCount", 1, 1000);
            page = integer(data, "page", 0, pageCount - 1);
            count = data.has("count") ? integer(data, "count", 0, 1000 * PAGE_SIZE) : -1;
            JSONArray sections = array(data, "pockets", 64);
            List<Pocket> parsedPockets = new ArrayList<>(sections.length());
            for (int i = 0; i < sections.length(); i++) {
                parsedPockets.add(new Pocket(object(sections.get(i), "pocket")));
            }
            pockets = Collections.unmodifiableList(parsedPockets);
            JSONArray entries = array(data, "items", 40);
            List<Item> parsedItems = new ArrayList<>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                parsedItems.add(new Item(object(entries.get(i), "item")));
            }
            items = Collections.unmodifiableList(parsedItems);
        }

        static Bag parse(JSONObject root) throws JSONException {
            return root.isNull("bag") ? null : new Bag(object(root.get("bag"), "bag"));
        }
    }

    public static final class Pocket {
        public final int id;
        public final String name;

        private Pocket(JSONObject data) throws JSONException {
            id = integer(data, "id", 1, 64);
            name = string(data, "name", 96, false);
        }
    }

    public static final class Item {
        public final String id;
        public final String name;
        public final int pocket;
        public final int quantity;
        public final String description;
        public final boolean usable;
        /** Whether the Bag writes the quantity; key items show {@link #register} instead. */
        public final boolean showQuantity;
        /** 2: registered for the Ready Menu, 1: could be, 0: neither. */
        public final int register;

        private Item(JSONObject data) throws JSONException {
            id = string(data, "id", 96, false);
            name = string(data, "name", 128, false);
            pocket = integer(data, "pocket", 1, 64);
            quantity = integer(data, "quantity", 1, Integer.MAX_VALUE);
            description = string(data, "description", 640, true);
            usable = data.has("usable") && flag(data, "usable");
            showQuantity = !data.has("showQuantity") || flag(data, "showQuantity");
            register = data.has("register") ? integer(data, "register", 0, 2) : 0;
        }
    }

    private static Integer coordinate(JSONObject data, String key) throws JSONException {
        return data.isNull(key) ? null : integer(data, key, 0, 131072);
    }
}
