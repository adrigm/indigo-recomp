// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pokédex: the game's Pokédex screens on the game's own pictures and at the
 * game's coordinates. The choice of Pokédex when there is more than one, the
 * numbered list and each species' page. It shows what the game would show
 * and nothing more: an unseen species is only a number, and one seen but not
 * caught has no data. It only reads.
 *
 * <p>Two additions of the panel's own: the list can be filtered (X) by
 * caught, not caught or not seen, by a type (of caught species, as the game's
 * search) and by initial (of seen species); and a species' page has its area
 * (right), the places by the game's encounter tables where it lives, naming
 * only those the player has visited.
 */
final class DexPage extends PixelView {
    interface Listener {
        /** Asks the game for a section: "dex" with pocket 0 (the choice), "dex" or "dexentry". */
        void show(String section, int pocket, int page);

        void close();
    }

    static final String DEX = GameFiles.UI + "/Pokedex";
    private static final int SCREEN_WIDTH = 512, SCREEN_HEIGHT = 384, TOP = 2;
    private static final int CHOOSE = 0, LIST = 1, ENTRY = 2;
    // The game's colours.
    private static final int BASE = Color.rgb(88, 88, 80), SHADOW = Color.rgb(168, 184, 184);
    private static final int WHITE = Color.rgb(248, 248, 248), BLACK = Color.rgb(0, 0, 0);
    private static final int MENU_SHADOW = Color.rgb(192, 32, 40);
    /** How a species is met in a place, on the area page: the frame's teal, lightened. */
    private static final int AREA_METHOD = Color.rgb(132, 220, 208);
    // The choice of Pokédex: a command window at (40, 192), 192 high.
    private static final int MENU_X = 40 + 16, MENU_Y = 192 + 16, MENU_ROW = 32, MENU_ROWS = 5;
    // The list: a window at (206, 30), 276 x 364.
    private static final int LIST_X = 206 + 16, LIST_Y = 30 + 16, LIST_ROW = 32, LIST_ROWS = 10;
    private static final int PAGE = 40;
    /** The picture the game shows for a species not seen. */
    private static final String UNKNOWN = "Graphics/Pokemon/Front/000.png";

    private final Listener listener;
    private final int[][] stripBoxes = new int[4][];
    private final List<int[]> rowBoxes = new ArrayList<>();
    /** The list's filter: which species, a type's row (-1 for any) and an initial (0 for any). */
    private static final int STATUS_COUNT = 4;
    private static final char[] STATUS_CODES = {'a', 'o', 'u', 'n'};
    private static final int FILTER_ROWS = 4, FILTER_ROW = 34;
    private int status, typeRow = -1;
    private char letter;
    /** Whether the filter window is open over the list, and the row marked in it. */
    private boolean filtering;
    private int filterCursor;
    private final List<int[]> filterBoxes = new ArrayList<>();
    private List<DexState.TypeChoice> types = Collections.emptyList();
    /** The species page shown: its information, or its area. */
    private static final int INFO_PAGE = 0, AREA_PAGE = 1;
    private int entryPage;
    private MenuSounds sounds;
    private boolean connected = true;
    private List<DexState.Choice> choices = Collections.emptyList();
    private DexState.Page page;
    private DexState.Entry entry;
    private int mode = CHOOSE;
    /** Whether the choice of Pokédex has not arrived yet since opening. */
    private boolean waiting = true;
    private int menuCursor, menuTop;
    private int dex;
    private int cursor, top;
    /** The first row last asked for, so that moving does not ask again for what is coming. */
    private int askedStart = -1;

    DexPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("Pokédex");
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    /** Opens at the choice of Pokédex, or straight at the list when there is only one. */
    void open() {
        mode = CHOOSE;
        waiting = true;
        filtering = false;
        menuCursor = menuTop = 0;
        page = null;
        entry = null;
        askedStart = -1;
        listener.show("dex", 0, 0);
        redraw();
    }

    /** The filter as the game is asked for it: see Menus.filter_of. */
    String filter() {
        StringBuilder value = new StringBuilder("f").append(STATUS_CODES[status]);
        if (typeRow >= 0) value.append('t').append(typeRow);
        if (letter != 0) value.append('l').append(letter);
        return value.toString();
    }

    private boolean filtered() {
        return status != 0 || typeRow >= 0 || letter != 0;
    }

    /** Asks for a section of this Pokédex's list, cut by the filter. */
    private void request(String section, int row) {
        listener.show(section + ":" + filter(), dex + 2, row);
    }

