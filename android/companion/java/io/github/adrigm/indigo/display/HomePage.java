// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Inicio, laid out as PokeDaisy's home screen: the party in two columns of
 * cards on the left; on the right a piece of the region map around the player
 * and the trainer's box (play time, badges, Pokédex); a row of shortcuts at
 * the foot. A card opens the Pokémon's summary, the map opens Mapa, the
 * trainer's box opens the card, and the shortcuts run in the game as its own
 * pause menu does.
 */
final class HomePage extends PixelView {
    interface Listener {
        void showMember(int slot);
        void showMap();
        void showCard();
        /** A shortcut, by its pause-menu id. */
        void choose(String id);
    }

    private static final int MARGIN = 6, GAP = 6, SHORTCUTS = 54, HEADER = 22;
    private static final int PARTY = 6, MAP = 6, TRAINER = 7, FIRST_SHORTCUT = 8;
    /** The shortcuts, in the order they are offered; the first five the game reports are shown. */
    private static final String[] SHORTCUT_ORDER = {"save", "rider", "vial", "radar", "repel", "options", "card"};
    private static final int MAX_SHORTCUTS = 5;
    private static final long TICK = 250;

    private final Listener listener;
    private final List<PauseMenuState.Choice> shortcuts = new ArrayList<>();
    private final int[][] boxes = new int[FIRST_SHORTCUT + MAX_SHORTCUTS][];
    private ExplorationPanel.MapLoader loader;
    private MenuSounds sounds;
    private TeamSnapshot snapshot;
    private List<TeamSnapshot.Member> party = new ArrayList<>();
    private ExplorationState.MapPosition position;
    private TrainerState trainer;
    private PauseMenuState menu;
    private boolean connected, usable, focused;
    private int cursor;
    private Bitmap map;
    private String mapKey;
    private long generation;
    private boolean loading;
    private boolean ticking;
    private final Runnable tick = () -> {
        ticking = false;
        redraw();
        scheduleTick();
    };

