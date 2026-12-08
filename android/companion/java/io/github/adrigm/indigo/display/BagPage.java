// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Bolsa: the Bag as Añil's own Bag screen draws it (its "Bag with
 * interactuable party" plugin): the pocket's colours, name and icons, the
 * party down the left, the item list with the game's cursor and slider, and
 * the chosen item's picture and description at the foot, all at the game's
 * positions on its 512x384 screen. Left and right change pocket, as in the
 * game; A on an item offers to use it.
 */
final class BagPage extends PixelView {
    interface Listener {
        /** Asks the game for another pocket, or another page of this one. */
        void showPocket(int pocket, int page);

        /** Uses an item as the Bag's "Usar" does. */
        void useItem(String itemId);

        /** Something was asked that cannot happen now; {@code reason} says why. */
        void refused(String reason);

        /** "CERRAR MOCHILA": the controller goes back to the game. */
        void close();
    }

    static final String BAG = GameFiles.UI + "/Bag Screen with Party";
    private static final int SCREEN_WIDTH = 512, SCREEN_HEIGHT = 384;
    private static final int TOP = 2, MARGIN = 6, GAP = 4;

    // The pocket's background, gradient and dots colours, pockets 1 to 8.
    private static final int[][] POCKET_COLORS = {
            {Color.rgb(233, 152, 189), Color.rgb(255, 37, 187), Color.rgb(213, 89, 141)},
            {Color.rgb(233, 161, 152), Color.rgb(255, 134, 37), Color.rgb(224, 112, 56)},
            {Color.rgb(233, 197, 152), Color.rgb(255, 177, 37), Color.rgb(200, 136, 32)},
            {Color.rgb(216, 233, 152), Color.rgb(194, 255, 37), Color.rgb(128, 168, 32)},
            {Color.rgb(175, 233, 152), Color.rgb(78, 255, 37), Color.rgb(32, 160, 72)},
            {Color.rgb(152, 220, 233), Color.rgb(37, 212, 255), Color.rgb(24, 144, 176)},
            {Color.rgb(152, 187, 233), Color.rgb(37, 125, 255), Color.rgb(48, 112, 224)},
            {Color.rgb(178, 152, 233), Color.rgb(145, 37, 255), Color.rgb(144, 72, 216)}};

    // The pocket's name and icons.
    private static final int POCKET_NAME_X = 297, POCKET_NAME_Y = 23;
    private static final int POCKET_NAME = Color.rgb(255, 255, 255), POCKET_NAME_OUTLINE = Color.rgb(78, 83, 100);
    private static final int[] POCKET_ICON_X = {372, 386, 402, 416, 432, 446, 462, 476};
    private static final int POCKET_ICON = 28;

    // The item list: a box at (230, 54), 262x236, whose rows are 32 pixels from y 56.
    // Six rows scroll as a page; a seventh shows in part under them.
    private static final int LIST_LEFT = 230, LIST_TOP = 54, LIST_RIGHT = 492, LIST_BOTTOM = 290;
    private static final int ROW_TOP = 56, ROW = 32, ROWS = 6;
    private static final int CURSOR_X = 220, CURSOR_WIDTH = 282, NAME_X = 236, NAME_DY = 26, QUANTITY_RIGHT = 486;
    private static final int REGISTER_X = 430, REGISTER_DY = 24, REGISTER_WIDTH = 56, REGISTER_HEIGHT = 24;
    private static final int ROW_BASE = Color.rgb(240, 240, 250), ROW_SHADOW = Color.rgb(107, 107, 117);
    private static final int CHOSEN_BASE = Color.rgb(78, 86, 100), CHOSEN_SHADOW = Color.rgb(157, 171, 178);

    // The slider beside the list.
    private static final int SLIDER_X = 484, SLIDER_TOP = 80, SLIDER_HEIGHT = 174, SLIDER_MIN = 38;
    private static final int SLIDER_FILL = Color.rgb(255, 255, 255), SLIDER_BORDER = Color.rgb(0x4e, 0x53, 0x64);

    // The bar at the foot from y 292: the chosen item's picture and its description.
    private static final int FOOT_TOP = 292;
    private static final int ICON_X = 48, ICON_Y = 338;
    private static final int TEXT_X = 88, TEXT_Y = 288, TEXT_WIDTH = 384, TEXT_LINES = 3;
    private static final int TEXT = Color.rgb(239, 239, 239), TEXT_SHADOW = Color.rgb(107, 107, 117);

