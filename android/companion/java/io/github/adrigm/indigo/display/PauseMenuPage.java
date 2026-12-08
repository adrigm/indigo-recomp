// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Inicio: Añil's pause menu on the bottom screen. It lists the entries and
 * shortcuts the game reports, in the game's order, with the game's icons,
 * and hands each choice back to the game, which runs it as its own menu does.
 */
final class PauseMenuPage extends LinearLayout {
    interface ArtLoader {
        void load(String folder, String name, ImageView target);
    }

    interface Listener {
        void choose(String id);
    }

    private final Listener listener;
    private final ImageView daytime;
    private final TextView status;
    private final LinearLayout grid;
    private final LinearLayout shortcutRow;
    private final TextView note;
    private final List<Cell> cells = new ArrayList<>();
    private ArtLoader art;
    private PauseMenuState state;
    private String layoutKey = "";
    private int entryCount;
    private int cursor;
    private boolean focused;
    private boolean usable;

    PauseMenuPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);

        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        daytime = new ImageView(context);
        daytime.setScaleType(ImageView.ScaleType.FIT_CENTER);
        statusRow.addView(daytime, new LayoutParams(dp(26), dp(26)));
        status = IndigoTheme.text(context, "", 14, IndigoTheme.TEXT, true);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams statusParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        statusParams.leftMargin = dp(8);
        statusRow.addView(status, statusParams);
        addView(statusRow, new LayoutParams(LayoutParams.MATCH_PARENT, dp(30)));

        grid = new LinearLayout(context);
        grid.setOrientation(VERTICAL);
        LayoutParams gridParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        gridParams.topMargin = dp(6);
        addView(grid, gridParams);

        shortcutRow = new LinearLayout(context);
        shortcutRow.setOrientation(HORIZONTAL);
        LayoutParams shortcutParams = new LayoutParams(LayoutParams.MATCH_PARENT, dp(64));
        shortcutParams.topMargin = dp(8);
        addView(shortcutRow, shortcutParams);

        note = IndigoTheme.text(context, "", 12, IndigoTheme.MUTED, false);
        note.setGravity(Gravity.CENTER);
        // One line, always reserved: the grid keeps its size when the note comes and goes.
        note.setSingleLine(true);
        note.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams noteParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        noteParams.topMargin = dp(6);
        addView(note, noteParams);
    }

    void setArtLoader(ArtLoader loader) {
        art = loader;
        layoutKey = "";
        render(state, usable, true, true);
    }

    /**
     * {@code playing} is true once a game is loaded: the menu itself arrives a
     * moment after Inicio is selected, and there is nothing to explain meanwhile.
     */
    void render(PauseMenuState next, boolean canUse, boolean connected, boolean playing) {
        state = next;
        usable = canUse && next != null;
        String key = key(next);
        if (!key.equals(layoutKey)) rebuild(next, key);
        if (next == null) {
            status.setText("");
            daytime.setTag(null);
            daytime.setImageDrawable(null);
            note.setText(!connected ? "En pausa" : playing ? "" : "Carga una partida para ver el menú.");
        } else {
            StringBuilder line = new StringBuilder();
            if (next.levelCap != null) line.append("Nivel máx. ").append(next.levelCap);
            if (next.lives != null) line.append(line.length() > 0 ? "  ·  " : "").append("Vidas: ").append(next.lives);
            status.setText(line);
            note.setText(usable ? "" : "El menú se puede usar cuando vuelvas a moverte por el mapa.");
            if (art != null) art.load(MenuArt.MENU, next.night ? "moon" : "sun", daytime);
        }
        note.setVisibility(note.length() == 0 ? INVISIBLE : VISIBLE);
        refresh();
    }

    void setPanelFocus(boolean focused) {
        this.focused = focused;
        refresh();
    }

    /** Selects the first entry, as the game's menu does when it opens without a remembered choice. */
    void resetCursor() {
        cursor = 0;
        refresh();
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN || cells.isEmpty()) return false;
        int key = event.getKeyCode();
        int next = cursor;
        int shortcuts = cells.size() - entryCount;
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (event.getRepeatCount() == 0) choose(cursor);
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
            refresh();
        }
        return true;
    }

    private static boolean isDirection(int key) {
        return key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void choose(int index) {
        if (!usable || index < 0 || index >= cells.size()) return;
        listener.choose(cells.get(index).id);
    }

    private static String key(PauseMenuState menu) {
        if (menu == null) return "none";
        StringBuilder key = new StringBuilder().append(menu.gender);
        for (PauseMenuState.Choice choice : menu.entries) key.append('|').append(choice.id).append('=').append(choice.label);
        key.append("||");
        for (PauseMenuState.Choice choice : menu.shortcuts)
            key.append('|').append(choice.id).append('=').append(choice.label).append(choice.on);
        return key.toString();
    }

    private void rebuild(PauseMenuState menu, String key) {
        String selected = cursor < cells.size() ? cells.get(cursor).id : null;
        layoutKey = key;
        cells.clear();
        grid.removeAllViews();
        shortcutRow.removeAllViews();
        entryCount = 0;
        if (menu == null) return;
        LinearLayout row = null;
        for (PauseMenuState.Choice choice : menu.entries) {
            if (entryCount % 2 == 0) {
                row = new LinearLayout(getContext());
                row.setOrientation(HORIZONTAL);
                LayoutParams rowParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
                if (entryCount > 0) rowParams.topMargin = dp(6);
                grid.addView(row, rowParams);
            }
            Cell cell = new Cell(choice, false, menu.gender);
            LayoutParams params = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            if (entryCount % 2 == 1) params.leftMargin = dp(6);
            row.addView(cell.view, params);
            cells.add(cell);
            entryCount++;
        }
        if (entryCount % 2 == 1 && row != null) row.addView(new View(getContext()), new LayoutParams(0, 1, 1));
        // Keep at least four grid rows tall so a short list does not stretch into huge buttons.
        for (int rows = (entryCount + 1) / 2; rows < 4; rows++) {
            LayoutParams filler = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
            filler.topMargin = dp(6);
            grid.addView(new View(getContext()), filler);
        }
        for (PauseMenuState.Choice choice : menu.shortcuts) {
            Cell cell = new Cell(choice, true, menu.gender);
            LayoutParams params = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            if (cells.size() > entryCount) params.leftMargin = dp(6);
            shortcutRow.addView(cell.view, params);
            cells.add(cell);
        }
        shortcutRow.setVisibility(cells.size() > entryCount ? VISIBLE : GONE);
        cursor = 0;
        for (int i = 0; i < cells.size(); i++) if (cells.get(i).id.equals(selected)) cursor = i;
    }

    private void refresh() {
        for (int i = 0; i < cells.size(); i++) cells.get(i).show(i == cursor, focused, usable);
    }

    private int dp(int value) {
        return IndigoTheme.dp(getContext(), value);
    }

    private final class Cell {
        final String id;
        final boolean shortcut;
        final boolean on;
        final int gender;
        final LinearLayout view;
        final ImageView icon;
        final TextView label;
        final TextView detail;
        Boolean shownSelected;

        Cell(PauseMenuState.Choice choice, boolean shortcut, int gender) {
            id = choice.id;
            this.shortcut = shortcut;
            on = choice.on;
            this.gender = gender;
            Context context = getContext();
            view = new LinearLayout(context);
            view.setOrientation(shortcut ? VERTICAL : HORIZONTAL);
            view.setGravity(Gravity.CENTER);
            view.setPadding(dp(8), dp(4), dp(8), dp(4));
            view.setClickable(true);
            view.setContentDescription(choice.label);
            if (Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false);
            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int size = dp(shortcut ? 28 : 44);
            view.addView(icon, new LayoutParams(size, size));
            label = IndigoTheme.text(context, choice.label, shortcut ? 13 : 19, IndigoTheme.TEXT, true);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LayoutParams labelParams = shortcut
                    ? new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                    : new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (shortcut) labelParams.topMargin = dp(3);
            else labelParams.leftMargin = dp(10);
            view.addView(label, labelParams);
            detail = "repel".equals(id) ? IndigoTheme.text(context, on ? "Activado" : "Desactivado", 11,
                    on ? IndigoTheme.TEAL : IndigoTheme.MUTED, false) : null;
            if (detail != null) view.addView(detail);
            view.setOnClickListener(v -> {
                int index = cells.indexOf(this);
                if (index >= 0) {
                    cursor = index;
                    refresh();
                    choose(index);
                }
            });
        }

        void show(boolean selected, boolean focused, boolean usable) {
            boolean highlight = selected && focused;
            view.setBackground(IndigoTheme.shape(getContext(),
                    highlight ? IndigoTheme.SELECTED : IndigoTheme.SURFACE,
                    highlight ? IndigoTheme.RED : IndigoTheme.BORDER, highlight ? 2 : 1));
            view.setAlpha(usable ? 1f : 0.5f);
            view.setEnabled(usable);
            if (shownSelected == null || shownSelected != selected) {
                shownSelected = selected;
                loadIcon(selected);
            }
        }

        private void loadIcon(boolean selected) {
            if (art == null) return;
            String base = entryArt(id);
            if (base != null) {
                String variant = selected ? "B" + (("bag".equals(id) || "save".equals(id)) ? (gender == 1 ? "f" : "m") : "") : "A";
                art.load(MenuArt.MENU, base + variant, icon);
            } else if ("rider".equals(id)) {
                art.load(MenuArt.MENU, "rider", icon);
            } else if ("vial".equals(id)) {
                art.load(MenuArt.ITEMS, on ? "VIAL" : "EMPTYVIAL", icon);
            } else if ("radar".equals(id)) {
                art.load(MenuArt.ITEMS, "RADAR", icon);
            } else if ("repel".equals(id)) {
                art.load(MenuArt.ITEMS, on ? "INFREPEL" : "INFREPELOFF", icon);
            }
            Drawable drawable = icon.getDrawable();
            if (drawable != null) drawable.setFilterBitmap(false);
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