    void render(DexState next, boolean connected) {
        this.connected = connected;
        if (next != null) {
            choices = next.choices;
            // A list or entry cut by another filter is an old answer.
            if (next.page != null && next.page.dex == dex && next.page.filter.equals(filter())) {
                page = next.page;
                if (!page.types.isEmpty()) types = page.types;
            }
            entry = next.entry != null && next.entry.dex == dex && next.entry.filter.equals(filter()) ? next.entry : null;
            if (waiting && mode == CHOOSE) {
                waiting = false;
                if (choices.size() == 1) {
                    enterList(choices.get(0).dex, 0);
                    return;
                }
            }
        }
        menuCursor = Math.min(menuCursor, choices.size());
        if (mode != CHOOSE && page != null) cursor = Math.max(0, Math.min(cursor, Math.max(0, page.count - 1)));
        describe();
        redraw();
    }

    boolean back() {
        play(MenuSounds.CANCEL);
        if (filtering) {
            filtering = false;
        } else if (mode == ENTRY) {
            mode = LIST;
            ask(true);
        } else if (mode == LIST && choices.size() > 1) {
            mode = CHOOSE;
            listener.show("dex", 0, 0);
        } else {
            listener.close();
        }
        describe();
        redraw();
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean first = event.getRepeatCount() == 0;
        boolean accept = key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER;
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP, down = key == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean left = key == KeyEvent.KEYCODE_DPAD_LEFT, right = key == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean x = key == KeyEvent.KEYCODE_BUTTON_X;
        if (x && mode == LIST) {
            if (first) toggleFilters();
            return true;
        }
        if (!accept && !up && !down && !left && !right) return false;
        if (filtering) {
            if (accept && first) {
                if (filterCursor == FILTER_ROWS - 1) clearFilters();
                else toggleFilters();
            } else if ((up || down) && first) {
                filterCursor = (filterCursor + (up ? FILTER_ROWS - 1 : 1)) % FILTER_ROWS;
                play(MenuSounds.CURSOR);
                redraw();
            } else if (left || right) {
                changeFilter(filterCursor, right ? 1 : -1);
            }
            return true;
        }
        if (mode == CHOOSE) {
            int count = choices.size() + 1;
            if (accept && first) chooseDex(menuCursor);
            else if (up || down) {
                int next = menuCursor + (up ? -1 : 1);
                if (next < 0) next = first ? count - 1 : 0;
                else if (next >= count) next = first ? 0 : count - 1;
                if (next != menuCursor) {
                    menuCursor = next;
                    play(MenuSounds.CURSOR);
                    redraw();
                }
            }
            return true;
        }
        if (mode == LIST) {
            if (accept && first) openEntry();
            else if (up || down) moveList(up ? -1 : 1, first);
            else if (left || right) moveList(left ? -LIST_ROWS : LIST_ROWS, false);
            return true;
        }
        if ((up || down) && first) stepEntry(up ? -1 : 1);
        // INFO and AREA here; the other pages of a species stay in the game's own Pokédex.
        else if ((left || right) && first) turnEntryPage(right ? 1 : -1);
        return true;
    }

    private void turnEntryPage(int step) {
        int next = entryPage + step;
        if (next < INFO_PAGE || next > AREA_PAGE) {
            play(MenuSounds.BUZZER);
            return;
        }
        entryPage = next;
        play(MenuSounds.CURSOR);
        describe();
        redraw();
    }

    // ---------------------------------------------------------------- filters

    private void toggleFilters() {
        filtering = !filtering;
        if (filtering) filterCursor = 0;
        play(filtering ? MenuSounds.DECISION : MenuSounds.CANCEL);
        describe();
        redraw();
    }

    /** Steps one of the filter's rows: which species, the type, the initial. */
    private void changeFilter(int row, int step) {
        if (row == 0) status = (status + step + STATUS_COUNT) % STATUS_COUNT;
        else if (row == 1) {
            // Any type, then each type the game has, in its order.
            int index = -1;
            for (int i = 0; i < types.size(); i++) if (types.get(i).row == typeRow) index = i;
            index += step;
            if (index < -1) index = types.size() - 1;
            if (index >= types.size()) index = -1;
            typeRow = index < 0 ? -1 : types.get(index).row;
        } else if (row == 2) {
            int index = letter == 0 ? 0 : letter - 'a' + 1;
            index = (index + step + 27) % 27;
            letter = index == 0 ? 0 : (char) ('a' + index - 1);
        } else {
            return;
        }
        play(MenuSounds.CURSOR);
        filterChanged();
    }

