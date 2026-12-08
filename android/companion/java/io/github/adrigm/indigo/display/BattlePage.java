// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Combate: the choice the battle is waiting for, drawn with the game's own
 * battle buttons. The command menu shows the game's four command buttons and
 * the fight menu its move buttons, coloured by type, each composed at the
 * game's size exactly as Essentials 21 draws it and shown twice as large, as
 * a touch screen's buttons. Other choices (targets, party, bag, questions)
 * are listed in the player's menu frame.
 */
final class BattlePage extends PixelView {
    interface Actions {
        void requestBattleChoice(String token);
        void requestBattleCancel();
    }

    static final String BATTLE = GameFiles.UI + "/Battle";
    /** CommandMenu::MODES: the button picture row for each command, per menu mode. */
    private static final int[][] COMMAND_ROWS = {
            {0, 2, 1, 3}, {0, 2, 1, 9}, {0, 2, 1, 4}, {5, 7, 6, 3}, {0, 8, 1, 3}};
    private static final int BUTTON_HEIGHT = 46, COMMAND_WIDTH = 130, MOVE_WIDTH = 192, TYPE_HEIGHT = 28;
    private static final int TOP = 2, MARGIN = 6, GAP = 6, HEADER = 56, ROW = 40, CANCEL = 30;
    /** The fourth-generation command layout: space above the row of small buttons, and how much lower the centre one sits. */
    private static final int ROW_GAP = 16, RUN_DROP = 10;
    // Añil's battle text colours.
    private static final int TEXT = Color.rgb(255, 255, 255), TEXT_SHADOW = Color.rgb(75, 75, 75);
    // FightMenu::PP_COLORS: none left, a quarter or less, half or less.
    private static final int[] PP_BASE = {Color.rgb(248, 72, 72), Color.rgb(248, 136, 32), Color.rgb(248, 192, 0)};
    private static final int[] PP_SHADOW = {Color.rgb(136, 48, 48), Color.rgb(144, 72, 24), Color.rgb(144, 104, 0)};

    private final Actions actions;
    private final HashSet<Integer> held = new HashSet<>();
    private final List<int[]> boxes = new ArrayList<>();
    private int[] cancelBox;
    private MenuSounds sounds;
    private BattleState state;
    private boolean connected = true;
    private boolean focused;
    private boolean pending;
    private int selected;
    /** Columns the current choices are laid out in, for the d-pad. */
    private int columns = 1;
    private Bitmap button;
    private Canvas buttonCanvas;

