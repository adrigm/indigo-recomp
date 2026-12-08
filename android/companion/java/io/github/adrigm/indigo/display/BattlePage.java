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
    /** The game's move buttons (cursor_fight) are 46 pixels a type: the type colours come from them. */
    private static final int BUTTON_HEIGHT = 46, TYPE_HEIGHT = 28;
    private static final int TOP = 2, MARGIN = 6, GAP = 6, HEADER = 56, ROW = 40, CANCEL = 40;
    /** The fourth-generation command layout: space above the row of small buttons, and how much lower the centre one sits. */
    private static final int ROW_GAP = 16, RUN_DROP = 10;
    // Añil's battle text colours.
    private static final int TEXT = Color.rgb(255, 255, 255), TEXT_SHADOW = Color.rgb(75, 75, 75);
    /** The fourth generation's colours for the commands: fight, bag, party and run. */
    private static final int[] COMMAND_COLORS = {
            Color.rgb(216, 60, 52), Color.rgb(228, 150, 36), Color.rgb(68, 168, 76), Color.rgb(52, 116, 212)};
    private static final int EXTRA_COLOR = Color.rgb(132, 108, 196), CANCEL_COLOR = Color.rgb(104, 112, 140);
    private static final int CHOSEN_RING = Color.rgb(248, 208, 56);
    /** The lightest a button may be and still carry white text. */
    private static final float MAX_LIGHT = 0.58f;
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
    /** A small canvas for a label drawn twice the font's size, reused. */
    private Bitmap labelFace;
    private Canvas labelCanvas;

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
        if ("command".equals(state.phase)) drawn = commands(pixels, font, top, width, bottom);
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
     * The commands as in the fourth generation: the first (Luchar) as a large
     * button across the middle, and the other three in a row beneath it, the
     * bag on the left, running away in the centre a little lower and the
     * party on the right, each in its own colour.
     */
    private boolean commands(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        if (!commandLayout()) return false;
        int count = state.options.size();
        int room = bottom - top;
        int smallHeight = Math.max(48, Math.min(80, room / 5));
        int bigHeight = Math.min(168, count > 1 ? room - ROW_GAP - smallHeight - RUN_DROP : room);
        if (bigHeight < 60) return false;
        int bigWidth = Math.min(520, width - 2 * MARGIN - 40);
        int rowWidth = Math.min(width - 2 * MARGIN, bigWidth + 60);
        int smallWidth = (rowWidth - 2 * 12) / 3;
        int used = bigHeight + (count > 1 ? ROW_GAP + smallHeight + RUN_DROP : 0);
        int y0 = top + Math.max(0, (room - used) / 2);
        int rowX = (width - rowWidth) / 2, rowY = y0 + bigHeight + ROW_GAP;
        int[][] places = {
                {(width - bigWidth) / 2, y0, bigWidth, bigHeight},
                {rowX, rowY, smallWidth, smallHeight},
                {rowX + rowWidth - smallWidth, rowY, smallWidth, smallHeight},
                {rowX + (rowWidth - smallWidth) / 2, rowY + RUN_DROP, smallWidth, smallHeight}};
        columns = 1;
        for (int i = 0; i < count; i++) {
            BattleState.Option option = state.options.get(i);
            int[] place = places[i];
            boxes.add(place);
            boolean enabled = option.enabled && !pending;
            int color = COMMAND_COLORS[i];
            button(pixels, place[0], place[1], place[2], place[3], i == 0 ? 24 : 16, color, i == selected && focused,
                    enabled);
            label(pixels, font, option.label, place[0], place[1], place[2], place[3], i == 0 ? 2 : 1, color, enabled);
        }
        return true;
    }

    /** Whether the commands are the usual four (or fewer), drawn in the fourth-generation layout. */
    private boolean commandLayout() {
        if (state == null || !"command".equals(state.phase)) return false;
        int count = state.options.size();
        return count >= 1 && count <= 4;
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
     * The fight menu as in the fourth generation: the moves two by two, each
     * a button in its type's colour (read from the game's own move buttons)
     * with its name, its type and its PP; any extra choice (Mega Evolution,
     * shifting) in a row beneath.
     */
    private boolean moves(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        Bitmap sheet = image(BATTLE, "cursor_fight");
        List<Integer> moveIndexes = new ArrayList<>();
        List<Integer> extras = new ArrayList<>();
        for (int i = 0; i < state.options.size(); i++) {
            BattleState.Option option = state.options.get(i);
            (option.typeIcon >= 0 && option.pp >= 0 ? moveIndexes : extras).add(i);
            boxes.add(null);
        }
        if (moveIndexes.isEmpty() || moveIndexes.size() > 4 || moveIndexes.get(moveIndexes.size() - 1) >= 4) {
            boxes.clear();
            return false;
        }
        int gridBottom = bottom - (extras.isEmpty() ? 0 : ROW + GAP);
        int rows = (moveIndexes.size() + 1) / 2;
        int cellWidth = (width - 2 * MARGIN - GAP) / 2;
        int cellHeight = Math.min(112, (gridBottom - top - (rows - 1) * GAP) / rows);
        if (cellHeight < 56) {
            boxes.clear();
            return false;
        }
        int y0 = top + Math.max(0, (gridBottom - top - rows * cellHeight - (rows - 1) * GAP) / 2);
        Pixels.Font small = PanelStyle.smallFont(art);
        Bitmap types = image(GameFiles.UI, "types");
        columns = 2;
        for (int index : moveIndexes) {
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + (index % 2) * (cellWidth + GAP);
            int y = y0 + (index / 2) * (cellHeight + GAP);
            boxes.set(index, new int[]{x, y, cellWidth, cellHeight});
            boolean enabled = option.enabled && !pending;
            int color = typeColor(sheet, option.typeIcon);
            button(pixels, x, y, cellWidth, cellHeight, 16, color, index == selected && focused, enabled);
            label(pixels, font, option.label, x, y + 4, cellWidth, cellHeight / 2, 1, color, enabled);
            int lineY = y + cellHeight - 12 - TYPE_HEIGHT;
            if (types != null && types.getHeight() >= (option.typeIcon + 1) * TYPE_HEIGHT)
                pixels.image(types, 0, option.typeIcon * TYPE_HEIGHT, Math.min(64, types.getWidth()), TYPE_HEIGHT,
                        x + 14, lineY);
            if (option.maxPp > 0) {
                int level = (int) Math.min(3, Math.ceil(4.0 * option.pp / option.maxPp));
                int ppBase = level >= 3 ? TEXT : PP_BASE[level];
                int ppShadow = level >= 3 ? darker(color, 0.45f) : PP_SHADOW[level];
                pixels.text(small, "PP " + option.pp + "/" + option.maxPp, x + 84, lineY, cellWidth - 98, TYPE_HEIGHT,
                        Pixels.RIGHT, ppBase, ppShadow);
            }
        }
        int extraWidth = extras.isEmpty() ? 0 : (width - 2 * MARGIN - (extras.size() - 1) * GAP) / extras.size();
        for (int i = 0; i < extras.size(); i++) {
            int index = extras.get(i);
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + i * (extraWidth + GAP), y = bottom - ROW;
            boxes.set(index, new int[]{x, y, extraWidth, ROW});
            boolean enabled = option.enabled && !pending;
            button(pixels, x, y, extraWidth, ROW, 12, EXTRA_COLOR, index == selected && focused, enabled);
            label(pixels, small, option.label, x, y, extraWidth, ROW, 1, EXTRA_COLOR, enabled);
        }
        return true;
    }

    /**
     * A button in the manner of the fourth generation, drawn here and not
     * taken from any game: a rounded box in its colour, lighter on its top
     * half, with a light rim inside a dark outline; a gold ring round the one
     * the controller is on.
     */
    private static void button(Pixels pixels, int x, int y, int width, int height, int radius, int color,
            boolean chosen, boolean enabled) {
        if (!enabled) color = blend(color, Color.rgb(128, 128, 136), 0.65f);
        if (chosen) pixels.roundRect(x - 4, y - 4, width + 8, height + 8, radius + 4, CHOSEN_RING);
        pixels.roundRect(x, y, width, height, radius, darker(color, 0.5f));
        pixels.roundRect(x + 2, y + 2, width - 4, height - 4, radius - 2, blend(color, Color.WHITE, 0.55f));
        pixels.roundRect(x + 5, y + 5, width - 10, height - 10, radius - 5, color);
        Canvas canvas = pixels.canvas();
        canvas.save();
        canvas.clipRect(x, y, x + width, y + height / 2);
        pixels.roundRect(x + 5, y + 5, width - 10, height - 10, radius - 5, blend(color, Color.WHITE, 0.22f));
        canvas.restore();
        pixels.rect(x + radius, y + 8, width - 2 * radius, 2, blend(color, Color.WHITE, 0.5f));
    }

    /** A button's label, white with a shadow in its colour; at {@code scale} 2 it is enlarged by whole pixels. */
    private void label(Pixels pixels, Pixels.Font font, String text, int x, int y, int width, int height, int scale,
            int color, boolean enabled) {
        int base = enabled ? TEXT : Color.rgb(224, 224, 228);
        int shadow = darker(color, 0.45f);
        if (scale <= 1) {
            pixels.text(font, text, x + 10, y, width - 20, height, Pixels.CENTER, base, shadow);
            return;
        }
        int faceWidth = (width - 20) / scale, faceHeight = Math.min(height / scale, 48);
        if (labelFace == null || labelFace.getWidth() < faceWidth || labelFace.getHeight() < faceHeight) {
            labelFace = Bitmap.createBitmap(Math.max(faceWidth, 1), Math.max(faceHeight, 1), Bitmap.Config.ARGB_8888);
            labelCanvas = new Canvas(labelFace);
        }
        labelFace.eraseColor(0);
        new Pixels(labelCanvas).text(font, text, 0, 0, faceWidth, faceHeight, Pixels.CENTER, base, shadow);
        pixels.imageScaled(labelFace, 0, 0, faceWidth, faceHeight, x + (width - faceWidth * scale) / 2,
                y + (height - faceHeight * scale) / 2, scale);
    }

    /**
     * A move type's colour, as the game's own move button has it (the pixel its
     * text colour comes from), toned down when it is too light for white text
     * (Añil's Normal is a pale grey).
     */
    private static int typeColor(Bitmap sheet, int typeIcon) {
        if (sheet == null || typeIcon < 0 || sheet.getHeight() < (typeIcon + 1) * BUTTON_HEIGHT || sheet.getWidth() <= 10)
            return Color.rgb(150, 150, 110);
        int color = sheet.getPixel(10, typeIcon * BUTTON_HEIGHT + 34) | 0xff000000;
        float light = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
        return light > MAX_LIGHT ? darker(color, 1 - MAX_LIGHT / light) : color;
    }

    private static int blend(int from, int to, float amount) {
        return Color.rgb(Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * amount),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * amount),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount));
    }

    private static int darker(int color, float amount) {
        return blend(color, Color.BLACK, amount);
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
        int boxWidth = pixels.measure(small, label) + 44;
        int x = width - MARGIN - boxWidth, y = height - GAP - CANCEL;
        cancelBox = new int[]{x, y, boxWidth, CANCEL};
        button(pixels, x, y, boxWidth, CANCEL, 12, CANCEL_COLOR, false, !pending);
        label(pixels, small, label, x, y, boxWidth, CANCEL, 1, CANCEL_COLOR, !pending);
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