    private void clearFilters() {
        if (!filtered()) {
            toggleFilters();
            return;
        }
        status = 0;
        typeRow = -1;
        letter = 0;
        play(MenuSounds.DECISION);
        filterChanged();
    }

    /** A new filter: the list from its top, asked for again. */
    private void filterChanged() {
        page = null;
        entry = null;
        cursor = top = 0;
        askedStart = -1;
        ask(true);
        describe();
        redraw();
    }

    private static String statusName(int status) {
        String[] names = {Lang.t("Todas", "All"), Lang.t("Capturadas", "Caught"), Lang.t("Sin capturar", "Not caught"),
                Lang.t("No vistas", "Not seen")};
        return names[status];
    }

    private String typeName() {
        if (typeRow < 0) return Lang.t("Todos", "All");
        for (DexState.TypeChoice choice : types) if (choice.row == typeRow) return choice.name;
        return "—";
    }

    /** What the filter shows, in a few words, or null when it shows everything. */
    private String filterSummary() {
        if (!filtered()) return null;
        StringBuilder text = new StringBuilder();
        if (status != 0) text.append(statusName(status));
        if (typeRow >= 0) text.append(text.length() > 0 ? ", " : "").append(Lang.t("tipo ",
                "type ")).append(typeName());
        if (letter != 0) text.append(text.length() > 0 ? ", " : "").append(Lang.t("por ", "starting "))
                .append(Character.toUpperCase(letter));
        return text.toString();
    }

    // ---------------------------------------------------------------- choices

    private void chooseDex(int index) {
        if (index >= choices.size()) {
            back();
            return;
        }
        play(MenuSounds.DECISION);
        enterList(choices.get(index).dex, 0);
    }

    private void enterList(int number, int row) {
        if (number != dex) page = null;
        dex = number;
        mode = LIST;
        cursor = row;
        top = 0;
        entry = null;
        askedStart = -1;
        ask(true);
        describe();
        redraw();
    }

    private void moveList(int step, boolean wrap) {
        int count = page == null ? 0 : page.count;
        if (count == 0) return;
        int next = cursor + step;
        if (next < 0) next = wrap && step == -1 ? count - 1 : 0;
        else if (next >= count) next = wrap && step == 1 ? 0 : count - 1;
        if (next == cursor) return;
        cursor = next;
        play(MenuSounds.CURSOR);
        ask(false);
        describe();
        redraw();
    }

    private void openEntry() {
        DexState.Row row = row(cursor);
        if (row == null || !row.seen) {
            play(MenuSounds.BUZZER);
            return;
        }
        play(MenuSounds.DECISION);
        mode = ENTRY;
        entryPage = INFO_PAGE;
        entry = null;
        request("dexentry", cursor);
        describe();
        redraw();
    }

    /** The previous or next species seen, as the game's species page moves. */
    private void stepEntry(int step) {
        if (page == null) return;
        for (int index = cursor + step; index >= page.start && index < page.start + page.rows.size(); index += step) {
            DexState.Row row = row(index);
            if (row == null || !row.seen) continue;
            cursor = index;
            entry = null;
            play(MenuSounds.CURSOR);
            request("dexentry", cursor);
            describe();
            redraw();
            return;
        }
    }

    /** Asks for rows around the cursor when the ones shown are about to run out. */
    private void ask(boolean always) {
        int start = Math.max(0, cursor - PAGE / 2 + LIST_ROWS / 2);
        boolean covered = page != null && cursor >= page.start + (page.start > 0 ? LIST_ROWS : 0)
                && cursor < page.start + page.rows.size() - (page.start + page.rows.size() < page.count ? LIST_ROWS : 0);
        if (!always && (covered || start == askedStart)) return;
        askedStart = start;
        request("dex", start);
    }

    private DexState.Row row(int index) {
        if (page == null || index < page.start || index >= page.start + page.rows.size()) return null;
        return page.rows.get(index - page.start);
    }