    HomePage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Inicio", "Home"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void setLoader(ExplorationPanel.MapLoader value) {
        loader = value;
        mapKey = null;
    }

    void setPanelFocus(boolean value) {
        if (focused == value) return;
        focused = value;
        redraw();
    }

    /** Puts the cursor on the first card, as the pause menu does when it opens. */
    void resetCursor() {
        cursor = 0;
        redraw();
    }

    /** The trainer is kept between snapshots that leave it out. */
    TrainerState trainer() {
        return trainer;
    }

    void render(TeamSnapshot next, boolean connected, boolean canUse) {
        snapshot = next;
        this.connected = connected;
        usable = canUse;
        party = next == null ? new ArrayList<>() : next.party;
        if (next != null && next.trainer != null) trainer = next.trainer;
        if (next != null && next.menu != null) menu = next.menu;
        if (next != null && next.map != null) position = next.map;
        shortcuts.clear();
        if (menu != null) {
            List<PauseMenuState.Choice> all = new ArrayList<>(menu.entries);
            all.addAll(menu.shortcuts);
            for (String id : SHORTCUT_ORDER) {
                if (shortcuts.size() >= MAX_SHORTCUTS) break;
                for (PauseMenuState.Choice choice : all)
                    if (choice.id.equals(id)) { shortcuts.add(choice); break; }
            }
        }
        if (!valid(cursor)) cursor = firstValid();
        loadMap();
        redraw();
        scheduleTick();
    }

    private void loadMap() {
        String path = position == null ? null : position.imagePath;
        if (!connected || path == null || path.trim().isEmpty()) {
            if (position != null && path == null) {
                map = null;
                mapKey = null;
                loading = false;
                generation++;
            }
            return;
        }
        String key = path + "|" + position.regionId;
        for (ExplorationState.Overlay overlay : position.overlays)
            key += "|" + overlay.imagePath + ":" + overlay.x + ":" + overlay.y;
        if (key.equals(mapKey) || loader == null) return;
        mapKey = key;
        final long current = ++generation;
        loading = true;
        loader.load(position, new ExplorationPanel.MapLoader.Callback() {
            @Override public void loaded(Bitmap bitmap, int width, int height) {
                post(() -> {
                    if (current != generation) return;
                    loading = false;
                    map = bitmap;
                    redraw();
                });
            }

            @Override public void unavailable() {
                post(() -> {
                    if (current != generation) return;
                    loading = false;
                    map = null;
                    redraw();
                });
            }
        });
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        ticking = false;
        super.onDetachedFromWindow();
    }

    private void scheduleTick() {
        if (ticking || !isShown() || party.isEmpty()) return;
        ticking = true;
        postDelayed(tick, TICK - SystemClock.uptimeMillis() % TICK + 1);
    }

    @Override protected void onVisibilityChanged(android.view.View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE) scheduleTick();
    }

    // ------------------------------------------------------------------ controller

    private boolean valid(int index) {
        if (index < PARTY) return index < party.size();
        if (index == MAP || index == TRAINER) return true;
        return index - FIRST_SHORTCUT < shortcuts.size();
    }

    private int firstValid() {
        return party.isEmpty() ? MAP : 0;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (event.getRepeatCount() == 0) choose(cursor);
            return true;
        }
        int next = move(cursor, key);
        if (next < 0) return false;
        if (next != cursor && valid(next)) {
            cursor = next;
            if (sounds != null) sounds.play(MenuSounds.CURSOR);
            redraw();
        }
        return true;
    }

    /** Where a direction leads from a cell; -1 for a key that is not a direction. */
    private int move(int from, int key) {
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP, down = key == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean left = key == KeyEvent.KEYCODE_DPAD_LEFT, right = key == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!up && !down && !left && !right) return -1;
        int count = shortcuts.size();
        if (from < PARTY) {
            int column = from % 2, row = from / 2;
            if (left) return column == 1 ? from - 1 : from;
            if (right) {
                if (column == 0 && from + 1 < party.size()) return from + 1;
                return row == 0 ? MAP : TRAINER;
            }
            if (up) return row > 0 ? from - 2 : from;
            // down
            if (from + 2 < party.size()) return from + 2;
            return count > 0 ? FIRST_SHORTCUT + Math.min(count - 1, column) : from;
        }
        if (from == MAP) {
            if (down) return TRAINER;
            if (left) return party.isEmpty() ? MAP : Math.min(1, party.size() - 1);
            return MAP;
        }
        if (from == TRAINER) {
            if (up) return MAP;
            if (down) return count > 0 ? FIRST_SHORTCUT + Math.max(0, count - 2) : TRAINER;
            if (left) return party.isEmpty() ? TRAINER : Math.min(party.size() - 1, party.size() > 3 ? 3 : party.size() - 1);
            return TRAINER;
        }
        int index = from - FIRST_SHORTCUT;
        if (left) return index > 0 ? from - 1 : from;
        if (right) return index + 1 < count ? from + 1 : from;
        if (up) {
            if (index >= count / 2 + (count > 2 ? 1 : 0) || party.isEmpty()) return TRAINER;
            int last = party.size() - 1;
            int column = Math.min(index, 1);
            int target = last - (last % 2) + column;
            return target <= last ? target : last;
        }
        return from;
    }

    private void choose(int index) {
        if (!valid(index)) return;
        if (index < PARTY) {
            play(MenuSounds.DECISION);
            listener.showMember(index);
        } else if (index == MAP) {
            play(MenuSounds.DECISION);
            listener.showMap();
        } else if (index == TRAINER) {
            play(MenuSounds.DECISION);
            listener.showCard();
        } else {
            PauseMenuState.Choice choice = shortcuts.get(index - FIRST_SHORTCUT);
            if (!usable && !"card".equals(choice.id)) {
                play(MenuSounds.BUZZER);
                return;
            }
            play(MenuSounds.DECISION);
            listener.choose(choice.id);
        }
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    @Override protected boolean tap(int x, int y) {
        for (int index = 0; index < boxes.length; index++) {
            int[] box = boxes[index];
            if (box == null || !valid(index)) continue;
            if (x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3]) {
                cursor = index;
                redraw();
                choose(index);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        DaisyStyle.backdrop(pixels, width, height);
        for (int i = 0; i < boxes.length; i++) boxes[i] = null;
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);

        int top = MARGIN;
        int bodyHeight = height - top - SHORTCUTS - 2 * GAP;
        int partyWidth = (width - 2 * MARGIN - GAP) * 49 / 100;
        int rightLeft = MARGIN + partyWidth + GAP;
        int rightWidth = width - MARGIN - rightLeft;

        if (!connected && snapshot == null) {
            DaisyStyle.box(pixels, MARGIN, top, width - 2 * MARGIN, bodyHeight);
            DaisyStyle.text(pixels, font, Lang.t("En pausa", "Paused"), MARGIN, top, width - 2 * MARGIN, bodyHeight,
                    Pixels.CENTER, DaisyStyle.MUTED);
        } else {
            party(pixels, font, small, MARGIN, top, partyWidth, bodyHeight);
            int mapHeight = bodyHeight * 57 / 100;
            mapBox(pixels, font, small, rightLeft, top, rightWidth, mapHeight);
            trainerBox(pixels, font, small, rightLeft, top + mapHeight + GAP, rightWidth, bodyHeight - mapHeight - GAP);
        }
        shortcutRow(pixels, small, MARGIN, height - MARGIN - SHORTCUTS, width - 2 * MARGIN, SHORTCUTS);
        if (focused && valid(cursor) && boxes[cursor] != null) {
            int[] box = boxes[cursor];
            DaisyStyle.cursor(pixels, box[0], box[1], box[2], box[3]);
        }
    }

    private void party(Pixels pixels, Pixels.Font font, Pixels.Font small, int x, int y, int width, int height) {
        int cardWidth = (width - GAP) / 2;
        int cardHeight = (height - 2 * GAP) / 3;
        for (int slot = 0; slot < PARTY; slot++) {
            int cx = x + (slot % 2) * (cardWidth + GAP);
            int cy = y + (slot / 2) * (cardHeight + GAP);
            if (slot >= party.size()) {
                DaisyStyle.box(pixels, cx, cy, cardWidth, cardHeight, DaisyStyle.FILL_EMPTY);
                continue;
            }
            boxes[slot] = new int[]{cx, cy, cardWidth, cardHeight};
            card(pixels, font, small, party.get(slot), slot == cursor && focused, cx, cy, cardWidth, cardHeight);
        }
        if (party.isEmpty() && connected) {
            DaisyStyle.text(pixels, small,
                    snapshot == null ? Lang.t("Cargando…", "Loading…") : Lang.t("Sin Pokémon", "No Pokémon"), x, y,
                    width, height, Pixels.CENTER, DaisyStyle.MUTED);
        }
    }

    private void card(Pixels pixels, Pixels.Font font, Pixels.Font small, TeamSnapshot.Member member, boolean chosen,
            int x, int y, int width, int height) {
        DaisyStyle.box(pixels, x, y, width, height, chosen ? DaisyStyle.FILL_LIGHT : DaisyStyle.FILL);
        boolean fainted = !member.egg && member.hp <= 0;
        // Name across the top; the icon under it on the left, level and status beside the icon.
        String name = name(member);
        Pixels.Font nameFont = DaisyStyle.fit(pixels, art, name, width - 16);
        DaisyStyle.text(pixels, nameFont, name, x + 8, y + 4, width - 16, 24, Pixels.LEFT, DaisyStyle.WHITE);
        int iconArea = Math.min(64, height - 60);
        icon(pixels, member, chosen, x + 6 + iconArea / 2, y + 26 + iconArea / 2, fainted);
        int textLeft = x + 10 + iconArea;
        int textWidth = x + width - 8 - textLeft;
        if (!member.egg) {
            DaisyStyle.text(pixels, small, Lang.t("Nv.", "Lv.") + member.level, textLeft, y + 30, textWidth, 20,
                    Pixels.RIGHT, DaisyStyle.YELLOW);
            String status = fainted ? Lang.t("DEB", "FNT") : member.status;
            if (status != null && !status.isEmpty())
                DaisyStyle.text(pixels, small, status.length() > 4 ? status.substring(0, 4) : status, textLeft,
                        y + 52, textWidth, 20, Pixels.RIGHT, DaisyStyle.ORANGE);
            int barTop = y + height - 30;
            DaisyStyle.hpBar(pixels, x + 8, barTop, width - 16, 8, member.hp, member.maxHp);
            DaisyStyle.text(pixels, small, member.hp + "/" + member.maxHp, x + 8, barTop + 8, width - 16, 18,
                    Pixels.RIGHT, DaisyStyle.WHITE);
            if (member.item != null && !member.item.isEmpty())
                DaisyStyle.text(pixels, small, Lang.t("Objeto", "Item"), x + 8, barTop + 8, width / 2, 18, Pixels.LEFT,
                        DaisyStyle.DIM);
        }
    }

    /** The party icon, moving as in TeamPage: two frames, slower with less HP. */
    private void icon(Pixels pixels, TeamSnapshot.Member member, boolean chosen, int cx, int cy, boolean fainted) {
        String[] where = GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null || art == null ? null : art.image(where[0], where[1]);
        if (sheet == null) return;
        int size = sheet.getHeight();
        int frames = Math.max(1, sheet.getWidth() / Math.max(1, size));
        int frame = 0;
        if (frames > 1 && !fainted) {
            long duration = TICK;
            if (member.hp <= member.maxHp / 4) duration *= 4;
            else if (member.hp <= member.maxHp / 2) duration *= 2;
            frame = (int) (frames * (SystemClock.uptimeMillis() % duration) / duration);
        }
        int dy = chosen ? (frame >= frames / 2 ? -2 : 2) : 0;
        if (fainted) pixels.alpha(150);
        pixels.image(sheet, frame * size, 0, size, size, cx - size / 2, cy - size / 2 + dy);
        pixels.alpha(255);
    }

    private void mapBox(Pixels pixels, Pixels.Font font, Pixels.Font small, int x, int y, int width, int height) {
        boxes[MAP] = new int[]{x, y, width, height};
        DaisyStyle.box(pixels, x, y, width, height);
        String place = position == null ? null : clean(position.place) != null ? position.place : clean(position.area);
        DaisyStyle.bar(pixels, x + 3, y + 3, width - 6, HEADER);
        DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, place == null ? Lang.t("MAPA", "MAP") : place, width - 16),
                place == null ? Lang.t("MAPA", "MAP") : place, x + 8, y + 3, width - 16, HEADER, Pixels.LEFT,
                        DaisyStyle.WHITE);
        int innerLeft = x + 4, innerTop = y + 4 + HEADER, innerWidth = width - 8, innerHeight = height - 8 - HEADER;
        String message = null;
        if (!connected) message = Lang.t("En pausa", "Paused");
        else if (position == null) message = Lang.t("Cargando…", "Loading…");
        else if (clean(position.imagePath) == null)
            message = position.mapUnlocked ? Lang.t("No hay mapa de esta zona.",
                    "There is no map of this area.") : Lang.t("Necesitas el mapa o la Pokégear.",
                    "You need the Town Map or the Pokégear.");
        else if (map == null) message = loading ? Lang.t("Cargando mapa…",
                "Loading map…") : Lang.t("Mapa no disponible.", "Map not available.");
        // Without a map to show, the box shows the wild Pokémon of the zone, as the game's encounter list.
        if (message != null && connected && clean(position == null ? null : position.imagePath) == null
                && WildList.any(position)) {
            WildList.draw(pixels, art, small, position.encounters, innerLeft + 6, innerTop + 2, innerWidth - 12,
                    innerHeight - 4, 32);
            return;
        }
        if (message != null) {
            List<String> lines = pixels.wrap(small, message, innerWidth - 16, 3);
            int lineHeight = 20, start = innerTop + (innerHeight - lines.size() * lineHeight) / 2;
            for (int i = 0; i < lines.size(); i++)
                DaisyStyle.text(pixels, small, lines.get(i), innerLeft + 8, start + i * lineHeight, innerWidth - 16,
                        lineHeight, Pixels.CENTER, DaisyStyle.MUTED);
            return;
        }
        // The map at its own size, centred on the player when the game says where they are.
        int centerX = position.iconX != null ? position.iconX : map.getWidth() / 2;
        int centerY = position.iconY != null ? position.iconY : map.getHeight() / 2;
        int left = innerLeft + innerWidth / 2 - centerX;
        int top = innerTop + innerHeight / 2 - centerY;
        left = Math.min(innerLeft, Math.max(innerLeft + innerWidth - map.getWidth(), left));
        top = Math.min(innerTop, Math.max(innerTop + innerHeight - map.getHeight(), top));
        if (map.getWidth() < innerWidth) left = innerLeft + (innerWidth - map.getWidth()) / 2;
        if (map.getHeight() < innerHeight) top = innerTop + (innerHeight - map.getHeight()) / 2;
        pixels.rect(innerLeft, innerTop, innerWidth, innerHeight, DaisyStyle.EDGE);
        pixels.canvas().save();
        pixels.canvas().clipRect(innerLeft, innerTop, innerLeft + innerWidth, innerTop + innerHeight);
        pixels.image(map, left, top);
        if (position.iconX != null && position.iconY != null) {
            int px = left + position.iconX, py = top + position.iconY;
            String[] where = GameFiles.picture(position.playerIcon);
            Bitmap icon = where == null || art == null ? null : art.image(where[0], where[1]);
            if (icon != null) pixels.image(icon, px - 16, py - 16);
            else DaisyStyle.cursor(pixels, px - 7, py - 7, 14, 14);
        }
        pixels.canvas().restore();
    }

    private void trainerBox(Pixels pixels, Pixels.Font font, Pixels.Font small, int x, int y, int width, int height) {
        boxes[TRAINER] = new int[]{x, y, width, height};
        DaisyStyle.box(pixels, x, y, width, height);
        DaisyStyle.bar(pixels, x + 3, y + 3, width - 6, HEADER);
        DaisyStyle.text(pixels, font, Lang.t("ENTRENADOR", "TRAINER"), x + 8, y + 3, width - 16, HEADER, Pixels.LEFT,
                DaisyStyle.WHITE);
        int left = x + 12, inner = width - 24;
        int row = y + 6 + HEADER;
        int line = Math.max(20, (height - HEADER - 12) / 4);
        if (trainer == null) {
            DaisyStyle.text(pixels, small, connected ? Lang.t("Cargando…", "Loading…") : Lang.t("En pausa", "Paused"),
                    left, row, inner, height - HEADER - 12, Pixels.CENTER, DaisyStyle.MUTED);
            return;
        }
        DaisyStyle.text(pixels, small, Lang.t("TIEMPO", "TIME"), left, row, inner, line, Pixels.LEFT,
                DaisyStyle.YELLOW);
        DaisyStyle.text(pixels, small, trainer.playTime(), left, row, inner, line, Pixels.RIGHT, DaisyStyle.WHITE);
        row += line;
        // Eight badge sockets across the box.
        int radius = Math.min(9, Math.max(5, (inner / 8 - 4) / 2));
        int step = inner / 8;
        for (int i = 0; i < 8; i++)
            DaisyStyle.badge(pixels, left + step / 2 + i * step, row + line / 2, radius, trainer.badges[i]);
        row += line;
        DaisyStyle.text(pixels, small, "POKÉDEX", left, row, inner, line, Pixels.LEFT, DaisyStyle.YELLOW);
        String dex = trainer.owned < 0 ? "—" : trainer.owned + " / " + trainer.seen;
        DaisyStyle.text(pixels, small, dex, left, row, inner, line, Pixels.RIGHT, DaisyStyle.WHITE);
        row += line;
        StringBuilder rules = new StringBuilder();
        if (menu != null && menu.levelCap != null) rules.append(Lang.t("Nv. máx. ", "Lv. cap ")).append(menu.levelCap);
        if (menu != null && menu.lives != null) rules.append(rules.length() > 0 ? " · " : "").append(Lang.t("Vidas ",
                "Lives ")).append(menu.lives);
        if (rules.length() > 0)
            DaisyStyle.text(pixels, small, rules.toString(), left, row, inner, line, Pixels.CENTER, DaisyStyle.MUTED);
    }

    private void shortcutRow(Pixels pixels, Pixels.Font small, int x, int y, int width, int height) {
        int count = Math.max(1, shortcuts.size());
        int buttonWidth = (width - GAP * (MAX_SHORTCUTS - 1)) / MAX_SHORTCUTS;
        int total = count * buttonWidth + (count - 1) * GAP;
        int left = x + (width - total) / 2;
        if (shortcuts.isEmpty()) {
            DaisyStyle.button(pixels, x, y, width, height, false);
            DaisyStyle.text(pixels, small,
                    menu == null ? Lang.t("Atajos: carga una partida", "Shortcuts: load a game") : Lang.t("Sin atajos",
                    "No shortcuts"), x, y, width, height, Pixels.CENTER, DaisyStyle.MUTED);
            return;
        }
        for (int i = 0; i < shortcuts.size(); i++) {
            PauseMenuState.Choice choice = shortcuts.get(i);
            int bx = left + i * (buttonWidth + GAP);
            int index = FIRST_SHORTCUT + i;
            boolean chosen = focused && cursor == index;
            boolean enabled = usable || "card".equals(choice.id);
            boxes[index] = new int[]{bx, y, buttonWidth, height};
            DaisyStyle.button(pixels, bx, y, buttonWidth, height, chosen);
            Bitmap icon = PauseMenuPage.choiceIcon(art, menu, choice, chosen);
            int iconSize = 0;
            if (icon != null) {
                iconSize = Math.min(Math.min(icon.getHeight(), height - 8), 40);
                int wide = Math.min(icon.getWidth(), iconSize);
                pixels.alpha(enabled ? 255 : 110);
                pixels.image(icon, 0, 0, wide, iconSize, bx + 6, y + (height - iconSize) / 2);
                pixels.alpha(255);
            }
            String label = "repel".equals(choice.id) ? (choice.on ? "Repel ON" : "Repel OFF") : choice.label;
            int textLeft = bx + 6 + (icon == null ? 0 : Math.min(icon.getWidth(), iconSize) + 2);
            int textWidth = bx + buttonWidth - 4 - textLeft;
            List<String> lines = pixels.wrap(small, label, textWidth, 2);
            int lineHeight = 18, start = y + (height - lines.size() * lineHeight) / 2;
            for (int l = 0; l < lines.size(); l++)
                DaisyStyle.text(pixels, small, lines.get(l), textLeft, start + l * lineHeight, textWidth, lineHeight,
                        Pixels.CENTER, enabled ? DaisyStyle.WHITE : DaisyStyle.DIM);
        }
    }

    private static String name(TeamSnapshot.Member member) {
        if (member.name != null && !member.name.trim().isEmpty()) return member.name.trim();
        if (member.species != null && !member.species.trim().isEmpty()) return member.species.trim();
        return member.egg ? Lang.t("Huevo", "Egg") : "Pokémon";
    }

    private static String clean(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
