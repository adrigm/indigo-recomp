// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable state from the active game. Parsing belongs on the feed's worker thread. */
public final class TeamSnapshot {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_DEPTH = 8;

    public final int protocolVersion;
    public final String sessionId;
    public final long revision;
    public final String scene;
    public final List<String> capabilities;
    public final List<Member> party;
    public final ExplorationState.MapPosition map;
    public final ExplorationState.Bag bag;
    public final boolean explorationReady;
    public final BattleState battle;
    public final PauseMenuState menu;
    /** The party member the panel's summary shows, while it is open; otherwise null. */
    public final SummaryState summary;
    /** The trainer card, while the panel shows it; otherwise null. */
    public final CardState card;
    /** The Nuzlocke challenge's rules, while the panel shows them; otherwise null. */
    public final ChallengeState challenge;
    /** The Pokédex, while the panel shows it; otherwise null. */
    public final DexState dex;
    /** Money, play time, badges and Pokédex counts, while Inicio shows them; otherwise null. */
    public final TrainerState trainer;
    /** The menu frame chosen in the game's options, a name in Graphics/Windowskins, or null. */
    public final String menuSkin;
    /** The game's sound effect volume, 0 to 100, or -1 when unknown. */
    public final int seVolume;
    /**
     * The language the game runs in: es or en; empty when the game has no
     * choice of language (the Spanish edition); null when it is not known yet.
     */
    public final String language;

    private TeamSnapshot(String sessionId, long revision, String scene,
            List<String> capabilities, List<Member> party, JSONObject root) throws JSONException {
        this.protocolVersion = PROTOCOL_VERSION;
        this.sessionId = sessionId;
        this.revision = revision;
        this.scene = scene;
        this.capabilities = immutable(capabilities);
        this.party = immutable(party);
        map = ExplorationState.MapPosition.parse(root);
        bag = ExplorationState.Bag.parse(root);
        explorationReady = root.has("explorationReady") && flag(root, "explorationReady");
        battle = BattleState.parse(root);
        menu = PauseMenuState.parse(root);
        summary = SummaryState.parse(root);
        card = CardState.parse(root);
        challenge = ChallengeState.parse(root);
        dex = DexState.parse(root);
        trainer = TrainerState.parse(root);
        JSONObject look = root.isNull("look") ? null : object(root.get("look"), "look");
        String skin = look == null || look.isNull("menuSkin") ? null : string(look, "menuSkin", 64, false);
        menuSkin = skin != null && skin.matches("[A-Za-z0-9 _.'()+-]{1,64}") ? skin : null;
        seVolume = look == null || look.isNull("seVolume") ? -1 : integer(look, "seVolume", 0, 100);
        language = look == null || !look.has("language") || look.isNull("language") ? null
                : Lang.fromGame(string(look, "language", 16, true));
    }

    public static final class Member {
        public final String id;
        public final String name;
        public final String species;
        public final String speciesId;
        public final int level;
        public final int hp;
        public final int maxHp;
        public final String status;
        public final String item;
        /** The held item's id, the name of its picture in Graphics/Items, or null. */
        public final String itemId;
        public final String iconPath;
        /** 0 male, 1 female, 2 genderless, as the game counts them. */
        public final int gender;
        public final boolean shiny;
        public final boolean egg;
        /** Row in Graphics/UI/statuses.png the party screen shows, or -1. */
        public final int statusIcon;
        public final List<String> types;
        /** Row of each type in Graphics/UI/types.png, -1 when unknown. */
        public final List<Integer> typeIcons;
        public final List<Move> moves;