    @Override protected boolean tap(int x, int y) {
        if (filtering) {
            for (int[] box : filterBoxes) {
                if (!ScreenStrip.inside(box, x, y)) continue;
                filterCursor = box[4];
                if (box[4] == FILTER_ROWS - 1) clearFilters();
                else changeFilter(box[4], x < box[0] + box[2] / 2 ? -1 : 1);
                return true;
            }
            toggleFilters();
            return true;
        }
        for (int[] box : rowBoxes) {
            if (!ScreenStrip.inside(box, x, y)) continue;
            int index = box[4];
            if (mode == CHOOSE) {
                menuCursor = index;
                chooseDex(index);
            } else if (index == cursor) {
                openEntry();
            } else {
                cursor = index;
                play(MenuSounds.CURSOR);
                ask(false);
                describe();
                redraw();
            }
            return true;
        }
        if (ScreenStrip.inside(stripBoxes[2], x, y)) return back();
        if (mode == LIST && ScreenStrip.inside(stripBoxes[0], x, y)) { moveList(-LIST_ROWS, false); return true; }
        if (mode == LIST && ScreenStrip.inside(stripBoxes[1], x, y)) { moveList(LIST_ROWS, false); return true; }
        if (mode == LIST && ScreenStrip.inside(stripBoxes[3], x, y)) { toggleFilters(); return true; }
        if (mode == ENTRY && ScreenStrip.inside(stripBoxes[0], x, y)) { stepEntry(-1); return true; }
        if (mode == ENTRY && ScreenStrip.inside(stripBoxes[1], x, y)) { stepEntry(1); return true; }
        if (mode == ENTRY && ScreenStrip.inside(stripBoxes[3], x, y)) { turnEntryPage(entryPage == INFO_PAGE ? 1 : -1); return true; }
        // The page bar's tabs: INFO and AREA.
        if (mode == ENTRY && y < TOP + 40) {
            int x0 = Math.max(0, (pixelWidth() - SCREEN_WIDTH) / 2);
            if (x >= x0 + 78 && x < x0 + 78 + 86) { turnEntryPage(INFO_PAGE - entryPage); return true; }
            if (x >= x0 + 168 && x < x0 + 168 + 86) { turnEntryPage(AREA_PAGE - entryPage); return true; }
        }
        return false;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (mode == CHOOSE) {
            setContentDescription(Lang.t("Pokédex. Elige una Pokédex", "Pokédex. Choose a Pokédex"));
            return;
        }
        if (filtering) {
            setContentDescription(Lang.t("Pokédex. Filtro: ",
                    "Pokédex. Filter: ") + (filtered() ? filterSummary() : Lang.t("ninguno", "none")));
            return;
        }
        DexState.Row row = row(cursor);
        String name = row == null ? "" : row.seen ? row.name : Lang.t("desconocido", "unknown");
        setContentDescription("Pokédex" + (mode == ENTRY ? (entryPage == AREA_PAGE ? Lang.t(", área de ", ", area of ")
                : Lang.t(", ficha de ", ", entry of ")) : ", ") + name);
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        rowBoxes.clear();
        int x0 = Math.max(0, (width - SCREEN_WIDTH) / 2), y0 = TOP;
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        String background = mode == CHOOSE ? "bg_menu" : mode == LIST ? "bg_list"
                : entryPage == AREA_PAGE ? "bg_area" : "bg_info";
        Bitmap bg = image(DEX, background);
        if (bg != null) pixels.image(bg, x0, y0);
        else pixels.rect(x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT, PanelStyle.SURFACE);
        String[] labels;
        boolean[] enabled;
        if (!connected || mode == CHOOSE && waiting) {
            pixels.text(font, connected ? Lang.t("Cargando…", "Loading…") : Lang.t("En pausa", "Paused"), x0, y0 + 160,
                    SCREEN_WIDTH, 40, Pixels.CENTER, WHITE, BLACK);
            labels = new String[]{null, null, Lang.t("B: Volver", "B: Back")};
            enabled = null;
        } else if (mode == CHOOSE) {
            menu(pixels, font, x0, y0);
            labels = new String[]{null, null, Lang.t("B: Volver", "B: Back")};
            enabled = null;
        } else if (mode == LIST) {
            list(pixels, font, x0, y0);
            if (filtering) filters(pixels, font, small, x0, y0);
            labels = new String[]{Lang.t("◀ Página", "◀ Page"), Lang.t("▶ Página", "▶ Page"),
                    Lang.t("B: Volver", "B: Back"), Lang.t("X: Filtro", "X: Filter")};
            enabled = new boolean[]{cursor > 0, page != null && cursor < page.count - 1, true, true};
        } else {
            if (entryPage == AREA_PAGE) area(pixels, font, x0, y0);
            else entry(pixels, font, x0, y0);
            labels = new String[]{Lang.t("▲ Anterior", "▲ Previous"), Lang.t("▼ Siguiente", "▼ Next"),
                    Lang.t("B: Lista", "B: List"), entryPage == AREA_PAGE ? "◀ Info" : Lang.t("▶ Área", "▶ Area")};
            enabled = null;
        }
        String summary = filterSummary();
        String text = mode != LIST ? null : filtering ? Lang.t("Cruceta: cambiar · A: cerrar · B: cerrar",
                "D-pad: change · A: close · B: close")
                : summary != null ? Lang.t("Filtro: ", "Filter: ") + summary + Lang.t(" · A: ver la ficha",
                        " · A: see the entry")
                : Lang.t("A: ver la ficha de la especie elegida · X: filtrar la lista",
                        "A: see the chosen species' entry · X: filter the list");
        ScreenStrip.draw(pixels, art, small, width, height, y0 + SCREEN_HEIGHT + ScreenStrip.GAP, text, labels,
                enabled, stripBoxes);
    }

