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
 * Combate: the choice the battle is waiting for, as a touch screen in the
 * manner of the fourth generation. The command menu is a large Luchar button
 * over a row of three, and the fight menu the moves two by two, coloured by
 * type; the buttons are drawn here, not taken from any game. Other choices
 * (targets, party, bag, questions) are listed in the player's menu frame.
 */
final class BattlePage extends PixelView {
    interface Actions {
        void requestBattleChoice(String token);
        void requestBattleCancel();
    }

    static final String BATTLE = GameFiles.UI + "/Battle";
    /** The game's move buttons (cursor_fight) are 46 pixels a type: the type colours come from them. */
    private static final int BUTTON_HEIGHT = 46, TYPE_HEIGHT = 28;
    private static final int TOP = 2, MARGIN = 6, GAP = 6, HEADER = 56, ROW = 44, CANCEL = 40;
    /** Room between buttons for the selection frame, and how far the frame stands out from its button. */
    private static final int SPACE = 14, FRAME_OUT = 6;
    /** The Bag in battle: an item's button and a pocket's, in one row or two. */
    private static final int ITEM_ROW = 56, POCKET_ROW = 56, POCKET_ROW_SMALL = 44;
    /** The fourth-generation command layout: space above the row of small buttons, and how much lower the centre one sits. */
    private static final int ROW_GAP = 16, RUN_DROP = 10;
    // Añil's battle text colours.
    private static final int TEXT = Color.rgb(255, 255, 255), TEXT_SHADOW = Color.rgb(75, 75, 75);
    /** The fourth generation's colours for the commands: fight, bag, party and run. */
    private static final int[] COMMAND_COLORS = {
            Color.rgb(216, 60, 52), Color.rgb(228, 150, 36), Color.rgb(68, 168, 76), Color.rgb(52, 116, 212)};
    private static final int EXTRA_COLOR = Color.rgb(132, 108, 196), CANCEL_COLOR = Color.rgb(104, 112, 140);
    /** The selection frame: gold, edged in dark so it reads on any colour. */
    private static final int CHOSEN_RING = Color.rgb(248, 208, 56), CHOSEN_EDGE = Color.rgb(48, 40, 24);
    /** The least contrast a button's colour keeps with its white label (WCAG's ratio). */
    private static final double WHITE_CONTRAST = 3.0;
    /** The rings behind the buttons: how far apart, how large and how thick. */
    private static final int PATTERN_STEP = 72, PATTERN_RADIUS = 26, PATTERN_THICKNESS = 4;
    /** The steps of light on a button's upper half, from its top edge down. */
    private static final float[] SHINE = {0.30f, 0.22f, 0.14f, 0.07f};
    // FightMenu::PP_COLORS: none left, a quarter or less, half or less.
    private static final int[] PP_BASE = {Color.rgb(248, 72, 72), Color.rgb(248, 136, 32), Color.rgb(248, 192, 0)};
    private static final int[] PP_SHADOW = {Color.rgb(136, 48, 48), Color.rgb(144, 72, 24), Color.rgb(144, 104, 0)};

    private final Actions actions;
    private final HashSet<Integer> held = new HashSet<>();
    private final List<int[]> boxes = new ArrayList<>();
    private int[] cancelBox;
    private MenuSounds sounds;
    private BattleState state;
    /** The player's party, for the icon of the Pokémon whose turn it is. */
    private List<TeamSnapshot.Member> party = new ArrayList<>();
    private boolean connected = true;
    private boolean focused;
    private boolean pending;
    private int selected;
    /** Columns the current choices are laid out in, for the d-pad. */
    private int columns = 1;
    /** The Bag's items in the order of its grid, how many a page holds and the page shown. */
    private final List<Integer> gridItems = new ArrayList<>();
    private int gridPerPage = 8, gridPage;
    private int[] previousPageBox, nextPageBox;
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

