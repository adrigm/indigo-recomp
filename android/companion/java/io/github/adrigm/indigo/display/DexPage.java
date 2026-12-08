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
    // The choice of Pokédex: a command window at (40, 192), 192 high.
    private static final int MENU_X = 40 + 16, MENU_Y = 192 + 16, MENU_ROW = 32, MENU_ROWS = 5;
    // The list: a window at (206, 30), 276 x 364.
    private static final int LIST_X = 206 + 16, LIST_Y = 30 + 16, LIST_ROW = 32, LIST_ROWS = 10;
    private static final int PAGE = 40;

    private final Listener listener;
    private final int[][] stripBoxes = new int[3][];
    private final List<int[]> rowBoxes = new ArrayList<>();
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
        menuCursor = menuTop = 0;
        page = null;
        entry = null;
        askedStart = -1;
        listener.show("dex", 0, 0);
        redraw();
    }

    void render(DexState next, boolean connected) {
        this.connected = connected;
        if (next != null) {
            choices = next.choices;
            if (next.page != null && next.page.dex == dex) page = next.page;
            entry = next.entry != null && next.entry.dex == dex ? next.entry : null;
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
        if (mode == ENTRY) {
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
        if (!accept && !up && !down && !left && !right) return false;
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
        return true;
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
        entry = null;
        listener.show("dexentry", dex + 2, cursor);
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
            listener.show("dexentry", dex + 2, cursor);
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
        listener.show("dex", dex + 2, start);
    }

    private DexState.Row row(int index) {
        if (page == null || index < page.start || index >= page.start + page.rows.size()) return null;
        return page.rows.get(index - page.start);
    }

    @Override protected boolean tap(int x, int y) {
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
        if (mode == ENTRY && ScreenStrip.inside(stripBoxes[0], x, y)) { stepEntry(-1); return true; }
        if (mode == ENTRY && ScreenStrip.inside(stripBoxes[1], x, y)) { stepEntry(1); return true; }
        return false;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (mode == CHOOSE) {
            setContentDescription("Pokédex. Elige una Pokédex");
            return;
        }
        DexState.Row row = row(cursor);
        String name = row == null ? "" : row.seen ? row.name : "desconocido";
        setContentDescription("Pokédex" + (mode == ENTRY ? ", ficha de " : ", ") + name);
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        rowBoxes.clear();
        int x0 = Math.max(0, (width - SCREEN_WIDTH) / 2), y0 = TOP;
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        String background = mode == CHOOSE ? "bg_menu" : mode == LIST ? "bg_list" : "bg_info";
        Bitmap bg = image(DEX, background);
        if (bg != null) pixels.image(bg, x0, y0);
        else pixels.rect(x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT, PanelStyle.SURFACE);
        String[] labels;
        boolean[] enabled;
        if (!connected || mode == CHOOSE && waiting) {
            pixels.text(font, connected ? "Cargando…" : "En pausa", x0, y0 + 160, SCREEN_WIDTH, 40, Pixels.CENTER,
                    WHITE, BLACK);
            labels = new String[]{null, null, "B: Volver"};
            enabled = null;
        } else if (mode == CHOOSE) {
            menu(pixels, font, x0, y0);
            labels = new String[]{null, null, "B: Volver"};
            enabled = null;
        } else if (mode == LIST) {
            list(pixels, font, x0, y0);
            labels = new String[]{"◀ Página", "▶ Página", "B: Volver"};
            enabled = new boolean[]{cursor > 0, page != null && cursor < page.count - 1, true};
        } else {
            entry(pixels, font, x0, y0);
            labels = new String[]{"▲ Anterior", "▼ Siguiente", "B: Lista"};
            enabled = null;
        }
        ScreenStrip.draw(pixels, art, small, width, height, y0 + SCREEN_HEIGHT + ScreenStrip.GAP,
                mode == LIST ? "A: ver la ficha de la especie elegida" : null, labels, enabled, stripBoxes);
    }

    /** The choice of Pokédex, with what has been seen and caught in each. */
    private void menu(Pixels pixels, Pixels.Font font, int x0, int y0) {
        pixels.textAt(font, "VISTOS", x0 + 286 + 16, y0 + 136 + 16, Pixels.LEFT, WHITE, MENU_SHADOW);
        pixels.textAt(font, "CAPTURADOS", x0 + 286 + 208 - 16, y0 + 136 + 16, Pixels.RIGHT, WHITE, MENU_SHADOW);
        int count = choices.size() + 1;
        if (menuCursor < menuTop) menuTop = menuCursor;
        if (menuCursor >= menuTop + MENU_ROWS) menuTop = menuCursor - MENU_ROWS + 1;
        Bitmap arrow = image(GameFiles.UI, "sel_arrow_white");
        Bitmap marks = image(DEX, "icon_menuseenown");
        for (int i = menuTop; i < count && i < menuTop + MENU_ROWS; i++) {
            int x = x0 + MENU_X, y = y0 + MENU_Y + (i - menuTop) * MENU_ROW;
            rowBoxes.add(new int[]{x, y, SCREEN_WIDTH - 84 - 32, MENU_ROW, i});
            if (i == menuCursor && arrow != null) pixels.image(arrow, x, y + (MENU_ROW - arrow.getHeight()) / 2);
            String name = i < choices.size() ? choices.get(i).name : "Salir";
            pixels.text(font, name, x + 16, y, 220, MENU_ROW, Pixels.LEFT, WHITE, BLACK);
            if (i >= choices.size()) continue;
            DexState.Choice choice = choices.get(i);
            pixels.text(font, Integer.toString(choice.seen), x + 254, y, 64, MENU_ROW, Pixels.RIGHT, WHITE, BLACK);
            pixels.text(font, Integer.toString(choice.owned), x + 350, y, 64, MENU_ROW, Pixels.RIGHT, WHITE, BLACK);
            if (marks != null && choice.total > 0) {
                pixels.image(marks, choice.seen >= choice.total ? 24 : 0, 0, 24, 24, x + 236, y + 2);
                pixels.image(marks, choice.owned >= choice.total ? 24 : 0, 24, 24, 24, x + 332, y + 2);
            }
        }
    }

    /** The numbered list, with the chosen species' picture and the counts on the left. */
    private void list(Pixels pixels, Pixels.Font font, int x0, int y0) {
        String title = page != null ? page.name : nameOf(dex);
        pixels.textAt(font, title, x0 + 296, y0 + 10, Pixels.CENTER, WHITE, BLACK);
        if (page == null) {
            pixels.text(font, "Cargando…", x0 + 206, y0 + 160, 276, 40, Pixels.CENTER, BASE, SHADOW);
            return;
        }
        DexState.Row chosen = row(cursor);
        if (chosen != null && chosen.seen) {
            pixels.textAt(font, chosen.name, x0 + 112, y0 + 58, Pixels.CENTER, BASE, SHADOW);
            sprite(pixels, chosen.sprite, x0 + 112, y0 + 196);
        }
        pixels.textAt(font, "Avistados:", x0 + 26, y0 + 314, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Integer.toString(page.seen), x0 + 136, y0 + 314, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, "Capturados:", x0 + 26, y0 + 346, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, Integer.toString(page.owned), x0 + 152, y0 + 346, Pixels.LEFT, BASE, SHADOW);
        if (cursor < top) top = cursor;
        if (cursor >= top + LIST_ROWS) top = cursor - LIST_ROWS + 1;
        top = Math.max(0, Math.min(top, Math.max(0, page.count - LIST_ROWS)));
        Bitmap own = image(DEX, "icon_own"), seen = image(DEX, "icon_seen");
        for (int i = top; i < page.count && i < top + LIST_ROWS; i++) {
            int x = x0 + LIST_X, y = y0 + LIST_Y + (i - top) * LIST_ROW;
            rowBoxes.add(new int[]{x, y, 276 - 32, LIST_ROW, i});
            DexState.Row row = row(i);
            int left = x + 16;
            if (row == null) {
                pixels.textAt(font, "…", left + 36, y + 6, Pixels.LEFT, BASE, SHADOW);
                continue;
            }
            Bitmap ball = row.owned ? own : row.seen ? seen : null;
            if (ball != null) pixels.image(ball, left - 6, y + 10);
            pixels.textAt(font, String.format(Locale.ROOT, "%03d", row.number), left + 36, y + 6, Pixels.LEFT, BASE, SHADOW);
            pixels.textAt(font, row.seen ? row.name : "----------", left + 84, y + 6, Pixels.LEFT, BASE, SHADOW);
        }
        Bitmap marker = image(DEX, "cursor_list");
        if (marker != null && cursor >= top && cursor < top + LIST_ROWS)
            pixels.image(marker, x0 + LIST_X, y0 + LIST_Y + (cursor - top) * LIST_ROW + 2);
    }

    /** A species' page: everything for one caught, its name and picture for one only seen. */
    private void entry(Pixels pixels, Pixels.Font font, int x0, int y0) {
        DexState.Entry e = entry != null && entry.position == cursor ? entry : null;
        if (e == null) {
            pixels.text(font, "Cargando…", x0, y0 + 160, SCREEN_WIDTH, 40, Pixels.CENTER, BASE, SHADOW);
            return;
        }
        sprite(pixels, e.sprite, x0 + 104, y0 + 136);
        if (e.owned) pixels.image(image(DEX, "icon_own"), x0 + 212, y0 + 44);
        pixels.textAt(font, String.format(Locale.ROOT, "%03d  %s", e.number, e.name), x0 + 246, y0 + 48, Pixels.LEFT,
                WHITE, BLACK);
        pixels.textAt(font, "Pokémon " + (e.owned ? e.category : "?????"), x0 + 246, y0 + 80, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, "Altura", x0 + 314, y0 + 164, Pixels.LEFT, BASE, SHADOW);
        pixels.textAt(font, "Peso", x0 + 314, y0 + 196, Pixels.LEFT, BASE, SHADOW);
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

    /** A species' front picture, its first frame, centred on (cx, cy). */
    private void sprite(Pixels pixels, String path, int cx, int cy) {
        String[] where = GameFiles.picture(path);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet == null) return;
        int size = Math.min(sheet.getWidth(), sheet.getHeight());
        pixels.image(sheet, 0, 0, size, size, cx - size / 2, cy - size / 2);
    }

    private String nameOf(int number) {
        for (DexState.Choice choice : choices) if (choice.dex == number) return choice.name;
        return "Pokédex";
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }
}