    /** The filter window over the list: which species, a type, an initial, and clearing it all. */
    private void filters(Pixels pixels, Pixels.Font font, Pixels.Font small, int x0, int y0) {
        filterBoxes.clear();
        int boxWidth = 380, boxHeight = 24 + FILTER_ROWS * FILTER_ROW + 24;
        int bx = x0 + (SCREEN_WIDTH - boxWidth) / 2, by = y0 + 60;
        // The list stays behind, dimmed, as the game's search screen leaves it.
        pixels.rect(x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT, Color.argb(150, 0, 0, 0));
        boolean dark = PanelStyle.window(pixels, art, bx, by, boxWidth, boxHeight);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int muted = PanelStyle.base(dark, false), mutedShadow = PanelStyle.shadow(dark, false);
        String[] names = {Lang.t("Especies", "Species"), Lang.t("Tipo", "Type"), Lang.t("Inicial", "Initial"),
                Lang.t("Quitar el filtro", "Clear the filter")};
        String[] values = {statusName(status), typeName(),
                letter == 0 ? Lang.t("Todas", "All") : String.valueOf(Character.toUpperCase(letter)), null};
        Bitmap arrow = image(GameFiles.UI, "sel_arrow");
        for (int i = 0; i < FILTER_ROWS; i++) {
            int y = by + 12 + i * FILTER_ROW;
            filterBoxes.add(new int[]{bx + 8, y, boxWidth - 16, FILTER_ROW, i});
            if (i == filterCursor && arrow != null) pixels.image(arrow, bx + 14, y + (FILTER_ROW - arrow.getHeight()) / 2);
            boolean on = i < FILTER_ROWS - 1 || filtered();
            pixels.text(font, names[i], bx + 36, y, values[i] == null ? boxWidth - 52 : 130, FILTER_ROW, Pixels.LEFT,
                    on ? base : muted, on ? shadow : mutedShadow);
            if (values[i] != null)
                pixels.text(font, "◀ " + values[i] + " ▶", bx + 160, y, boxWidth - 176, FILTER_ROW, Pixels.CENTER,
                        base, shadow);
        }
        pixels.text(small,
                typeRow >= 0 ? Lang.t("El tipo solo se sabe de las capturadas.",
                "Only caught species have a known type.")
                : letter != 0 ? Lang.t("La inicial solo se sabe de las vistas.",
                        "Only seen species have a known initial.") : Lang.t("Toca un lado de la fila para cambiarla.",
                        "Tap a side of the row to change it."),
                bx + 16, by + boxHeight - 34, boxWidth - 32, 22, Pixels.CENTER, muted, mutedShadow);
    }