    void render(BattleState next, List<TeamSnapshot.Member> members, boolean connected) {
        party = members == null ? new ArrayList<>() : members;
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
            else if (newDecision) selected = preferredIndex();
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

    /**
     * Where the cursor starts when the panel holds the controller: LUCHAR on
     * the command menu, as on the bottom screen of the 4th-generation games,
     * and the game's own cursor everywhere else.
     */
    private int preferredIndex() {
        if (state == null || state.options.isEmpty()) return 0;
        if (commandLayout() && state.options.get(0).enabled) return 0;
        int nativeCursor = cursorIndex(state.cursorToken);
        return nativeCursor >= 0 && state.options.get(nativeCursor).enabled ? nativeCursor : firstEnabled();
    }

    /** The panel took the controller by itself: start from the preferred choice. */
    void selectPreferred() {
        if (!connected || state == null || state.decisionId == null || state.options.isEmpty()) return;
        selected = preferredIndex();
        describe();
        redraw();
    }

    /** Nothing to choose here: the game is showing text or animating. */
    boolean idle() {
        return !connected || state == null || state.decisionId == null || state.options.isEmpty();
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
        if (bagLayout()) {
            int next = bagStep(key);
            if (next >= 0 && next != selected) {
                selected = next;
                if (sounds != null) sounds.play(MenuSounds.CURSOR);
                describe();
                redraw();
            }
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
        if (previousPageBox != null && inside(previousPageBox, x, y)) return turnPage(-1);
        if (nextPageBox != null && inside(nextPageBox, x, y)) return turnPage(1);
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
        pattern(pixels, width, height);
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
        previousPageBox = nextPageBox = null;
        if ("command".equals(state.phase)) drawn = commands(pixels, font, top, width, bottom);
        else if ("fight".equals(state.phase)) drawn = moves(pixels, font, top, width, bottom);
        else if (bagLayout()) {
            bag(pixels, font, top, width, bottom, height);
            drawn = true;
        }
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
            int color = readable(COMMAND_COLORS[i]);
            button(pixels, place[0], place[1], place[2], place[3], i == 0 ? 24 : 16, color, marked(i), enabled);
            Bitmap icon = i == 0 ? actorIcon() : null;
            if (icon == null) {
                label(pixels, font, option.label, place[0], place[1], place[2], place[3], i == 0 ? 2 : 1, color, enabled);
                continue;
            }
            // Luchar with the icon of the Pokémon whose turn it is, the two centred together.
            int size = icon.getHeight();
            int textWidth = pixels.measure(font, option.label) * 2 + 8;
            int group = Math.min(place[2] - 24, size + 8 + textWidth);
            int left = place[0] + (place[2] - group) / 2;
            pixels.image(icon, 0, 0, size, size, left, place[1] + (place[3] - size) / 2);
            int textLeft = left + size + 8;
            label(pixels, font, option.label, textLeft - 10, place[1], Math.min(textWidth + 20,
                    place[0] + place[2] - textLeft), place[3], 2, color, enabled);
        }
        return true;
    }

    /** The first frame of the icon of the player's Pokémon whose turn it is, or null. */
    private Bitmap actorIcon() {
        int slot = state == null ? -1 : state.actorParty;
        if (slot < 0 || slot >= party.size()) return null;
        String[] where = GameFiles.picture(party.get(slot).iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        return sheet == null || sheet.getHeight() <= 0 || sheet.getWidth() < sheet.getHeight() ? null : sheet;
    }

    /**
     * Rings in a lighter tone of the page behind the buttons, row after row,
     * every other row shifted by half a step, as on the fourth generation's
     * battle screens.
     */
    private static void pattern(Pixels pixels, int width, int height) {
        int color = blend(PanelStyle.BACKGROUND, Color.WHITE, 0.07f);
        for (int row = 0; row * PATTERN_STEP - PATTERN_STEP / 2 < height + PATTERN_RADIUS; row++) {
            int y = row * PATTERN_STEP;
            for (int x = (row % 2) * PATTERN_STEP / 2; x < width + PATTERN_RADIUS; x += PATTERN_STEP)
                pixels.ring(x, y, PATTERN_RADIUS, PATTERN_THICKNESS, color);
        }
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
        int gridTop = top + FRAME_OUT;
        int gridBottom = bottom - (extras.isEmpty() ? 0 : ROW + SPACE);
        int rows = (moveIndexes.size() + 1) / 2;
        int cellWidth = (width - 2 * MARGIN - SPACE) / 2;
        int cellHeight = Math.min(112, (gridBottom - gridTop - (rows - 1) * SPACE) / rows);
        if (cellHeight < 56) {
            boxes.clear();
            return false;
        }
        int y0 = gridTop + Math.max(0, (gridBottom - gridTop - rows * cellHeight - (rows - 1) * SPACE) / 2);
        Pixels.Font small = PanelStyle.smallFont(art);
        Bitmap types = image(GameFiles.UI, "types");
        columns = 2;
        for (int index : moveIndexes) {
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + (index % 2) * (cellWidth + SPACE);
            int y = y0 + (index / 2) * (cellHeight + SPACE);
            boxes.set(index, new int[]{x, y, cellWidth, cellHeight});
            boolean enabled = option.enabled && !pending;
            int color = readable(typeColor(sheet, option.typeIcon));
            button(pixels, x, y, cellWidth, cellHeight, 16, color, marked(index), enabled);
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
        int extraWidth = extras.isEmpty() ? 0 : (width - 2 * MARGIN - (extras.size() - 1) * SPACE) / extras.size();
        for (int i = 0; i < extras.size(); i++) {
            int index = extras.get(i);
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + i * (extraWidth + SPACE), y = bottom - ROW;
            boxes.set(index, new int[]{x, y, extraWidth, ROW});
            boolean enabled = option.enabled && !pending;
            button(pixels, x, y, extraWidth, ROW, 12, EXTRA_COLOR, marked(index), enabled);
            label(pixels, small, option.label, x, y, extraWidth, ROW, 1, EXTRA_COLOR, enabled);
        }
        return true;
    }

    /**
     * A button in the manner of the fourth generation, drawn here and not
     * taken from any game: a rounded box in its colour, its upper half
     * lighter in steps towards the top, with a light rim inside a dark
     * outline; the selection frame round the one the cursor is on.
     */
    private static void button(Pixels pixels, int x, int y, int width, int height, int radius, int color,
            boolean chosen, boolean enabled) {
        if (!enabled) color = blend(color, Color.rgb(128, 128, 136), 0.65f);
        if (chosen) frame(pixels, x - FRAME_OUT, y - FRAME_OUT, width + 2 * FRAME_OUT, height + 2 * FRAME_OUT,
                radius + FRAME_OUT);
        pixels.roundRect(x, y, width, height, radius, darker(color, 0.5f));
        pixels.roundRect(x + 2, y + 2, width - 4, height - 4, radius - 2, blend(color, Color.WHITE, 0.55f));
        pixels.roundRect(x + 5, y + 5, width - 10, height - 10, radius - 5, color);
        Canvas canvas = pixels.canvas();
        int band = Math.max(2, (height - 10) / 2 / SHINE.length);
        for (int i = 0; i < SHINE.length; i++) {
            canvas.save();
            canvas.clipRect(x, i == 0 ? y : y + 5 + i * band, x + width, y + 5 + (i + 1) * band);
            pixels.roundRect(x + 5, y + 5, width - 10, height - 10, radius - 5, blend(color, Color.WHITE, SHINE[i]));
            canvas.restore();
        }
        pixels.rect(x + radius, y + 8, width - 2 * radius, 2, blend(color, Color.WHITE, 0.55f));
    }

    /** The selection frame: a gold band with a dark edge on both sides, five pixels in all, inside the box. */
    private static void frame(Pixels pixels, int x, int y, int width, int height, int radius) {
        pixels.roundOutline(x, y, width, height, radius, 5, CHOSEN_EDGE);
        pixels.roundOutline(x + 1, y + 1, width - 2, height - 2, radius - 1, 3, CHOSEN_RING);
    }

    /**
     * Whether the option carries the selection frame: the panel's cursor while
     * it has the controller, otherwise the game's own cursor, which the
     * player moves with the controller on the game.
     */
    private boolean marked(int index) {
        return index == selected && (focused || state != null && index == cursorIndex(state.cursorToken));
    }

    /**
     * A button's label, white with a dark outline in its colour, which reads
     * on any part of the button; at {@code scale} 2 it is enlarged by whole
     * pixels.
     */
    private void label(Pixels pixels, Pixels.Font font, String text, int x, int y, int width, int height, int scale,
            int color, boolean enabled) {
        int base = enabled ? TEXT : Color.rgb(224, 224, 228);
        int shadow = darker(color, 0.6f);
        if (scale <= 1) {
            pixels.outlined(font, text, x + 10, y, width - 20, height, Pixels.CENTER, base, shadow);
            return;
        }
        int faceWidth = (width - 20) / scale, faceHeight = Math.min(height / scale, 48);
        if (labelFace == null || labelFace.getWidth() < faceWidth || labelFace.getHeight() < faceHeight) {
            labelFace = Bitmap.createBitmap(Math.max(faceWidth, 1), Math.max(faceHeight, 1), Bitmap.Config.ARGB_8888);
            labelCanvas = new Canvas(labelFace);
        }
        labelFace.eraseColor(0);
        new Pixels(labelCanvas).outlined(font, text, 0, 0, faceWidth, faceHeight, Pixels.CENTER, base, shadow);
        pixels.imageScaled(labelFace, 0, 0, faceWidth, faceHeight, x + (width - faceWidth * scale) / 2,
                y + (height - faceHeight * scale) / 2, scale);
    }

    /** A move type's colour, as the game's own move button has it (the pixel its text colour comes from). */
    private static int typeColor(Bitmap sheet, int typeIcon) {
        if (sheet == null || typeIcon < 0 || sheet.getHeight() < (typeIcon + 1) * BUTTON_HEIGHT || sheet.getWidth() <= 10)
            return Color.rgb(150, 150, 110);
        return sheet.getPixel(10, typeIcon * BUTTON_HEIGHT + 34) | 0xff000000;
    }

    /**
     * The colour, darkened step by step until white text on it keeps at least
     * {@link #WHITE_CONTRAST} (Añil's Normal is a pale grey, and the bag's
     * orange too light).
     */
    static int readable(int color) {
        for (int i = 0; i < 16 && contrastWithWhite(color) < WHITE_CONTRAST; i++) color = darker(color, 0.06f);
        return color;
    }

    static double contrastWithWhite(int color) {
        double luminance = 0.2126 * linear(Color.red(color)) + 0.7152 * linear(Color.green(color))
                + 0.0722 * linear(Color.blue(color));
        return 1.05 / (luminance + 0.05);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static int blend(int from, int to, float amount) {
        return Color.rgb(Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * amount),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * amount),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount));
    }

    private static int darker(int color, float amount) {
        return blend(color, Color.BLACK, amount);
    }

    /** Whether this is the Bag's choice of an item: its pockets come as choices too. */
    private boolean bagLayout() {
        if (state == null || !"item".equals(state.phase)) return false;
        for (BattleState.Option option : state.options) if (option.pocket > 0) return true;
        return false;
    }

    /**
     * The Bag in battle: a large button for each pocket with something to
     * use, the one shown lit and underlined, and its items beneath as large
     * buttons two by two, with their pictures and how many are left, a page
     * at a time. The arrows at the foot turn the pages.
     */
    private void bag(Pixels pixels, Pixels.Font font, int top, int width, int bottom, int height) {
        Pixels.Font small = PanelStyle.smallFont(art);
        List<Integer> pockets = new ArrayList<>();
        gridItems.clear();
        int shown = 0;
        for (int i = 0; i < state.options.size(); i++) {
            BattleState.Option option = state.options.get(i);
            boxes.add(null);
            if (option.pocket > 0) {
                pockets.add(i);
                if (option.current) shown = option.pocket;
            } else {
                gridItems.add(i);
            }
        }
        columns = 2;
        int inner = width - 2 * MARGIN;
        int pocketRows = pockets.size() <= 4 ? 1 : 2;
        int pocketColumns = Math.max(1, (pockets.size() + pocketRows - 1) / pocketRows);
        int pocketHeight = pocketRows == 1 ? POCKET_ROW : POCKET_ROW_SMALL;
        int pocketWidth = (inner - (pocketColumns - 1) * SPACE) / pocketColumns;
        int y0 = top + FRAME_OUT;
        for (int k = 0; k < pockets.size(); k++) {
            int index = pockets.get(k);
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + (k % pocketColumns) * (pocketWidth + SPACE);
            int y = y0 + (k / pocketColumns) * (pocketHeight + SPACE);
            boxes.set(index, new int[]{x, y, pocketWidth, pocketHeight});
            boolean enabled = option.enabled && !pending;
            int color = readable(BagPage.pocketColor(option.pocket));
            // The pockets not shown are greyed, like tabs behind the open one.
            if (!option.current) color = blend(color, Color.rgb(112, 116, 132), 0.6f);
            button(pixels, x, y, pocketWidth, pocketHeight, 14, color, marked(index), enabled);
            label(pixels, font, option.label, x, y, pocketWidth, pocketHeight - (option.current ? 6 : 0), 1, color,
                    enabled);
            if (option.current) pixels.rect(x + 20, y + pocketHeight - 13, pocketWidth - 40, 3, TEXT);
        }

        int gridTop = y0 + (pockets.isEmpty() ? 0 : pocketRows * pocketHeight + pocketRows * SPACE + 4);
        int cellWidth = (inner - SPACE) / 2;
        int rows = Math.max(1, (bottom - gridTop + SPACE) / (ITEM_ROW + SPACE));
        gridPerPage = rows * 2;
        int pages = Math.max(1, (gridItems.size() + gridPerPage - 1) / gridPerPage);
        int position = gridItems.indexOf(selected);
        if (position >= 0) gridPage = position / gridPerPage;
        gridPage = Math.max(0, Math.min(gridPage, pages - 1));
        int color = readable(BagPage.pocketColor(shown > 0 ? shown : 2));
        int first = gridPage * gridPerPage;
        for (int k = first; k < gridItems.size() && k < first + gridPerPage; k++) {
            int index = gridItems.get(k);
            BattleState.Option option = state.options.get(index);
            int x = MARGIN + ((k - first) % 2) * (cellWidth + SPACE);
            int y = gridTop + ((k - first) / 2) * (ITEM_ROW + SPACE);
            boxes.set(index, new int[]{x, y, cellWidth, ITEM_ROW});
            boolean enabled = option.enabled && !pending;
            button(pixels, x, y, cellWidth, ITEM_ROW, 14, color, marked(index), enabled);
            int textLeft = x + 14;
            Bitmap icon = option.item == null ? null : image(GameFiles.ITEMS, option.item);
            if (icon != null) {
                int size = Math.min(48, Math.min(icon.getWidth(), icon.getHeight()));
                pixels.image(icon, 0, 0, size, size, x + 8 + (48 - size) / 2, y + (ITEM_ROW - size) / 2);
                textLeft = x + 60;
            }
            int base = enabled ? TEXT : Color.rgb(224, 224, 228), outline = darker(color, 0.6f);
            int detailWidth = option.detail == null || option.detail.isEmpty() ? 0
                    : pixels.measure(small, option.detail) + 8;
            pixels.outlined(font, option.label, textLeft - 2, y, x + cellWidth - 10 - detailWidth - textLeft, ITEM_ROW,
                    Pixels.LEFT, base, outline);
            if (detailWidth > 0)
                pixels.outlined(small, option.detail, x + cellWidth - 14 - detailWidth, y, detailWidth + 4, ITEM_ROW,
                        Pixels.RIGHT, base, outline);
        }
        if (gridItems.isEmpty())
            pixels.text(font, "Nada que usar en este bolsillo.", MARGIN, gridTop, inner, ITEM_ROW, Pixels.CENTER,
                    PanelStyle.LIGHT_BASE, PanelStyle.LIGHT_SHADOW);
        if (pages <= 1) return;
        // The pages: arrows at the foot, beside Volver, and which page this is.
        int y = height - GAP - CANCEL;
        String where = "Página " + (gridPage + 1) + " de " + pages;
        int whereWidth = pixels.measure(small, where) + 16;
        previousPageBox = new int[]{MARGIN, y, 64, CANCEL};
        nextPageBox = new int[]{MARGIN + 64 + whereWidth, y, 64, CANCEL};
        pageButton(pixels, previousPageBox, false, gridPage > 0);
        pixels.text(small, where, MARGIN + 64, y, whereWidth, CANCEL, Pixels.CENTER, PanelStyle.LIGHT_BASE,
                PanelStyle.LIGHT_SHADOW);
        pageButton(pixels, nextPageBox, true, gridPage + 1 < pages);
    }

    private static void pageButton(Pixels pixels, int[] box, boolean next, boolean enabled) {
        button(pixels, box[0], box[1], box[2], box[3], 12, CANCEL_COLOR, false, enabled);
        int color = enabled ? TEXT : Color.rgb(200, 200, 208);
        pixels.arrow(box[0] + box[2] / 2 - 7, box[1] + box[3] / 2 - 9, 14, 18, next, color);
    }

    /**
     * Where the d-pad goes in the Bag: to the nearest button that way. Left
     * and right stay in the same row (pocket to pocket, item to item) and past
     * the grid's edge turn the page; up and down prefer the buttons straight
     * above or below.
     */
    private int bagStep(int key) {
        int[] from = selected >= 0 && selected < boxes.size() ? boxes.get(selected) : null;
        if (from == null) return gridItems.isEmpty() ? firstEnabled() : gridItems.get(0);
        float fx = from[0] + from[2] / 2f, fy = from[1] + from[3] / 2f;
        int best = -1;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < boxes.size() && i < state.options.size(); i++) {
            int[] box = boxes.get(i);
            if (box == null || i == selected || !state.options.get(i).enabled) continue;
            float dx = box[0] + box[2] / 2f - fx, dy = box[1] + box[3] / 2f - fy;
            float along = key == KeyEvent.KEYCODE_DPAD_RIGHT ? dx : key == KeyEvent.KEYCODE_DPAD_LEFT ? -dx
                    : key == KeyEvent.KEYCODE_DPAD_DOWN ? dy : -dy;
            boolean sideways = key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_LEFT;
            float across = sideways ? dy : dx;
            if (along < 4) continue;
            // Whether the two buttons share a row (sideways) or a column (up and down).
            boolean inLine = sideways ? box[1] < from[1] + from[3] && from[1] < box[1] + box[3]
                    : box[0] < from[0] + from[2] && from[0] < box[0] + box[2];
            if (sideways && !inLine) continue;
            float score = along + 2 * Math.abs(across) + (inLine ? 0 : 10_000);
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best >= 0) return best;
        int position = gridItems.indexOf(selected);
        if (position < 0 || gridPerPage <= 0) return -1;
        int page = position / gridPerPage, within = position % gridPerPage, row = within / 2, column = within % 2;
        int target;
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT) target = (page + 1) * gridPerPage + row * 2;
        else if (key == KeyEvent.KEYCODE_DPAD_LEFT) target = page > 0 ? (page - 1) * gridPerPage + row * 2 + 1 : -1;
        else if (key == KeyEvent.KEYCODE_DPAD_DOWN) target = (page + 1) * gridPerPage + column;
        else target = -1;
        if (target < 0 || target / gridPerPage == page) return -1;
        // A shorter last page: the nearest item on it.
        target = Math.min(target, gridItems.size() - 1);
        if (target < 0 || target / gridPerPage == page) return -1;
        int index = gridItems.get(target);
        return state.options.get(index).enabled ? index : -1;
    }

    /** Turns the Bag's page from the arrows, the cursor going to the page's first item. */
    private boolean turnPage(int step) {
        int pages = Math.max(1, (gridItems.size() + gridPerPage - 1) / Math.max(1, gridPerPage));
        int page = gridPage + step;
        if (page < 0 || page >= pages) return false;
        gridPage = page;
        int index = gridItems.get(page * gridPerPage);
        if (state.options.get(index).enabled) selected = index;
        if (sounds != null) sounds.play(MenuSounds.CURSOR);
        describe();
        redraw();
        return true;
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
        boolean chosen = marked(index);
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
        if (chosen) frame(pixels, x, y, width, height, 6);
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