        private Member(JSONObject object) throws JSONException {
            id = string(object, "id", 128, false);
            name = string(object, "name", 128, false);
            species = string(object, "species", 128, false);
            speciesId = string(object, "speciesId", 128, false);
            level = integer(object, "level", 1, Integer.MAX_VALUE);
            maxHp = integer(object, "maxHp", 1, Integer.MAX_VALUE);
            hp = integer(object, "hp", 0, maxHp);
            status = nullableString(object, "status", 128);
            item = nullableString(object, "item", 128);
            String itemName = object.has("itemId") ? nullableString(object, "itemId", 64) : null;
            itemId = itemName != null && itemName.matches("[A-Za-z0-9_]{1,64}") ? itemName : null;
            // This model never opens paths. The view must resolve icons under the imported game.
            iconPath = nullableString(object, "iconPath", 512);
            gender = object.has("gender") ? integer(object, "gender", 0, 2) : 2;
            shiny = object.has("shiny") && flag(object, "shiny");
            egg = object.has("egg") && flag(object, "egg");
            statusIcon = object.has("statusIcon") && !object.isNull("statusIcon")
                    ? integer(object, "statusIcon", 0, 63) : -1;
            types = immutable(strings(array(object, "types", 4), 128));
            List<Integer> rows = new ArrayList<>(types.size());
            JSONArray icons = object.has("typeIcons") ? array(object, "typeIcons", 4) : new JSONArray();
            for (int i = 0; i < types.size(); i++)
                rows.add(i < icons.length() && !icons.isNull(i) ? integer(icons, i, 0, 63) : -1);
            typeIcons = immutable(rows);
            JSONArray entries = array(object, "moves", 8);
            List<Move> parsed = new ArrayList<>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                parsed.add(new Move(object(entries.get(i), "move")));
            }
            moves = immutable(parsed);
        }
    }

    public static final class Move {
        public final String id;
        public final String name;
        public final int pp;
        public final int maxPp;
        /** Row of the move's type in Graphics/UI/types.png, or -1. */
        public final int typeIcon;

        private Move(JSONObject object) throws JSONException {
            id = string(object, "id", 128, false);
            name = string(object, "name", 128, false);
            maxPp = integer(object, "maxPp", 0, Integer.MAX_VALUE);
            pp = integer(object, "pp", 0, maxPp);
            typeIcon = object.has("typeIcon") && !object.isNull("typeIcon")
                    ? integer(object, "typeIcon", 0, 63) : -1;
        }
    }

    private static <T> List<T> immutable(List<T> values) {
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    /** Strict UTF-8 and numeric types; unknown object fields/capability names remain compatible. */
    public static TeamSnapshot parse(byte[] payload) {
        if (payload == null || payload.length == 0 || payload.length > MAX_BYTES) {
            throw new IllegalArgumentException("Party payload size is invalid");
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload)).toString();
            checkDepth(text);
            JSONObject root;
            try (JsonReader reader = new JsonReader(new StringReader(text))) {
                reader.setLenient(false);
                root = object(readValue(reader), "root");
                if (reader.peek() != JsonToken.END_DOCUMENT) {
                    throw invalid("Trailing party JSON content");
                }
            }
            if (integer(root, "protocolVersion", 1, Integer.MAX_VALUE) != PROTOCOL_VERSION) {
                throw invalid("Unsupported party protocol version");
            }
            String session = string(root, "sessionId", 128, false);
            long revision = number(root, "revision");
            if (revision <= 0) {
                throw invalid("Party revision must be positive");
            }
            String scene = string(root, "scene", 128, false);
            List<String> capabilities = strings(array(root, "capabilities", 64), 128);
            JSONArray entries = array(root, "party", 6);
            List<Member> party = new ArrayList<>(entries.length());
            for (int i = 0; i < entries.length(); i++) {
                party.add(new Member(object(entries.get(i), "member")));
            }
            return new TeamSnapshot(session, revision, scene, capabilities, party, root);
        } catch (JSONException | IOException error) {
            throw new IllegalArgumentException("Malformed party snapshot", error);
        }
    }

    private static Object readValue(JsonReader reader) throws IOException, JSONException {
        switch (reader.peek()) {
            case BEGIN_OBJECT: {
                JSONObject result = new JSONObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (result.has(name)) {
                        throw invalid("Duplicate JSON property");
                    }
                    result.put(name, readValue(reader));
                }
                reader.endObject();
                return result;
            }
            case BEGIN_ARRAY: {
                JSONArray result = new JSONArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    result.put(readValue(reader));
                }
                reader.endArray();
                return result;
            }
            case STRING:
                return reader.nextString();
            case NUMBER: {
                String value = reader.nextString();
                try {
                    if (value.matches("-?(0|[1-9][0-9]*)")) {
                        return Long.parseLong(value);
                    }
                    double parsed = Double.parseDouble(value);
                    if (Double.isNaN(parsed) || Double.isInfinite(parsed)) {
                        throw invalid("Non-finite JSON number");
                    }
                    return parsed;
                } catch (NumberFormatException error) {
                    throw invalid("JSON integer exceeds supported range");
                }
            }
            case BOOLEAN:
                return reader.nextBoolean();
            case NULL:
                reader.nextNull();
                return JSONObject.NULL;
            default:
                throw invalid("Unexpected JSON token");
        }
    }

    private static void checkDepth(String text) throws JSONException {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (quoted) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    quoted = false;
                }
            } else if (current == '"') {
                quoted = true;
            } else if (current == '{' || current == '[') {
                if (++depth > MAX_DEPTH) {
                    throw invalid("Party JSON nesting is too deep");
                }
            } else if (current == '}' || current == ']') {
                if (--depth < 0) {
                    throw invalid("Unbalanced party JSON");
                }
            }
        }
        if (quoted || depth != 0) {
            throw invalid("Incomplete party JSON");
        }
    }

    static JSONObject object(Object value, String name) throws JSONException {
        if (!(value instanceof JSONObject)) {
            throw invalid("Expected " + name + " object");
        }
        return (JSONObject) value;
    }

    static JSONArray array(JSONObject object, String key, int maximum) throws JSONException {
        Object value = object.get(key);
        if (!(value instanceof JSONArray) || ((JSONArray) value).length() > maximum) {
            throw invalid("Invalid array: " + key);
        }
        return (JSONArray) value;
    }

    static List<String> strings(JSONArray values, int maximumLength) throws JSONException {
        List<String> result = new ArrayList<>(values.length());
        for (int i = 0; i < values.length(); i++) {
            result.add(string(values.get(i), "array item", maximumLength, false));
        }
        return result;
    }

    static String string(JSONObject object, String key, int maximum, boolean empty)
            throws JSONException {
        return string(object.get(key), key, maximum, empty);
    }

    private static String string(Object value, String key, int maximum, boolean empty)
            throws JSONException {
        if (!(value instanceof String)) {
            throw invalid("Expected string: " + key);
        }
        String text = (String) value;
        if ((!empty && text.isEmpty()) || text.length() > maximum) {
            throw invalid("Invalid string length: " + key);
        }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0x20 || ch == 0x7f) {
                throw invalid("Control character in " + key);
            }
            if (Character.isHighSurrogate(ch)) {
                if (++i >= text.length() || !Character.isLowSurrogate(text.charAt(i))) {
                    throw invalid("Unpaired Unicode surrogate");
                }
            } else if (Character.isLowSurrogate(ch)) {
                throw invalid("Unpaired Unicode surrogate");
            }
        }
        return text;
    }

    static String nullableString(JSONObject object, String key, int maximum)
            throws JSONException {
        Object value = object.get(key);
        return value == JSONObject.NULL ? null : string(value, key, maximum, true);
    }

    private static long number(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (!(value instanceof Integer) && !(value instanceof Long)) {
            throw invalid("Expected integer: " + key);
        }
        return ((Number) value).longValue();
    }

    static int integer(JSONObject object, String key, int minimum, int maximum)
            throws JSONException {
        long value = number(object, key);
        if (value < minimum || value > maximum) {
            throw invalid("Integer out of range: " + key);
        }
        return (int) value;
    }

    static int integer(JSONArray array, int index, int minimum, int maximum) throws JSONException {
        Object value = array.get(index);
        if (!(value instanceof Integer) && !(value instanceof Long)) throw invalid("Expected integer at " + index);
        long number = ((Number) value).longValue();
        if (number < minimum || number > maximum) throw invalid("Integer out of range at " + index);
        return (int) number;
    }

    static boolean flag(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (!(value instanceof Boolean)) throw invalid("Expected boolean: " + key);
        return (Boolean) value;
    }

    private static JSONException invalid(String message) {
        return new JSONException(message);
    }
}