    /**
     * A species' area, as the game's area page frames it: the places it lives,
     * with how it is met in each, those not visited only counted.
     */
    private void area(Pixels pixels, Pixels.Font font, int x0, int y0) {
        DexState.Entry e = entry != null && entry.position == cursor ? entry : null;
        Bitmap overlay = image(DEX, "overlay_area");
        if (overlay != null) pixels.image(overlay, x0, y0);
        if (e == null) {
            pixels.text(font, Lang.t("Cargando…", "Loading…"), x0, y0 + 160, SCREEN_WIDTH, 40, Pixels.CENTER, WHITE,
                    BLACK);
            return;
        }
        pageBar(pixels, x0, y0);
        pixels.textAt(font, e.name, x0 + 414, y0 + 50, Pixels.CENTER, BASE, SHADOW);
        pixels.textAt(font, Lang.t("Área de ", "Area of ") + e.name, x0 + SCREEN_WIDTH / 2, y0 + 358, Pixels.CENTER,
                BASE, SHADOW);
        List<DexState.Place> places = e.places == null ? Collections.emptyList() : e.places;
        if (places.isEmpty() && e.unvisited == 0) {
            Bitmap none = image(DEX, "overlay_areanone");
            if (none != null) pixels.image(none, x0 + 108, y0 + 188);
            pixels.textAt(font,
                    e.places == null ? Lang.t("Área sin datos", "No area data") : Lang.t("Área desconocida",
                    "Area unknown"), x0 + SCREEN_WIDTH / 2, y0 + SCREEN_HEIGHT / 2 + 6, Pixels.CENTER, BASE, SHADOW);
            return;
        }
        int rowTop = y0 + 88, rowHeight = 30, rows = (y0 + 340 - rowTop) / rowHeight;
        int shown = Math.min(places.size(), e.unvisited > 0 || places.size() > rows ? rows - 1 : rows);
        for (int i = 0; i < shown; i++) {
            DexState.Place place = places.get(i);
            int y = rowTop + i * rowHeight;
            String methods = String.join(", ", place.methods);
            int methodsWidth = Math.min(220, pixels.measure(font, methods) + 8);
            pixels.text(font, place.name, x0 + 30, y, SCREEN_WIDTH - 60 - methodsWidth, rowHeight, Pixels.LEFT, WHITE,
                    BLACK);
            pixels.text(font, methods, x0 + SCREEN_WIDTH - 30 - methodsWidth, y, methodsWidth, rowHeight, Pixels.RIGHT,
                    AREA_METHOD, BLACK);
        }
        int more = places.size() - shown;
        String rest = null;
        if (more > 0 && e.unvisited > 0)
            rest = Lang.f("Y %d sitios más, y %d sin visitar.", "And %d more places, and %d not visited.", more,
                    e.unvisited);
        else if (more > 0)
            rest = more == 1 ? Lang.t("Y 1 sitio más.", "And 1 more place.")
                    : Lang.f("Y %d sitios más.", "And %d more places.", more);
        else if (e.unvisited > 0)
            rest = (places.isEmpty() ? Lang.t("Vive en ", "It lives in ") : Lang.t("Y en ", "And in ")) + e.unvisited
                    + (e.unvisited == 1 ? Lang.t(" sitio que aún no has visitado.", " place you have not visited yet.")
                    : Lang.t(" sitios que aún no has visitado.", " places you have not visited yet."));
        if (rest != null)
            pixels.text(font, rest, x0 + 30, rowTop + shown * rowHeight, SCREEN_WIDTH - 60, rowHeight, Pixels.LEFT,
                    AREA_METHOD, BLACK);
    }

    /** The choice of Pokédex, with what has been seen and caught in each. */
    private void menu(Pixels pixels, Pixels.Font font, int x0, int y0) {
        // The heading window at (247, 136), its text inside the frame.
        pixels.text(font, Lang.t("VISTOS     OBTENIDOS", "SEEN       OWNED"), x0 + 247 + 16, y0 + 136 + 16, 250 - 32,
                MENU_ROW, Pixels.LEFT, WHITE, MENU_SHADOW);
        int count = choices.size() + 1;
        if (menuCursor < menuTop) menuTop = menuCursor;
        if (menuCursor >= menuTop + MENU_ROWS) menuTop = menuCursor - MENU_ROWS + 1;
        Bitmap arrow = image(GameFiles.UI, "sel_arrow_white");
        Bitmap marks = image(DEX, "icon_menuseenown");
        for (int i = menuTop; i < count && i < menuTop + MENU_ROWS; i++) {
            int x = x0 + MENU_X, y = y0 + MENU_Y + (i - menuTop) * MENU_ROW;
            rowBoxes.add(new int[]{x, y, SCREEN_WIDTH - 84 - 32, MENU_ROW, i});
            if (i == menuCursor && arrow != null) pixels.image(arrow, x, y + (MENU_ROW - arrow.getHeight()) / 2);
            String name = i < choices.size() ? choices.get(i).name : Lang.t("Salir", "Exit");
            pixels.text(font, name, x + 16, y, 220, MENU_ROW, Pixels.LEFT, WHITE, BLACK);
            if (i >= choices.size()) continue;
            DexState.Choice choice = choices.get(i);
            pixels.text(font, Integer.toString(choice.seen), x + 254, y, 64, MENU_ROW, Pixels.CENTER, WHITE, BLACK);
            pixels.text(font, Integer.toString(choice.owned), x + 350, y, 64, MENU_ROW, Pixels.CENTER, WHITE, BLACK);
            if (marks != null && choice.total > 0) {
                pixels.image(marks, choice.seen >= choice.total ? 24 : 0, 0, 24, 24, x + 236, y + 6);
                pixels.image(marks, choice.owned >= choice.total ? 24 : 0, 24, 24, 24, x + 332, y + 6);
            }
        }
    }

