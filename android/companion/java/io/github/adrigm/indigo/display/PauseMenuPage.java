// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Más: Añil's pause menu on the bottom screen, drawn in game pixels. It
 * lists the entries and shortcuts the game reports, in the game's order, with
 * the game's icons. Pokédex, Pokémon, Bolsa and the card open here, on the
 * panel; X opens them in the game instead. Every other choice goes back to
 * the game, which runs it as its own menu does.
 */
final class PauseMenuPage extends PixelView {
    interface Listener {
        /** {@code inGame}: X asked for the game's own screen rather than the panel's. */
        void choose(String id, boolean inGame);
    }

    /** The entries the panel shows itself. */
    static boolean onPanel(String id) {
        return "pokedex".equals(id) || "party".equals(id) || "bag".equals(id) || "card".equals(id);
    }

    /** Not a menu entry: the panel's own view of the challenge's rules. */
    static final String RULES = "rules";
    private static final int MARGIN = 6, STATUS = 40, NOTE = 26, SHORTCUTS = 58, GAP = 4;

    private final Listener listener;
    private final List<PauseMenuState.Choice> cells = new ArrayList<>();
    private final List<int[]> boxes = new ArrayList<>();
    private MenuSounds sounds;
    private PauseMenuState state;
    private int entryCount;
    private int cursor;
    private boolean focused;
    private boolean usable;
    private String note = "";
    /** The choice under the cursor, kept while the menu is not in the snapshot. */
    private String remembered;

    PauseMenuPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Más", "More"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    /**
     * {@code playing} is true once a game is loaded: the menu itself arrives a
     * moment after Inicio is selected, and there is nothing to explain meanwhile.
     */
    void render(PauseMenuState next, boolean canUse, boolean connected, boolean playing) {
        // The choice survives snapshots without the menu (while a screen is open over Inicio).
        if (cursor < cells.size()) remembered = cells.get(cursor).id;
        String selected = remembered;
        state = next;
        usable = canUse && next != null;
        cells.clear();
        entryCount = 0;
        if (next != null) {
            cells.addAll(next.entries);
            entryCount = next.entries.size();
            cells.addAll(next.shortcuts);
        }
        cursor = 0;
        for (int i = 0; i < cells.size(); i++) if (cells.get(i).id.equals(selected)) cursor = i;
        if (next == null) note = !connected ? Lang.t("En pausa",
                "Paused") : playing ? "" : Lang.t("Carga una partida para ver el menú.",
                "Load a game to see the menu.");
        else note = usable ? "" : Lang.t("Podrás usar el menú al volver al mapa.",
                "You can use the menu once you are back on the map.");
        redraw();
    }

    void setPanelFocus(boolean value) {
        if (focused == value) return;
        focused = value;
        redraw();
    }