    // The party down the left: two columns of 110x100 panels.
    private static final int SLOT_WIDTH = 110, SLOT_HEIGHT = 100;
    private static final int HP_WIDTH = 94;
    private static final int HP_TEXT = Color.rgb(255, 255, 255), HP_OUTLINE = Color.rgb(40, 40, 40);
    private static final int MALE = Color.rgb(116, 162, 237), FEMALE = Color.rgb(237, 116, 140);
    private static final int GENDER_OUTLINE = Color.rgb(0, 0, 0);
    private static final int STATUS_WIDTH = 44, STATUS_HEIGHT = 16;
    // The list's window in the themes that draw their own Bag, its slider rail beside it.
    private static final int OWN_LIST_X = 220, OWN_LIST_Y = 52, OWN_LIST_WIDTH = 276, OWN_LIST_HEIGHT = 238;

    private static final int KEEP = 0, FIRST = 1, LAST = 2;
    /** The Bag's last row, after the last item of a pocket. */
    private static final String CLOSE = "CERRAR MOCHILA";
    private static final String CLOSE_ID = "\u0000close";
    /** How long a pocket or page asked for holds the cursor before it may be asked again. */
    private static final long PATIENCE = 1500;

    private final Listener listener;
    private final List<ExplorationState.Item> items = new ArrayList<>();
    private final List<ExplorationState.Pocket> pockets = new ArrayList<>();
    private final List<TeamSnapshot.Member> party = new ArrayList<>();
    private final List<int[]> rowBoxes = new ArrayList<>();
    private final List<int[]> pocketBoxes = new ArrayList<>();
    private final List<int[]> commandBoxes = new ArrayList<>();
    private MenuSounds sounds;
    private String message = "Cargando…";
    private int pocket = 1, page, pageCount = 1, count;
    private int selected;
    private String selectedId;
    private int top;
    /** The pocket and page asked for and not yet shown, and where the cursor lands on it. */
    private int wantedPocket = 1, wantedPage, landing = KEEP;
    private boolean waiting;
    private long askedAt;
    private boolean canUse;
    private boolean focused;
    /** The "Usar / Cancelar" choice for {@link #commandItem}, while it is open. */
    private boolean commands;
    private int command;
    private String commandItem;
    /** Whether the list's and the foot's windows are dark, in the themes that draw their own Bag. */
    private boolean listDark, footDark;

    BagPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("Bolsa");
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    /** The pocket shown when the Bag opens, or the one asked for last. */
    int pocket() {
        return waiting ? wantedPocket : pocket;
    }

    int page() {
        return waiting ? wantedPage : page;
    }

    void setPanelFocus(boolean value) {
        if (focused == value) return;
        focused = value;
        redraw();
    }

    /** Whether the game can use an item now. */
    void setCanUse(boolean value) {
        if (canUse == value) return;
        canUse = value;
        if (!value) commands = false;
        redraw();
    }

    void render(ExplorationState.Bag bag, List<TeamSnapshot.Member> members, boolean connected) {
        party.clear();
        if (members != null) for (int i = 0; i < members.size() && i < 6; i++) party.add(members.get(i));
        if (!connected || bag == null) {
            message = connected ? "Cargando…" : "En pausa";
            commands = false;
            describe();
            redraw();
            return;
        }
        pockets.clear();
        pockets.addAll(bag.pockets);
        if (bag.pocket == 0) {
            // The whole Bag at once: the game shows it a pocket at a time.
            message = "Cargando…";
            if (!waiting()) ask(Math.max(1, wantedPocket), 0, FIRST, false);
            redraw();
            return;
        }
        message = null;
        pocket = bag.pocket;
        page = bag.page;
        pageCount = bag.pageCount;
        count = Math.max(bag.count, bag.items.size());
        items.clear();
        items.addAll(bag.items);
        if (waiting && pocket == wantedPocket && page == wantedPage) {
            waiting = false;
            if (landing != KEEP) selected = landing == LAST ? rows() - 1 : 0;
            landing = KEEP;
        } else {
            int restored = indexOf(selectedId);
            if (restored >= 0) selected = restored;
        }
        selected = Math.max(0, Math.min(selected, rows() - 1));
        selectedId = rows() == 0 ? null : idAt(selected);
        if (commands && (selectedId == null || !selectedId.equals(commandItem))) commands = false;
        scroll();
        describe();
        redraw();
    }