    /** The numbered list, with the chosen species' picture and the counts on the left. */
    private void list(Pixels pixels, Pixels.Font font, int x0, int y0) {
        String title = page != null ? page.name : nameOf(dex);
        pixels.textAt(font, title, x0 + 296, y0 + 10, Pixels.CENTER, WHITE, BLACK);
        if (page == null) {
            pixels.text(font, Lang.t("Cargando…", "Loading…"), x0 + 206, y0 + 160, 276, 40, Pixels.CENTER, BASE,
                    SHADOW);
            return;
        }
        DexState.Row chosen = row(cursor);
        if (chosen != null && chosen.seen) {
            pixels.textAt(font, chosen.name, x0 + 112, y0 + 58, Pixels.CENTER, BASE, SHADOW);
            centredFrontSprite(pixels, chosen.sprite, x0 + 112, y0 + 196, 224, 216);
        } else if (chosen != null) {
            // Without silhouettes the game shows its "?" picture for a species not seen.
            centredFrontSprite(pixels, UNKNOWN, x0 + 112, y0 + 196, 224, 216);
        }
        if (page.count == 0)
            pixels.text(font, Lang.t("Ninguna especie con este filtro.", "No species with this filter."), x0 + 206,
                    y0 + 160, 276, 40, Pixels.CENTER, BASE, SHADOW);
        pixels.textAt(font, Lang.t("Avistados:", "Seen:"), x0 + 26, y0 + 314, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Integer.toString(page.seen), x0 + 136, y0 + 314, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Lang.t("Capturados:", "Owned:"), x0 + 26, y0 + 346, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Integer.toString(page.owned), x0 + 152, y0 + 346, Pixels.LEFT, BASE, SHADOW);
        if (cursor < top) top = cursor;
        if (cursor >= top + LIST_ROWS) top = cursor - LIST_ROWS + 1;
        top = Math.max(0, Math.min(top, Math.max(0, page.count - LIST_ROWS)));
        Bitmap own = image(DEX, "icon_own"), seen = image(DEX, "icon_seen");
        for (int i = top; i < page.count && i < top + LIST_ROWS; i++) {
            int x = x0 + LIST_X, y = y0 + LIST_Y + (i - top) * LIST_ROW;
            rowBoxes.add(new int[]{x, y, 276 - 32, LIST_ROW, i});
            DexState.Row row = row(i);
            // The game writes each row in a box 32 high from 5 below its top.
            if (row == null) {
                pixels.text(font, "…", x + 52, y + 5, 48, LIST_ROW, Pixels.LEFT, BASE, SHADOW);
                continue;
            }
            Bitmap ball = row.owned ? own : row.seen ? seen : null;
            if (ball != null) pixels.image(ball, x + 10, y + 10);
            pixels.text(font, String.format(Locale.ROOT, "%03d", row.number), x + 52, y + 5, 48, LIST_ROW, Pixels.LEFT,
                    BASE, SHADOW);
            pixels.text(font, row.seen ? row.name : "----------", x + 100, y + 5, 244 - 100, LIST_ROW, Pixels.LEFT,
                    BASE, SHADOW);
        }
        slider(pixels, x0, y0, page.count);
        Bitmap marker = image(DEX, "cursor_list");
        if (marker != null && cursor >= top && cursor < top + LIST_ROWS) {
            // Over the rows, cut to the window's contents (244 x 332).
            pixels.canvas().save();
            pixels.canvas().clipRect(x0 + LIST_X, y0 + LIST_Y, x0 + LIST_X + 244, y0 + LIST_Y + 332);
            pixels.image(marker, x0 + LIST_X, y0 + LIST_Y + (cursor - top) * LIST_ROW + 2);
            pixels.canvas().restore();
        }
    }