    /** Selects the first entry, as the game's menu does when it opens without a remembered choice. */
    void resetCursor() {
        cursor = 0;
        remembered = null;
        redraw();
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || cells.isEmpty()) return false;
        int key = event.getKeyCode();
        int next = cursor;
        int shortcuts = cells.size() - entryCount;
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (event.getRepeatCount() == 0) choose(cursor, false);
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_X) {
            if (event.getRepeatCount() == 0 && cursor < cells.size() && onPanel(cells.get(cursor).id)) choose(cursor, true);
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_Y) {
            if (event.getRepeatCount() == 0) openRules();
            return true;
        }
        if (cursor < entryCount) {
            int column = cursor % 2;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT && column == 1) next = cursor - 1;
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT && column == 0 && cursor + 1 < entryCount) next = cursor + 1;
            else if (key == KeyEvent.KEYCODE_DPAD_UP && cursor >= 2) next = cursor - 2;
            else if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (cursor + 2 < entryCount) next = cursor + 2;
                else if (shortcuts > 0) next = entryCount + Math.min(shortcuts - 1, column * Math.max(1, shortcuts / 2));
            } else if (!isDirection(key)) return false;
        } else {
            int index = cursor - entryCount;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT && index > 0) next = cursor - 1;
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT && index + 1 < shortcuts) next = cursor + 1;
            else if (key == KeyEvent.KEYCODE_DPAD_UP && entryCount > 0) {
                int lastRow = (entryCount - 1) / 2 * 2;
                int column = index < Math.max(1, shortcuts / 2) ? 0 : 1;
                next = Math.min(entryCount - 1, lastRow + column);
            } else if (!isDirection(key)) return false;
        }
        if (next != cursor) {
            cursor = next;
            if (sounds != null) sounds.play(MenuSounds.CURSOR);
            redraw();
        }
        return true;
    }

    /** Whether the panel can open this choice now: its own screens can, even away from the map. */
    private boolean available(String id) {
        return usable || state != null && onPanel(id);
    }

    private static boolean isDirection(int key) {
        return key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void choose(int index, boolean inGame) {
        if (index < 0 || index >= cells.size()) return;
        String id = cells.get(index).id;
        if (inGame ? !usable : !available(id)) {
            if (sounds != null) sounds.play(MenuSounds.BUZZER);
            return;
        }
        if (sounds != null) sounds.play(MenuSounds.DECISION);
        listener.choose(id, inGame);
    }

    /** Y or a tap on the status line: the challenge's rules, while there is a challenge. */
    private void openRules() {
        if (state == null || !state.challenge) {
            if (sounds != null) sounds.play(MenuSounds.BUZZER);
            return;
        }
        if (sounds != null) sounds.play(MenuSounds.DECISION);
        listener.choose(RULES, false);
    }

    @Override protected boolean tap(int x, int y) {
        if (state != null && state.challenge && y >= 2 && y < 2 + STATUS) {
            openRules();
            return true;
        }
        for (int index = 0; index < boxes.size() && index < cells.size(); index++) {
            int[] box = boxes.get(index);
            if (x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3]) {
                cursor = index;
                redraw();
                choose(index, false);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        DaisyStyle.backdrop(pixels, width, height);
        boxes.clear();

        // Status line: day or night, level cap and lives.
        DaisyStyle.bar(pixels, MARGIN, 2, width - 2 * MARGIN, STATUS);
        boolean statusDark = true;
        if (state != null) {
            Bitmap daytime = art == null ? null : art.image(GameFiles.PAUSE_MENU, state.night ? "moon" : "sun");
            int textLeft = MARGIN + 10;
            if (daytime != null) {
                int size = Math.min(daytime.getHeight(), STATUS - 12);
                pixels.image(daytime, 0, 0, Math.min(daytime.getWidth(), size), size,
                        MARGIN + 8, 2 + (STATUS - size) / 2);
                textLeft = MARGIN + 14 + size;
            }
            StringBuilder line = new StringBuilder();
            if (state.levelCap != null) line.append(Lang.t("Nivel máx. ", "Level cap ")).append(state.levelCap);
            if (state.lives != null) line.append(line.length() > 0 ? "   " : "").append(Lang.t("Vidas: ",
                    "Lives: ")).append(state.lives);
            pixels.text(font, line.toString(), textLeft, 2, width - MARGIN - 10 - textLeft, STATUS, Pixels.LEFT,
                    PanelStyle.base(statusDark, true), PanelStyle.shadow(statusDark, true));
        }

        // Entries in two columns, then the shortcuts in one row.
        int shortcutCount = cells.size() - entryCount;
        int bottom = height - NOTE - GAP - (shortcutCount > 0 ? SHORTCUTS + GAP : 0);
        int top = 2 + STATUS + GAP;
        int rows = Math.max(4, (entryCount + 1) / 2);
        int cellWidth = (width - 2 * MARGIN - GAP) / 2;
        int cellHeight = Math.min(64, (bottom - top - GAP * (rows - 1)) / rows);
        for (int index = 0; index < entryCount; index++) {
            int x = MARGIN + (index % 2) * (cellWidth + GAP);
            int y = top + (index / 2) * (cellHeight + GAP);
            entry(pixels, font, cells.get(index), index, x, y, cellWidth, cellHeight);
        }
        if (shortcutCount > 0) {
            // The foot note keeps a gap of its own under the shortcuts.
            int y = height - NOTE - GAP - SHORTCUTS;
            int shortcutWidth = (width - 2 * MARGIN - GAP * (shortcutCount - 1)) / shortcutCount;
            for (int i = 0; i < shortcutCount; i++) {
                int index = entryCount + i;
                shortcut(pixels, small, cells.get(index), index, MARGIN + i * (shortcutWidth + GAP), y,
                        shortcutWidth, SHORTCUTS);
            }
        }
        String foot = note;
        if (foot.isEmpty() && focused) {
            List<String> hints = new ArrayList<>();
            if (usable && cursor < entryCount && onPanel(cells.get(cursor).id)) hints.add(Lang.t("X: abrir en el juego",
                    "X: open in the game"));
            if (state != null && state.challenge) hints.add(Lang.t("Y: reglas del desafío", "Y: challenge rules"));
            foot = String.join(" · ", hints);
        }
        if (!foot.isEmpty())
            pixels.text(small, foot, MARGIN, height - NOTE, width - 2 * MARGIN, NOTE, Pixels.CENTER,
                    PanelStyle.LIGHT_BASE, PanelStyle.LIGHT_SHADOW);
    }

    private void entry(Pixels pixels, Pixels.Font font, PauseMenuState.Choice choice, int index,
            int x, int y, int width, int height) {
        boolean selected = index == cursor;
        boxes.add(new int[]{x, y, width, height});
        DaisyStyle.box(pixels, x, y, width, height, selected && focused ? DaisyStyle.FILL_LIGHT : DaisyStyle.FILL);
        boolean dark = true;
        Bitmap icon = icon(choice, selected);
        // Every entry keeps the same icon column, so the labels line up.
        int column = height - 8;
        int textLeft = x + 14 + column;
        if (icon != null) {
            int size = Math.min(icon.getHeight(), column);
            int wide = Math.min(icon.getWidth(), column);
            pixels.alpha(available(choice.id) ? 255 : 128);
            pixels.image(icon, 0, 0, wide, size, x + 8 + (column - wide) / 2, y + (height - size) / 2);
            pixels.alpha(255);
        }
        pixels.text(font, choice.label, textLeft, y, x + width - 8 - textLeft, height, Pixels.LEFT,
                PanelStyle.base(dark || selected && focused, available(choice.id)),
                PanelStyle.shadow(dark || selected && focused, available(choice.id)));
        if (selected && focused) DaisyStyle.cursor(pixels, x, y, width, height);
    }

    private void shortcut(Pixels pixels, Pixels.Font font, PauseMenuState.Choice choice, int index,
            int x, int y, int width, int height) {
        boolean selected = index == cursor;
        boxes.add(new int[]{x, y, width, height});
        DaisyStyle.button(pixels, x, y, width, height, selected && focused);
        boolean dark = true;
        Bitmap icon = icon(choice, selected);
        int labelTop = y + 4;
        if (icon != null) {
            int size = Math.min(icon.getHeight(), height - 26);
            pixels.alpha(usable ? 255 : 128);
            pixels.image(icon, 0, 0, Math.min(icon.getWidth(), size), size, x + (width - size) / 2, y + 4);
            pixels.alpha(255);
            labelTop = y + 4 + size;
        }
        String label = "repel".equals(choice.id) ? choice.label + (choice.on ? " ON" : " OFF") : choice.label;
        pixels.text(font, label, x + 4, labelTop, width - 8, y + height - 4 - labelTop, Pixels.CENTER,
                PanelStyle.base(dark || selected && focused, usable),
                PanelStyle.shadow(dark || selected && focused, usable));
        if (selected && focused) DaisyStyle.cursor(pixels, x, y, width, height);
    }

    private Bitmap icon(PauseMenuState.Choice choice, boolean selected) {
        return choiceIcon(art, state, choice, selected);
    }

    /** The game's icon for a choice: its "A" picture, or "B" while selected. */
    static Bitmap choiceIcon(GameArt art, PauseMenuState state, PauseMenuState.Choice choice, boolean selected) {
        if (art == null || state == null) return null;
        String base = entryArt(choice.id);
        if (base != null) {
            String variant = selected ? "B" + (("bag".equals(choice.id) || "save".equals(choice.id))
                    ? (state.gender == 1 ? "f" : "m") : "") : "A";
            return art.image(GameFiles.PAUSE_MENU, base + variant);
        }
        switch (choice.id) {
            case "rider": return art.image(GameFiles.PAUSE_MENU, "rider");
            case "vial": return art.image(GameFiles.ITEMS, choice.on ? "VIAL" : "EMPTYVIAL");
            case "radar": return art.image(GameFiles.ITEMS, "RADAR");
            case "repel": return art.image(GameFiles.ITEMS, choice.on ? "INFREPEL" : "INFREPELOFF");
            default: return null;
        }
    }

    /** The base name of an entry's icon pair in the menu's picture folder. */
    private static String entryArt(String id) {
        switch (id) {
            case "pokedex": return "pokedex";
            case "party": return "pokemon";
            case "bag": return "bag";
            case "card": return "playercard";
            case "save": return "save";
            case "options": return "options";
            case "title": return "exit";
            default: return null;
        }
    }
}