    /** B: closes the item's choice. Returns false when it was not open. */
    boolean cancel() {
        if (!commands) return false;
        commands = false;
        play(MenuSounds.CANCEL);
        redraw();
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean accept = key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER;
        boolean up = key == KeyEvent.KEYCODE_DPAD_UP, down = key == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean left = key == KeyEvent.KEYCODE_DPAD_LEFT, right = key == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!accept && !up && !down && !left && !right) return false;
        boolean first = event.getRepeatCount() == 0;
        if (commands) {
            if ((up || down) && first || (up && command > 0) || (down && command < 1)) {
                command = up ? Math.max(0, command - 1) : Math.min(1, command + 1);
                if (first && (up && command == 0 || down && command == 1)) play(MenuSounds.CURSOR);
                redraw();
            } else if (accept && first) {
                runCommand();
            }
            return true;
        }
        if (message != null) return true;
        if (accept) {
            if (first) choose();
        } else if (left || right) {
            if (first || !waiting()) changePocket(left ? -1 : 1);
        } else {
            move(up ? -1 : 1, first);
        }
        return true;
    }

    // ---------------------------------------------------------------- choices

    private void move(int step, boolean wrap) {
        if (waiting() || rows() == 0) return;
        int next = selected + step;
        if (next < 0) {
            if (page > 0) ask(pocket, page - 1, LAST, true);
            else if (!wrap) return;
            else if (pageCount > 1) ask(pocket, pageCount - 1, LAST, true);
            else select(rows() - 1);
        } else if (next >= rows()) {
            if (page + 1 < pageCount) ask(pocket, page + 1, FIRST, true);
            else if (!wrap) return;
            else if (pageCount > 1) ask(pocket, 0, FIRST, true);
            else select(0);
        } else {
            select(next);
        }
    }

    private void select(int index) {
        if (index < 0 || index >= rows()) return;
        if (index != selected) play(MenuSounds.CURSOR);
        selected = index;
        selectedId = idAt(index);
        scroll();
        describe();
        redraw();
    }

    private void changePocket(int step) {
        int total = pockets.isEmpty() ? 8 : pockets.size();
        int next = ((pocket() - 1 + step) % total + total) % total + 1;
        ask(next, 0, FIRST, true);
    }

    private void showPocket(int number) {
        if (number == pocket() && !waiting) return;
        ask(number, 0, FIRST, true);
    }

    private void ask(int number, int wanted, int land, boolean sound) {
        wantedPocket = number;
        wantedPage = wanted;
        landing = land;
        waiting = true;
        askedAt = SystemClock.uptimeMillis();
        commands = false;
        if (sound) play(MenuSounds.CURSOR);
        listener.showPocket(number, wanted);
        redraw();
    }

    /** Whether a pocket or page was asked for, has not come, and was asked for only just now. */
    private boolean waiting() {
        return waiting && SystemClock.uptimeMillis() - askedAt < PATIENCE;
    }

    private void choose() {
        if (selected >= items.size()) {
            if (rows() == 0) return;
            play(MenuSounds.CANCEL);
            listener.close();
            return;
        }
        ExplorationState.Item item = items.get(selected);
        if (!item.usable) {
            play(MenuSounds.BUZZER);
            listener.refused("Este objeto no se usa desde aquí. X: abre la Bolsa del juego.");
            return;
        }
        if (!canUse) {
            play(MenuSounds.BUZZER);
            listener.refused("Podrás usar objetos cuando vuelvas a moverte por el mapa.");
            return;
        }
        commands = true;
        command = 0;
        commandItem = item.id;
        play(MenuSounds.DECISION);
        redraw();
    }

    private void runCommand() {
        if (command != 0) {
            cancel();
            return;
        }
        String id = commandItem;
        commands = false;
        play(MenuSounds.DECISION);
        redraw();
        if (id != null && canUse) listener.useItem(id);
    }

    @Override protected boolean tap(int x, int y) {
        if (commands) {
            for (int i = 0; i < commandBoxes.size(); i++) {
                if (!inside(commandBoxes.get(i), x, y)) continue;
                command = i;
                runCommand();
                return true;
            }
            cancel();
            return true;
        }
        for (int i = 0; i < pocketBoxes.size(); i++) {
            if (!inside(pocketBoxes.get(i), x, y)) continue;
            showPocket(i + 1);
            return true;
        }
        for (int[] box : rowBoxes) {
            if (!inside(box, x, y)) continue;
            int index = box[4];
            if (index == selected) choose();
            else select(index);
            return true;
        }
        return false;
    }

    private static boolean inside(int[] box, int x, int y) {
        return box != null && x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3];
    }

    /** Keeps the chosen row in view, as Window_DrawableCommand moves its top row. */
    private void scroll() {
        if (selected < top) top = selected;
        else if (selected >= top + ROWS) top = selected - ROWS + 1;
        top = Math.max(0, Math.min(top, Math.max(0, rows() - ROWS)));
    }

    private int indexOf(String id) {
        if (id == null) return -1;
        for (int i = 0; i < rows(); i++) if (id.equals(idAt(i))) return i;
        return -1;
    }

    /** Whether this page ends the pocket, and so ends with "CERRAR MOCHILA". */
    private boolean closeRow() {
        return page + 1 >= pageCount;
    }

    private int rows() {
        return items.size() + (closeRow() ? 1 : 0);
    }

    private String idAt(int index) {
        return index < items.size() ? items.get(index).id : CLOSE_ID;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (message != null) {
            setContentDescription("Bolsa. " + message);
            return;
        }
        StringBuilder text = new StringBuilder("Bolsa. ").append(pocketName(pocket));
        if (selected >= items.size()) text.append(". ").append(CLOSE);
        else {
            ExplorationState.Item item = items.get(selected);
            text.append(". ").append(item.name).append(", ").append(item.quantity);
        }
        setContentDescription(text);
    }

    private String pocketName(int number) {
        for (ExplorationState.Pocket entry : pockets) if (entry.id == number) return entry.name;
        return "Bolsillo " + number;
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        int x0 = Math.max(0, (width - SCREEN_WIDTH) / 2), y0 = TOP;
        rowBoxes.clear();
        pocketBoxes.clear();
        commandBoxes.clear();
        int shown = message == null ? pocket : Math.max(1, wantedPocket);
        background(pixels, x0, y0, width, height, POCKET_COLORS[(shown - 1) % POCKET_COLORS.length]);
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        if (message != null) {
            int boxWidth = Math.min(width - 2 * MARGIN, 400);
            int boxX = (width - boxWidth) / 2;
            boolean dark = PanelStyle.window(pixels, art, boxX, y0 + 150, boxWidth, 64);
            pixels.text(font, message, boxX + 12, y0 + 150, boxWidth - 24, 64, Pixels.CENTER,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
            info(pixels, small, width, height, y0);
            return;
        }
        frames(pixels, x0, y0, width, height);
        for (int i = 0; i < 6; i++) slot(pixels, small, i, x0 + (i % 2) * 112 + 4, y0 + 96 * (i / 2) + 2);
        pockets(pixels, font, x0, y0);
        list(pixels, font, x0, y0);
        slider(pixels, x0, y0);
        foot(pixels, font, x0, y0);
        if (commands) commands(pixels, font, x0, y0);
        info(pixels, small, width, height, y0);
    }

    /**
     * The pocket's colours behind everything, as Añil colours its pictures
     * (Sprite#color at full strength: the colour replaces each pixel's, its
     * alpha stays): the background, the gradient over the top 292 rows and
     * the band of fading dots. The dots stand still here; the game slides
     * them sideways. Then the slots' shadows and the list and foot frames.
     */
    private void background(Pixels pixels, int x0, int y0, int width, int height, int[] colors) {
        if (PanelStyle.ownScreens()) {
            // The theme's page, with a band in the pocket's colour behind the pocket's name.
            PanelStyle.paintBackground(pixels, width, height);
            pixels.roundRect(x0 + 2, y0 + 2, SCREEN_WIDTH - 4, 46, 12, (colors[2] & 0xffffff) | 0x59000000);
            return;
        }
        pixels.clear(colors[0]);
        Bitmap gradient = image(BAG, "grad");
        if (gradient != null) {
            pixels.tint(colors[1]);
            pixels.extend(gradient, x0, y0, width, height, false);
            pixels.tint(0);
        }
        Bitmap dots = image(BAG, "panorama");
        if (dots != null) {
            // The dots repeat every 56 pixels; 560 keeps whole repeats.
            int period = Math.min(dots.getWidth(), 560);
            pixels.tint(colors[2]);
            for (int x = x0 - period * ((x0 + period - 1) / period); x < width; x += period)
                pixels.image(dots, 0, 0, period, dots.getHeight(), x, y0);
            pixels.tint(0);
        }
    }

    /** ui1 (the slots' shadows) and ui2 (list box, slider rail and the foot bar), the bar carried to the page's edges. */
    private void frames(Pixels pixels, int x0, int y0, int width, int height) {
        if (PanelStyle.ownScreens()) {
            listDark = PanelStyle.window(pixels, art, x0 + OWN_LIST_X, y0 + OWN_LIST_Y, OWN_LIST_WIDTH, OWN_LIST_HEIGHT);
            footDark = PanelStyle.window(pixels, art, x0 + 2, y0 + FOOT_TOP + 2, SCREEN_WIDTH - 4,
                    SCREEN_HEIGHT - FOOT_TOP - 2);
            return;
        }
        pixels.image(image(BAG, "ui1"), x0, y0);
        Bitmap frames = image(BAG, "ui2");
        if (frames == null) return;
        int w = frames.getWidth(), h = frames.getHeight();
        if (h > FOOT_TOP) {
            pixels.rect(0, y0 + FOOT_TOP, width, height - y0 - FOOT_TOP, frames.getPixel(w / 2, h - 1) | 0xff000000);
            pixels.stretch(frames, 0, h - 1, w, 1, x0, y0 + h, w, height - y0 - h);
        }
        pixels.image(frames, x0, y0);
    }

    /** The pocket's name and the eight pocket icons, zigzagging as in the game. */
    private void pockets(Pixels pixels, Pixels.Font font, int x0, int y0) {
        if (PanelStyle.ownScreens()) {
            boolean dark = PanelStyle.chip(pixels, x0 + 226, y0 + 8, 142, 36, false);
            pixels.text(font, pocketName(pocket), x0 + 230, y0 + 8, 134, 36, Pixels.CENTER, PanelStyle.base(dark, true),
                    PanelStyle.shadow(dark, true));
        } else {
            pixels.outlinedAt(font, pocketName(pocket), x0 + POCKET_NAME_X, y0 + POCKET_NAME_Y, Pixels.CENTER,
                    POCKET_NAME, POCKET_NAME_OUTLINE);
        }
        Bitmap icons = image(BAG, "icon_pocket");
        int total = Math.min(POCKET_ICON_X.length, pockets.isEmpty() ? 8 : pockets.size());
        for (int i = 0; i < total; i++) {
            int number = i + 1;
            int x = x0 + POCKET_ICON_X[i], y = y0 + (number % 2 == 1 ? 26 : 0);
            pocketBoxes.add(new int[]{x, y, POCKET_ICON, POCKET_ICON});
            if (icons == null) continue;
            int row = number == pocket ? 1 : 0;
            if (icons.getWidth() >= (i + 1) * POCKET_ICON && icons.getHeight() >= (row + 1) * POCKET_ICON)
                pixels.image(icons, i * POCKET_ICON, row * POCKET_ICON, POCKET_ICON, POCKET_ICON, x, y);
        }
    }

    private void list(Pixels pixels, Pixels.Font font, int x0, int y0) {
        pixels.canvas().save();
        boolean own = PanelStyle.ownScreens();
        if (own) pixels.canvas().clipRect(x0 + OWN_LIST_X + 4, y0 + OWN_LIST_Y + 4, x0 + OWN_LIST_X + OWN_LIST_WIDTH - 4,
                y0 + OWN_LIST_Y + OWN_LIST_HEIGHT - 4);
        else pixels.canvas().clipRect(x0 + CURSOR_X, y0 + LIST_TOP, x0 + CURSOR_X + CURSOR_WIDTH, y0 + LIST_BOTTOM);
        Bitmap cursor = image(BAG, "cursor");
        Bitmap register = image(BAG, "icon_register");
        for (int row = 0; row <= ROWS && top + row < rows(); row++) {
            int index = top + row;
            int rowY = y0 + ROW_TOP + row * ROW;
            boolean chosen = index == selected;
            rowBoxes.add(new int[]{x0 + LIST_LEFT, rowY + 20, LIST_RIGHT - LIST_LEFT, ROW, index});
            int base = chosen ? CHOSEN_BASE : ROW_BASE, shadow = chosen ? CHOSEN_SHADOW : ROW_SHADOW;
            if (own) {
                if (chosen) PanelStyle.selection(pixels, x0 + LIST_LEFT - 2, rowY + 21, QUANTITY_RIGHT + 6 - LIST_LEFT, 30);
                boolean dark = chosen ? PanelStyle.selectionDark() : listDark;
                base = PanelStyle.base(dark, true);
                shadow = PanelStyle.shadow(dark, true);
            } else if (chosen) {
                if (cursor != null) pixels.image(cursor, x0 + CURSOR_X, rowY);
                else pixels.rect(x0 + LIST_LEFT + 4, rowY + 20, LIST_RIGHT - LIST_LEFT - 8, 32, ROW_BASE);
            }
            if (index >= items.size()) {
                pixels.textAt(font, CLOSE, x0 + NAME_X, rowY + NAME_DY, Pixels.LEFT, base, shadow);
                continue;
            }
            ExplorationState.Item item = items.get(index);
            int nameRight = QUANTITY_RIGHT;
            if (item.register > 0 && register != null && register.getHeight() >= 2 * REGISTER_HEIGHT) {
                pixels.image(register, 0, item.register == 2 ? 0 : REGISTER_HEIGHT,
                        Math.min(REGISTER_WIDTH, register.getWidth()), REGISTER_HEIGHT,
                        x0 + REGISTER_X, rowY + REGISTER_DY);
                nameRight = REGISTER_X - 4;
            } else if (item.showQuantity) {
                String quantity = String.format(Locale.ROOT, "x%3d", item.quantity);
                pixels.textAt(font, quantity, x0 + QUANTITY_RIGHT, rowY + NAME_DY - 2, Pixels.RIGHT, base, shadow);
                nameRight = QUANTITY_RIGHT - pixels.measure(font, quantity) - 8;
            }
            pixels.textAt(font, cut(pixels, font, item.name, nameRight - NAME_X), x0 + NAME_X, rowY + NAME_DY,
                    Pixels.LEFT, base, shadow);
        }
        pixels.canvas().restore();
    }

    private static String cut(Pixels pixels, Pixels.Font font, String value, int width) {
        if (pixels.measure(font, value) <= width) return value;
        String text = value;
        while (text.length() > 1 && pixels.measure(font, text + "…") > width) text = text.substring(0, text.length() - 1);
        return text + "…";
    }

    /**
     * The slider: its box as long as the share of the pocket in view (at
     * least 38 pixels), placed by the first row shown, over the whole pocket
     * and not only this page.
     */
    private void slider(Pixels pixels, int x0, int y0) {
        int total = Math.max(count, items.size()) + 1;
        if (total <= ROWS) return;
        // Añil: box = 174 * 6 / rows, plus min((174 - box) / 2, 29), at least 38.
        int first = page * ExplorationState.Bag.PAGE_SIZE + top;
        int box = SLIDER_HEIGHT * ROWS / total;
        box += Math.min((SLIDER_HEIGHT - box) / 2, SLIDER_HEIGHT / 6);
        box = Math.max(box, SLIDER_MIN);
        int y = y0 + SLIDER_TOP + (SLIDER_HEIGHT - box) * Math.min(first, total - ROWS) / (total - ROWS);
        Bitmap slider = image(BAG, "icon_slider");
        if (PanelStyle.ownScreens()) {
            int x = x0 + OWN_LIST_X + OWN_LIST_WIDTH + 4;
            pixels.roundRect(x, y0 + SLIDER_TOP, 8, SLIDER_HEIGHT, 4, (PanelStyle.surfaceBorder() & 0xffffff) | 0x80000000);
            pixels.roundRect(x, y, 8, box, 4, PanelStyle.cursorColor());
        } else if (slider != null && slider.getWidth() >= 72 && slider.getHeight() >= 38) {
            int x = x0 + SLIDER_X;
            pixels.image(slider, 36, 0, 36, 4, x, y);
            for (int i = 0; i * 16 < box - 4 - 18; i++)
                pixels.image(slider, 36, 4, 36, Math.min(box - 4 - 18 - i * 16, 16), x, y + 4 + i * 16);
            pixels.image(slider, 36, 20, 36, 18, x, y + box - 18);
        } else {
            // The thumb sits 14 pixels into its 36-pixel part of icon_slider (x 498 to 505).
            pixels.rect(x0 + SLIDER_X + 14, y, 8, box, SLIDER_BORDER);
            pixels.rect(x0 + SLIDER_X + 15, y + 1, 6, box - 2, SLIDER_FILL);
        }
    }

    /** The chosen item's picture in its slot and its description beside it. */
    private void foot(Pixels pixels, Pixels.Font font, int x0, int y0) {
        if (rows() == 0) return;
        ExplorationState.Item item = selected < items.size() ? items.get(selected) : null;
        // The close row shows the Bag's "back" picture, as ItemIconSprite does for no item.
        Bitmap icon = image(GameFiles.ITEMS, item == null ? "back" : item.id);
        if (icon != null) pixels.image(icon, x0 + ICON_X - icon.getWidth() / 2, y0 + ICON_Y - icon.getHeight() / 2);
        String text = item == null ? "Cerrar Mochila."
                : commands ? "¿Qué quieres hacer con " + item.name + "?" : item.description;
        List<String> lines = pixels.wrap(font, text, TEXT_WIDTH, TEXT_LINES);
        boolean own = PanelStyle.ownScreens();
        int base = own ? PanelStyle.base(footDark, true) : TEXT, shadow = own ? PanelStyle.shadow(footDark, true) : TEXT_SHADOW;
        int textY = own ? TEXT_Y + 4 : TEXT_Y;
        for (int i = 0; i < lines.size(); i++)
            pixels.text(font, lines.get(i), x0 + TEXT_X, y0 + textY + i * ROW, TEXT_WIDTH, ROW, Pixels.LEFT,
                    base, shadow);
    }

    /** "Usar / Cancelar", in the player's menu frame at the bottom right, as the game's Bag asks. */
    private void commands(Pixels pixels, Pixels.Font font, int x0, int y0) {
        String[] labels = {"Usar", "Cancelar"};
        int boxWidth = 168, boxHeight = 32 + labels.length * ROW;
        int x = x0 + LIST_RIGHT - boxWidth, y = y0 + FOOT_TOP - 2 - boxHeight;
        boolean dark = PanelStyle.window(pixels, art, x, y, boxWidth, boxHeight);
        Bitmap arrow = image(GameFiles.UI, "sel_arrow");
        int textX = x + 16 + (arrow != null ? arrow.getWidth() + 2 : 18);
        for (int i = 0; i < labels.length; i++) {
            int rowY = y + 16 + i * ROW;
            commandBoxes.add(new int[]{x, rowY, boxWidth, ROW});
            if (i == command) {
                if (arrow != null) pixels.image(arrow, x + 16, rowY + (ROW - arrow.getHeight()) / 2);
                else pixels.text(font, "▶", x + 14, rowY, 18, ROW, Pixels.LEFT,
                        PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
            }
            pixels.text(font, labels[i], textX, rowY, x + boxWidth - 12 - textX, ROW, Pixels.LEFT,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        }
    }

    /** One party member's panel, as the Bag's party lane draws it. */
    private void slot(Pixels pixels, Pixels.Font small, int index, int x, int y) {
        boolean own = PanelStyle.ownScreens();
        if (index >= party.size()) {
            if (own) PanelStyle.emptyCard(pixels, x + 2, y + 2, SLOT_WIDTH - 6, SLOT_HEIGHT - 8);
            else pixels.image(image(BAG, "ptpanel_blank"), x, y);
            return;
        }
        TeamSnapshot.Member member = party.get(index);
        boolean fainted = !member.egg && member.hp <= 0;
        if (own) {
            ownSlot(pixels, small, member, fainted, x, y);
            return;
        }
        String shape = index == 0 ? "ptpanel_round_" : "ptpanel_rect_";
        Bitmap panel = image(BAG, shape + (fainted ? "faint" : "desel"));
        if (panel == null) panel = image(BAG, shape + "desel");
        if (panel != null) pixels.image(panel, x, y);
        else {
            pixels.rect(x + 2, y + 2, SLOT_WIDTH - 4, SLOT_HEIGHT - 4, PanelStyle.surface());
            pixels.outline(x + 2, y + 2, SLOT_WIDTH - 4, SLOT_HEIGHT - 4, PanelStyle.surfaceBorder());
        }
        String[] where = GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet != null) {
            int size = sheet.getHeight();
            pixels.image(sheet, 0, 0, Math.min(size, sheet.getWidth()), size, x + 32 - size / 2, y + 36 - size / 2);
        }
        if (member.itemId != null) pixels.image(image(TeamPage.PARTY, "icon_item"), x + 76, y + 40);
        if (member.egg) return;
        Bitmap level = image(BAG, "overlay_lv");
        if (level != null) pixels.image(level, x + 34, y + 10);
        pixels.outlinedAt(small, Integer.toString(member.level), x + 58, y + 8, Pixels.LEFT, HP_TEXT, HP_OUTLINE);
        if (member.gender == 0) pixels.outlinedAt(small, "♂", x + 92, y + 8, Pixels.LEFT, MALE, GENDER_OUTLINE);
        else if (member.gender == 1) pixels.outlinedAt(small, "♀", x + 92, y + 8, Pixels.LEFT, FEMALE, GENDER_OUTLINE);
        pixels.image(image(BAG, "overlay_hp_back"), x + 6, y + 60);
        if (member.hp > 0 && member.maxHp > 0) {
            Bitmap bar = image(BAG, "overlay_hp");
            int width = Math.max(1, member.hp * HP_WIDTH / member.maxHp);
            width = Math.max(2, width / 2 * 2);
            int zone = member.hp <= member.maxHp / 4 ? 2 : member.hp <= member.maxHp / 2 ? 1 : 0;
            if (bar != null) {
                int band = bar.getHeight() / 3;
                pixels.image(bar, 0, zone * band, Math.min(width, bar.getWidth()), band, x + 8, y + 62);
            }
        }
        pixels.outlinedAt(small, String.format(Locale.ROOT, "% 3d /% 3d", member.hp, member.maxHp), x + 52, y + 76,
                Pixels.CENTER, HP_TEXT, HP_OUTLINE);
        Bitmap statuses = member.statusIcon >= 0 ? image(GameFiles.UI, "statuses") : null;
        if (statuses != null && statuses.getHeight() >= (member.statusIcon + 1) * STATUS_HEIGHT)
            pixels.image(statuses, 0, member.statusIcon * STATUS_HEIGHT, Math.min(STATUS_WIDTH, statuses.getWidth()),
                    STATUS_HEIGHT, x + 48, y + 26);
        if (member.shiny) pixels.image(image(BAG, "shiny"), x + 84, y + 44);
    }

    /** A party member's card in the theme's own look, its parts where the game's panel has them. */
    private void ownSlot(Pixels pixels, Pixels.Font small, TeamSnapshot.Member member, boolean fainted, int x, int y) {
        boolean dark = PanelStyle.card(pixels, x + 2, y + 2, SLOT_WIDTH - 6, SLOT_HEIGHT - 8, false,
                fainted ? PanelStyle.FAINTED : -1);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        String[] where = GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet != null) {
            int size = sheet.getHeight();
            pixels.image(sheet, 0, 0, Math.min(size, sheet.getWidth()), size, x + 32 - size / 2, y + 36 - size / 2);
        }
        if (member.itemId != null) pixels.image(image(TeamPage.PARTY, "icon_item"), x + 76, y + 40);
        if (member.egg) return;
        pixels.textAt(small, "Nv." + member.level, x + 50, y + 8, Pixels.LEFT, base, shadow);
        if (member.gender == 0) pixels.textAt(small, "♂", x + 92, y + 30, Pixels.LEFT, MALE, 0);
        else if (member.gender == 1) pixels.textAt(small, "♀", x + 92, y + 30, Pixels.LEFT, FEMALE, 0);
        PanelStyle.hpBar(pixels, x + 10, y + 64, HP_WIDTH - 6, 6, member.hp, member.maxHp);
        pixels.textAt(small, member.hp + "/" + member.maxHp, x + 54, y + 74, Pixels.CENTER, base, shadow);
        Bitmap statuses = member.statusIcon >= 0 ? image(GameFiles.UI, "statuses") : null;
        if (statuses != null && statuses.getHeight() >= (member.statusIcon + 1) * STATUS_HEIGHT)
            pixels.image(statuses, 0, member.statusIcon * STATUS_HEIGHT, Math.min(STATUS_WIDTH, statuses.getWidth()),
                    STATUS_HEIGHT, x + 56, y + 34);
        if (member.shiny) pixels.image(image(BAG, "shiny"), x + 84, y + 44);
    }

    /** Below the game's screen: what the keys do here. */
    private void info(Pixels pixels, Pixels.Font small, int width, int height, int y0) {
        int infoY = y0 + SCREEN_HEIGHT + GAP;
        int infoHeight = height - infoY - GAP;
        if (infoHeight < 30) return;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, infoY, width - 2 * MARGIN, infoHeight);
        String hint = commands ? "A: elegir · B: volver" : "A: usar · ◀ ▶: bolsillo · X: Bolsa del juego";
        pixels.text(small, hint, MARGIN + 14, infoY, width - 2 * MARGIN - 28, Math.min(infoHeight, 40), Pixels.CENTER,
                PanelStyle.base(dark, false), PanelStyle.shadow(dark, false));
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }
}