    BattlePage(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setContentDescription("Combate");
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void render(BattleState next, boolean connected) {
        String oldDecision = state == null ? null : state.decisionId;
        String oldBattle = state == null ? null : state.battleId;
        String oldToken = state != null && selected >= 0 && selected < state.options.size()
                ? state.options.get(selected).token : null;
        state = next;
        this.connected = connected;
        if (next != null && connected && next.decisionId != null && !next.options.isEmpty()) {
            int nativeCursor = cursorIndex(next.cursorToken);
            boolean newDecision = !Objects.equals(oldBattle, next.battleId) || !Objects.equals(oldDecision, next.decisionId);
            if (!focused && nativeCursor >= 0) selected = nativeCursor;
            else if (newDecision)
                selected = nativeCursor >= 0 && next.options.get(nativeCursor).enabled ? nativeCursor : firstEnabled();
            else if (oldToken != null) {
                for (int i = 0; i < next.options.size(); i++) if (oldToken.equals(next.options.get(i).token)) selected = i;
            }
            if (selected < 0 || selected >= next.options.size() || (focused && !next.options.get(selected).enabled))
                selected = firstEnabled();
        }
        describe();
        redraw();
    }

    void setPanelFocus(boolean value) {
        focused = value;
        int nativeCursor = state == null ? -1 : cursorIndex(state.cursorToken);
        if (!value && nativeCursor >= 0) selected = nativeCursor;
        else if (value && state != null && (selected < 0 || selected >= state.options.size()
                || !state.options.get(selected).enabled))
            selected = nativeCursor >= 0 && state.options.get(nativeCursor).enabled ? nativeCursor : firstEnabled();
        redraw();
    }

    /** Pending is owned by the core only after it accepts a command. */
    void setActionPending(boolean value) {
        pending = value;
        redraw();
    }

    boolean handleBattleCancel() {
        if (!connected || state == null || state.decisionId == null || !state.canCancel || actions == null) return false;
        if (!pending) {
            if (sounds != null) sounds.play(MenuSounds.CANCEL);
            actions.requestBattleCancel();
        }
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event == null) return false;
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) return held.remove(key);
        if (!focused || event.getAction() != KeyEvent.ACTION_DOWN || !handledKey(key)) return false;
        held.add(key);
        if (key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getRepeatCount() == 0) return handleBattleCancel();
            return true;
        }
        if (pending || state == null || state.decisionId == null) return true;
        if (acceptKey(key)) {
            if (event.getRepeatCount() == 0 && selected >= 0 && selected < state.options.size())
                choose(state.options.get(selected).token, state.decisionId, state.battleId);
            return true;
        }
        if (commandLayout()) {
            int next = commandStep(key);
            if (next >= 0 && next != selected) {
                selected = next;
                if (sounds != null) sounds.play(MenuSounds.CURSOR);
                describe();
                redraw();
            }
            return true;
        }
        int step = key == KeyEvent.KEYCODE_DPAD_UP ? -columns : key == KeyEvent.KEYCODE_DPAD_DOWN ? columns
                : key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        if (columns == 1 && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT)) return true;
        for (int candidate = selected + step; candidate >= 0 && candidate < state.options.size(); candidate += step) {
            if (state.options.get(candidate).enabled) {
                selected = candidate;
                if (sounds != null) sounds.play(MenuSounds.CURSOR);
                describe();
                redraw();
                break;
            }
        }
        return true;
    }

    private void choose(String token, String decisionId, String battleId) {
        if (!connected || pending || actions == null || state == null || !Objects.equals(decisionId, state.decisionId)
                || !Objects.equals(battleId, state.battleId))
            return;
        BattleState.Option option = state.option(token);
        if (option == null || !option.enabled) {
            if (sounds != null) sounds.play(MenuSounds.BUZZER);
            return;
        }
        if (sounds != null) sounds.play(MenuSounds.DECISION);
        actions.requestBattleChoice(token);
    }

    @Override protected boolean tap(int x, int y) {
        if (cancelBox != null && inside(cancelBox, x, y)) return handleBattleCancel();
        if (state == null || state.decisionId == null) return false;
        for (int i = 0; i < boxes.size() && i < state.options.size(); i++) {
            int[] box = boxes.get(i);
            if (box == null || !inside(box, x, y)) continue;
            selected = i;
            redraw();
            choose(state.options.get(i).token, state.decisionId, state.battleId);
            return true;
        }
        return false;
    }

    private static boolean inside(int[] box, int x, int y) {
        return x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3];
    }

    private void describe() {
        BattleState.Option option = state != null && selected >= 0 && selected < state.options.size()
                ? state.options.get(selected) : null;
        setContentDescription("Combate" + (option == null ? "" : ". " + option.label));
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        boxes.clear();
        cancelBox = null;
        Pixels.Font font = PanelStyle.font(art);
        boolean offered = connected && state != null && state.decisionId != null && !state.options.isEmpty();

        boolean dark = PanelStyle.window(pixels, art, MARGIN, TOP, width - 2 * MARGIN, HEADER);
        pixels.text(font, header(), MARGIN + 14, TOP, width - 2 * MARGIN - 28, HEADER, offered ? Pixels.LEFT : Pixels.CENTER,
                PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        if (!offered) {
            columns = 1;
            return;
        }
        int top = TOP + HEADER + GAP;
        int bottom = height - (state.canCancel ? CANCEL + GAP : 0) - GAP;
        boolean drawn = false;
        if ("command".equals(state.phase)) drawn = commands(pixels, top, width, bottom);
        else if ("fight".equals(state.phase)) drawn = moves(pixels, font, top, width, bottom);
        if (!drawn) list(pixels, font, top, width, bottom);
        if (state.canCancel) cancel(pixels, width, height);
    }

    private String header() {
        if (!connected) return "En pausa";
        if (state == null) return "…";
        String prompt = state.prompt == null ? "" : state.prompt.replace('\n', ' ').trim();
        if (!prompt.isEmpty()) return prompt;
        switch (state.phase) {
            case "fight": return "Elige un movimiento.";
            case "target": return "Elige un objetivo.";
            case "switch": return "Elige un Pokémon.";
            case "item": return "Elige un objeto.";
            case "command": return state.actorName == null ? "¿Qué vas a hacer?" : "¿Qué debería hacer " + state.actorName + "?";
            default: return "…";
        }
    }

    /**
     * The game's command buttons laid out as in the fourth generation: the
     * first command (Luchar) large across the middle, and the other three in
     * a row beneath it, the bag on the left, running away in the centre a
     * little lower, and the party on the right. The buttons are Añil's own,
     * scaled by whole factors so their lettering stays sharp.
     */
    private boolean commands(Pixels pixels, int top, int width, int bottom) {
        if (!commandLayout()) return false;
        Bitmap sheet = image(BATTLE, "cursor_command");
        int count = state.options.size();
        int[] rows = commandRows();
        int room = bottom - top;
        int big = 3;
        while (big > 1 && (COMMAND_WIDTH * big > width - 2 * MARGIN
                || BUTTON_HEIGHT * big + ROW_GAP + BUTTON_HEIGHT + RUN_DROP > room)) big--;
        int bigWidth = COMMAND_WIDTH * big, bigHeight = BUTTON_HEIGHT * big;
        int used = bigHeight + (count > 1 ? ROW_GAP + BUTTON_HEIGHT + RUN_DROP : 0);
        int y0 = top + Math.max(0, (room - used) / 2);
        int bigLeft = (width - bigWidth) / 2;
        // The row beneath spans the big button and a little more, evenly spaced.
        int rowLeft = Math.max(MARGIN, bigLeft - 40);
        int rowRight = Math.min(width - MARGIN, bigLeft + bigWidth + 40);
        int rowY = y0 + bigHeight + ROW_GAP;
        int[][] places = new int[4][];
        places[0] = new int[]{bigLeft, y0, big};
        places[1] = new int[]{rowLeft, rowY, 1};
        places[2] = new int[]{rowRight - COMMAND_WIDTH, rowY, 1};
        places[3] = new int[]{(rowLeft + rowRight - COMMAND_WIDTH) / 2, rowY + RUN_DROP, 1};
        columns = 1;
        for (int i = 0; i < count; i++) {
            BattleState.Option option = state.options.get(i);
            int x = places[i][0], y = places[i][1], scale = places[i][2];
            int w = COMMAND_WIDTH * scale, h = BUTTON_HEIGHT * scale;
            boxes.add(new int[]{x, y, w, h});
            pixels.alpha(option.enabled && !pending ? 255 : 128);
            pixels.imageScaled(sheet, i == selected ? COMMAND_WIDTH : 0, rows[i] * BUTTON_HEIGHT, COMMAND_WIDTH,
                    BUTTON_HEIGHT, x, y, scale);
            pixels.alpha(255);
            if (i == selected && focused) PanelStyle.cursor(pixels, x - 2, y - 2, w + 4, h + 4);
        }
        return true;
    }

    /** Whether the commands can be drawn with the game's buttons, in the fourth-generation layout. */
    private boolean commandLayout() {
        if (state == null || !"command".equals(state.phase)) return false;
        int count = state.options.size();
        Bitmap sheet = image(BATTLE, "cursor_command");
        if (sheet == null || count > 4 || count < 1 || sheet.getWidth() < 2 * COMMAND_WIDTH) return false;
        int[] rows = commandRows();
        for (int i = 0; i < count; i++) if (sheet.getHeight() < (rows[i] + 1) * BUTTON_HEIGHT) return false;
        return true;
    }

    private int[] commandRows() {
        return COMMAND_ROWS[state.mode >= 0 && state.mode < COMMAND_ROWS.length ? state.mode : 0];
    }

    /**
     * Where the d-pad goes among the fourth-generation command buttons: down
     * from Luchar to the centre button, left and right from it to the bag and
     * the party, along the row beneath, and up back to Luchar.
     */
    private int commandStep(int key) {
        int count = state.options.size();
        int[] row = {1, 3, 2};
        int position = -1;
        for (int i = 0; i < row.length; i++) if (row[i] == selected) position = i;
        int next = -1;
        if (selected == 0) {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) next = count > 3 ? 3 : count > 1 ? 1 : -1;
            else if (key == KeyEvent.KEYCODE_DPAD_LEFT) next = 1;
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) next = 2;
        } else if (position >= 0) {
            if (key == KeyEvent.KEYCODE_DPAD_UP) next = 0;
            else if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                int step = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
                for (int i = position + step; i >= 0 && i < row.length; i += step)
                    if (row[i] < count && state.options.get(row[i]).enabled) { next = row[i]; break; }
            }
        }
        return next >= 0 && next < count && state.options.get(next).enabled ? next : -1;
    }

    /**
     * The fight menu: the game's move buttons, coloured by type with the move's
     * name as FightMenu writes it, in a column twice the game's size; beside
     * them the chosen move's type and PP, and any extra choices (Mega
     * Evolution, shifting) below that.
     */
    private boolean moves(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        Bitmap sheet = image(BATTLE, "cursor_fight");
        if (sheet == null || sheet.getWidth() < 2 * MOVE_WIDTH) return false;
        List<Integer> moveIndexes = new ArrayList<>();
        List<Integer> extras = new ArrayList<>();
        for (int i = 0; i < state.options.size(); i++) {
            BattleState.Option option = state.options.get(i);
            boolean move = option.typeIcon >= 0 && option.pp >= 0
                    && sheet.getHeight() >= (option.typeIcon + 1) * BUTTON_HEIGHT;
            (move ? moveIndexes : extras).add(i);
            boxes.add(null);
        }
        if (moveIndexes.isEmpty() || moveIndexes.size() > 4) {
            boxes.clear();
            return false;
        }
        int rows = moveIndexes.size();
        int scale = 2;
        if (rows * BUTTON_HEIGHT * 2 + (rows - 1) * GAP > bottom - top || MOVE_WIDTH * 2 + 160 > width - 2 * MARGIN) scale = 1;
        int buttonWidth = MOVE_WIDTH * scale, buttonHeight = BUTTON_HEIGHT * scale;
        int left = MARGIN;
        Pixels.Font narrow = PanelStyle.narrowFont(art);
        columns = 1;
        for (int row = 0; row < rows; row++) {
            int index = moveIndexes.get(row);
            BattleState.Option option = state.options.get(index);
            int y = top + row * (buttonHeight + GAP);
            boxes.set(index, new int[]{left, y, buttonWidth, buttonHeight});
            Pixels face = buttonFace();
            int sourceY = option.typeIcon * BUTTON_HEIGHT;
            int column = index == selected ? MOVE_WIDTH : 0;
            face.image(sheet, column, sourceY, MOVE_WIDTH, BUTTON_HEIGHT, 0, 0);
            // GET_MOVE_TEXT_COLOR_FROM_MOVE_BUTTON: the name takes the button's own colour.
            // Añil's chosen button is the same light grey for every type, where most of
            // those colours fade, so there the name takes the menu's text unless it reads well.
            int base = sheet.getPixel(10, sourceY + 34) | 0xff000000;
            int behind = sheet.getPixel(column + MOVE_WIDTH / 2, sourceY + 23) | 0xff000000;
            int shadow = TEXT_SHADOW;
            if (index == selected && contrast(base, behind) < 4.5) {
                boolean light = luminance(behind) > 0.4;
                base = light ? PanelStyle.DARK_BASE : TEXT;
                shadow = light ? PanelStyle.DARK_SHADOW : TEXT_SHADOW;
            }
            face.textAt(narrow, option.label, MOVE_WIDTH / 2, 14, Pixels.CENTER, base, shadow);
            pixels.alpha(option.enabled && !pending ? 255 : 128);
            pixels.imageScaled(button, 0, 0, MOVE_WIDTH, BUTTON_HEIGHT, left, y, scale);
            pixels.alpha(255);
            if (index == selected && focused) PanelStyle.cursor(pixels, left - 2, y - 2, buttonWidth + 4, buttonHeight + 4);
        }

        // The chosen move's type and PP, as the fight menu shows them on its right.
        int infoLeft = left + buttonWidth + GAP;
        int infoWidth = width - MARGIN - infoLeft;
        BattleState.Option chosen = selected >= 0 && selected < state.options.size() ? state.options.get(selected) : null;
        int infoHeight = Math.min(bottom - top, 2 * buttonHeight + GAP);
        if (!extras.isEmpty()) infoHeight = Math.min(infoHeight, bottom - top - extras.size() * (ROW + GAP));
        boolean dark = PanelStyle.window(pixels, art, infoLeft, top, infoWidth, infoHeight);
        if (chosen != null && chosen.typeIcon >= 0 && chosen.pp >= 0) {
            Bitmap types = image(GameFiles.UI, "types");
            int typeScale = infoWidth >= 2 * 64 + 24 ? 2 : 1;
            int typeY = top + 14;
            if (types != null && types.getHeight() >= (chosen.typeIcon + 1) * TYPE_HEIGHT) {
                pixels.imageScaled(types, 0, chosen.typeIcon * TYPE_HEIGHT, Math.min(64, types.getWidth()), TYPE_HEIGHT,
                        infoLeft + (infoWidth - 64 * typeScale) / 2, typeY, typeScale);
            }
            int ppTop = typeY + TYPE_HEIGHT * typeScale + 10;
            if (chosen.maxPp > 0) {
                int level = (int) Math.min(3, Math.ceil(4.0 * chosen.pp / chosen.maxPp));
                int ppBase = level >= 3 ? PanelStyle.base(dark, true) : PP_BASE[level];
                int ppShadow = level >= 3 ? PanelStyle.shadow(dark, true) : PP_SHADOW[level];
                pixels.text(font, "PP: " + chosen.pp + "/" + chosen.maxPp, infoLeft + 6, ppTop, infoWidth - 12, 30,
                        Pixels.CENTER, ppBase, ppShadow);
            }
        }
        int extraY = top + infoHeight + GAP;
        for (int index : extras) {
            cell(pixels, font, state.options.get(index), index, infoLeft, extraY, infoWidth, ROW);
            extraY += ROW + GAP;
        }
        return true;
    }

    /** WCAG contrast ratio between two opaque colours. */
    private static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(Color.red(color)) + 0.7152 * linear(Color.green(color))
                + 0.0722 * linear(Color.blue(color));
    }

    private static double linear(int channel) {
        double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** A small canvas the size of one game button, reused for each. */
    private Pixels buttonFace() {
        if (button == null) {
            button = Bitmap.createBitmap(MOVE_WIDTH, BUTTON_HEIGHT, Bitmap.Config.ARGB_8888);
            buttonCanvas = new Canvas(button);
        }
        button.eraseColor(0);
        return new Pixels(buttonCanvas);
    }

    /** Any other choice: one row each in the player's menu frame, scrolled to keep the chosen one in view. */
    private void list(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        int count = state.options.size();
        columns = 1;
        int visible = Math.max(1, (bottom - top + GAP) / (ROW + GAP));
        int first = Math.max(0, Math.min(selected - visible / 2, count - visible));
        for (int i = 0; i < count; i++) boxes.add(null);
        for (int i = first; i < count && i < first + visible; i++) {
            int y = top + (i - first) * (ROW + GAP);
            cell(pixels, font, state.options.get(i), i, MARGIN, y, width - 2 * MARGIN, ROW);
        }
        Pixels.Font small = PanelStyle.smallFont(art);
        if (first > 0)
            pixels.text(small, "▲", width - MARGIN - 24, top - GAP - 14, 20, 14, Pixels.CENTER, PanelStyle.LIGHT_BASE, 0);
        if (first + visible < count)
            pixels.text(small, "▼", width - MARGIN - 24, bottom, 20, 14, Pixels.CENTER, PanelStyle.LIGHT_BASE, 0);
    }

    private void cell(Pixels pixels, Pixels.Font font, BattleState.Option option, int index, int x, int y, int width,
            int height) {
        boolean chosen = index == selected && focused;
        boolean enabled = option.enabled && !pending;
        boxes.set(index, new int[]{x, y, width, height});
        boolean dark = PanelStyle.window(pixels, art, x, y, width, height);
        if (chosen) pixels.rect(x + 4, y + 4, width - 8, height - 8, PanelStyle.HIGHLIGHT);
        Pixels.Font small = PanelStyle.smallFont(art);
        int detailWidth = option.detail == null || option.detail.isEmpty() ? 0
                : Math.min(width / 2, pixels.measure(small, option.detail) + 8);
        pixels.text(font, option.label, x + 12, y, width - 24 - detailWidth, height, Pixels.LEFT,
                PanelStyle.base(dark || chosen, enabled), PanelStyle.shadow(dark || chosen, enabled));
        if (detailWidth > 0)
            pixels.text(small, option.detail, x + width - 12 - detailWidth, y, detailWidth, height, Pixels.RIGHT,
                    PanelStyle.base(dark || chosen, enabled), PanelStyle.shadow(dark || chosen, enabled));
        if (chosen) PanelStyle.cursor(pixels, x, y, width, height);
    }

    private void cancel(Pixels pixels, int width, int height) {
        Pixels.Font small = PanelStyle.smallFont(art);
        String label = "B: Volver";
        int boxWidth = pixels.measure(small, label) + 28;
        int x = width - MARGIN - boxWidth, y = height - GAP - CANCEL;
        cancelBox = new int[]{x, y, boxWidth, CANCEL};
        boolean dark = PanelStyle.window(pixels, art, x, y, boxWidth, CANCEL);
        pixels.text(small, label, x + 8, y, boxWidth - 16, CANCEL, Pixels.CENTER,
                PanelStyle.base(dark, !pending), PanelStyle.shadow(dark, !pending));
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }

    private int firstEnabled() {
        if (state != null) for (int i = 0; i < state.options.size(); i++) if (state.options.get(i).enabled) return i;
        return 0;
    }

    private int cursorIndex(String token) {
        if (state != null && token != null)
            for (int i = 0; i < state.options.size(); i++) if (token.equals(state.options.get(i).token)) return i;
        return -1;
    }

    private static boolean acceptKey(int key) {
        return key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
    }

    private static boolean handledKey(int key) {
        return acceptKey(key) || key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK
                || key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }
}