    /** A species' page: everything for one caught, its name and picture for one only seen. */
    private void entry(Pixels pixels, Pixels.Font font, int x0, int y0) {
        DexState.Entry e = entry != null && entry.position == cursor ? entry : null;
        if (e == null) {
            pixels.text(font, Lang.t("Cargando…", "Loading…"), x0, y0 + 160, SCREEN_WIDTH, 40, Pixels.CENTER, BASE,
                    SHADOW);
            return;
        }
        pageBar(pixels, x0, y0);
        centredFrontSprite(pixels, e.sprite, x0 + 104, y0 + 136, 208, 200);
        if (e.owned) pixels.image(image(DEX, "icon_own"), x0 + 212, y0 + 44);
        pixels.textAt(font, String.format(Locale.ROOT, "%03d  %s", e.number, e.name), x0 + 246, y0 + 48, Pixels.LEFT,
                WHITE, BLACK);
        // "Pokémon Semilla" in Spanish, "Seed Pokémon" in English: the game's
        // language, which gives the category, decides the order.
        String category = e.owned ? e.category : "?????";
        pixels.textAt(font, Lang.gameEnglish() ? category + " Pokémon" : "Pokémon " + category, x0 + 246, y0 + 80,
                Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Lang.t("Altura", "Height"), x0 + 314, y0 + 164, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Lang.t("Peso", "Weight"), x0 + 314, y0 + 196, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, e.owned ? String.format(Locale.ROOT, "%.1f m", e.height / 10f) : "????.? m",
                x0 + 470, y0 + 164, Pixels.RIGHT, BASE, SHADOW);
        pixels.textAt(font, e.owned ? String.format(Locale.ROOT, "%.1f kg", e.weight / 10f) : "????.? kg",
                x0 + 482, y0 + 196, Pixels.RIGHT, BASE, SHADOW);
        if (!e.owned) return;
        Bitmap types = image(DEX, "icon_types");
        for (int i = 0; i < e.types.size(); i++) {
            int row = e.types.get(i);
            if (types != null && row >= 0 && types.getHeight() >= (row + 1) * 32)
                pixels.image(types, 0, row * 32, Math.min(96, types.getWidth()), 32, x0 + 296 + 100 * i, y0 + 120);
        }
        String[] foot = GameFiles.picture(e.footprint);
        Bitmap footprint = foot == null ? null : image(foot[0], foot[1]);
        if (footprint != null) pixels.image(footprint, x0 + 226, y0 + 138);
        List<String> lines = pixels.wrap(font, e.text, SCREEN_WIDTH - 80, 4);
        for (int i = 0; i < lines.size(); i++)
            pixels.textAt(font, lines.get(i), x0 + 40, y0 + 246 + 32 * i, Pixels.LEFT, BASE, SHADOW);
    }

    /** The list's slider at x 468: arrows while there are rows above or below, and the box on its rail. */
    private void slider(Pixels pixels, int x0, int y0, int count) {
        Bitmap slider = image(DEX, "icon_slider");
        if (slider == null || slider.getWidth() < 80 || slider.getHeight() < 40) return;
        int x = x0 + 468;
        if (top > 0) pixels.image(slider, 0, 0, 40, 30, x, y0 + 48);
        if (top + LIST_ROWS < count) pixels.image(slider, 0, 30, 40, 30, x, y0 + 346);
        if (count <= LIST_ROWS) return;
        int rail = 268;
        int box = rail * LIST_ROWS / count;
        box += Math.min((rail - box) / 2, rail / 6);
        box = Math.max(box, 40);
        int y = y0 + 78 + (rail - box) * top / (count - LIST_ROWS);
        pixels.image(slider, 40, 0, 40, 8, x, y);
        for (int i = 0; i * 16 < box - 8 - 16; i++)
            pixels.image(slider, 40, 8, 40, Math.min(16, box - 8 - 16 - i * 16), x, y + 8 + i * 16);
        pixels.image(slider, 40, 24, 40, 16, x, y + box - 16);
    }

    /**
     * The species page's tabs. The panel shows the first two, INFO and AREA;
     * the others stay in the game's own Pokédex.
     */
    private void pageBar(Pixels pixels, int x0, int y0) {
        String[] pages = {"page_info", "page_area", "page_forms", "page_data"};
        for (int i = 0; i < pages.length; i++) {
            Bitmap tab = image(DEX, pages[i]);
            if (tab != null && tab.getHeight() >= 56)
                pixels.image(tab, 0, i == entryPage ? 28 : 0, Math.min(86, tab.getWidth()), 28, x0 + 78 + 90 * i,
                        y0 + 9);
        }
        // An arrow is white where there is a page to go to here, grey where there is not.
        Bitmap arrows = image(DEX, "page_arrows");
        if (arrows != null && arrows.getWidth() >= 38 && arrows.getHeight() >= 48) {
            pixels.image(arrows, 0, entryPage > INFO_PAGE ? 24 : 0, 18, 24, x0 + 56, y0 + 11);
            pixels.image(arrows, 20, entryPage < AREA_PAGE ? 24 : 0, 18, 24, x0 + 438, y0 + 11);
        }
    }

    private String nameOf(int number) {
        for (DexState.Choice choice : choices) if (choice.dex == number) return choice.name;
        return "Pokédex";
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }
}
