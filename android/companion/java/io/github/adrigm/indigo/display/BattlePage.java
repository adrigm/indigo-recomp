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
 * (targets, bag, questions) are listed in bronze boxes, and a switch shows the
 * party as cards. The frame is PokeDaisy's: the party's Poké Balls in the
 * header, red corners on the choice under the cursor, and the INFO view
 * (the field, the moves against the opponent and its weaknesses) while the
 * game shows text, or over a choice with Y.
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
    /** The quick Poké Ball beneath the commands: its colour and height. */
    private static final int QUICK_ARROW = 40;
    private static final int QUICK_COLOR = Color.rgb(196, 72, 132), QUICK_HEIGHT = 56;
    /** The «MEJOR» tag on the party member worth sending out. */
    private static final int BEST_COLOR = Color.rgb(48, 144, 72);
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
    /** The Poké Ball shown on the quick button, by item; null for the one the game's menu opens on. */
    private String quickItem;
    /** The quick button's arrows, which show the Bag's other Poké Balls. */
    private int[] quickPrevBox, quickNextBox;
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
    /** The INFO view over a decision (Y or the INFO button), as PokeDaisy offers it; always shown while idle. */
    private boolean showInfo;
    private int[] infoBox;
    /** A small canvas for a label drawn twice the font's size, reused. */
    private Bitmap labelFace;
    private Canvas labelCanvas;

    BattlePage(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setContentDescription(Lang.t("Combate", "Battle"));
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
            if (newDecision) showInfo = false;
            if (!Objects.equals(oldBattle, next.battleId)) quickItem = null;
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
     * Where the cursor starts when the panel holds the controller: the game's
     * own cursor, which the adapter puts on LUCHAR at the start of each turn.
     */
    private int preferredIndex() {
        if (state == null || state.options.isEmpty()) return 0;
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
            if (showInfo) {
                if (event.getRepeatCount() == 0) toggleInfo();
                return true;
            }
            if (event.getRepeatCount() == 0) return handleBattleCancel();
            return true;
        }
        if (pending || state == null || state.decisionId == null) return true;
        if (key == KeyEvent.KEYCODE_BUTTON_Y) {
            if (event.getRepeatCount() == 0) toggleInfo();
            return true;
        }
        if (showInfo) {
            // A closes the INFO view and goes back to the choice; the cross does nothing under it.
            if (acceptKey(key) && event.getRepeatCount() == 0) toggleInfo();
            return true;
        }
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
                if (isQuick(next)) quickItem = state.options.get(next).item;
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

    private void toggleInfo() {
        if (!showInfo && (state == null || state.info == null)) {
            if (sounds != null) sounds.play(MenuSounds.BUZZER);
            return;
        }
        showInfo = !showInfo;
        if (sounds != null) sounds.play(showInfo ? MenuSounds.DECISION : MenuSounds.CANCEL);
        redraw();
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
        if (infoBox != null && inside(infoBox, x, y)) {
            toggleInfo();
            return true;
        }
        if (showInfo && state != null && state.decisionId != null) {
            toggleInfo();
            return true;
        }
        if (cancelBox != null && inside(cancelBox, x, y)) return handleBattleCancel();
        if (state == null || state.decisionId == null) return false;
        if (previousPageBox != null && inside(previousPageBox, x, y)) return turnPage(-1);
        if (quickPrevBox != null && inside(quickPrevBox, x, y)) return turnQuick(-1);
        if (quickNextBox != null && inside(quickNextBox, x, y)) return turnQuick(1);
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
        setContentDescription(Lang.t("Combate", "Battle") + (option == null ? "" : ". " + option.label));
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        DaisyStyle.backdrop(pixels, width, height);
        pattern(pixels, width, height);
        boxes.clear();
        cancelBox = null;
        infoBox = null;
        quickPrevBox = quickNextBox = null;
        Pixels.Font font = PanelStyle.font(art);
        boolean offered = connected && state != null && state.decisionId != null && !state.options.isEmpty();
        boolean info = connected && state != null && state.info != null && (!offered || showInfo);

        // Header: the game's prompt, the INFO button while a choice is open, the party's Poké Balls.
        DaisyStyle.box(pixels, MARGIN, TOP, width - 2 * MARGIN, HEADER);
        int textRight = width - MARGIN - 10 - balls(pixels, width - MARGIN - 10, TOP + HEADER / 2);
        if (offered && state.info != null) {
            Pixels.Font small = PanelStyle.smallFont(art);
            int chipWidth = pixels.measure(small, "Y: INFO") + 16, chipHeight = HEADER - 22;
            int chipLeft = textRight - 8 - chipWidth, chipTop = TOP + 11;
            infoBox = new int[]{chipLeft, chipTop, chipWidth, chipHeight};
            DaisyStyle.button(pixels, chipLeft, chipTop, chipWidth, chipHeight, showInfo);
            DaisyStyle.text(pixels, small, "Y: INFO", chipLeft, chipTop, chipWidth, chipHeight, Pixels.CENTER,
                    showInfo ? DaisyStyle.WHITE : DaisyStyle.MUTED);
            textRight = chipLeft - 6;
        }
        String title = info && !offered ? infoTitle() : header();
        int textWidth = textRight - MARGIN - 14;
        DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, title, textWidth), title, MARGIN + 14, TOP, textWidth,
                HEADER, offered || info ? Pixels.LEFT : Pixels.CENTER, DaisyStyle.WHITE);
        if (info) {
            columns = 1;
            info(pixels, font, TOP + HEADER + GAP, width, height - GAP);
            return;
        }
        if (!offered) {
            columns = 1;
            return;
        }
        int top = TOP + HEADER + GAP;
        int bottom = height - (state.canCancel ? CANCEL + GAP : 0) - GAP;
        boolean drawn = false;
        previousPageBox = nextPageBox = null;
        if ("command".equals(state.phase)) drawn = commands(pixels, font, top, width, bottom);
        else if (partyLayout()) drawn = partyGrid(pixels, font, top, width, bottom);
        else if ("fight".equals(state.phase)) drawn = moves(pixels, font, top, width, bottom);
        else if (bagLayout()) {
            bag(pixels, font, top, width, bottom, height);
            drawn = true;
        }
        if (!drawn) list(pixels, font, top, width, bottom);
        if (state.canCancel) cancel(pixels, width, height);
    }

    private String header() {
        if (!connected) return Lang.t("En pausa", "Paused");
        if (state == null) return "…";
        String prompt = state.prompt == null ? "" : state.prompt.replace('\n', ' ').trim();
        if (!prompt.isEmpty()) return prompt;
        switch (state.phase) {
            case "fight": return Lang.t("Elige un movimiento.", "Choose a move.");
            case "target": return Lang.t("Elige un objetivo.", "Choose a target.");
            case "switch": return Lang.t("Elige un Pokémon.", "Choose a Pokémon.");
            case "item": return Lang.t("Elige un objeto.", "Choose an item.");
            case "command": return state.actorName == null ? Lang.t("¿Qué vas a hacer?", "What will you do?")
                    : Lang.t("¿Qué debería hacer ", "What will ") + state.actorName + Lang.t("?", " do?");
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
        int count = commandCount();
        int quick = shownQuick();
        int quickRoom = quick >= 0 ? ROW_GAP + QUICK_HEIGHT : 0;
        int room = bottom - top;
        int smallHeight = Math.max(48, Math.min(80, room / 5));
        int bigHeight = Math.min(168, (count > 1 ? room - ROW_GAP - smallHeight - RUN_DROP : room) - quickRoom);
        if (bigHeight < 60) return false;
        int bigWidth = Math.min(520, width - 2 * MARGIN - 40);
        int rowWidth = Math.min(width - 2 * MARGIN, bigWidth + 60);
        int smallWidth = (rowWidth - 2 * 12) / 3;
        int used = bigHeight + (count > 1 ? ROW_GAP + smallHeight + RUN_DROP : 0) + quickRoom;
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
        if (quick >= 0) {
            // Wider with arrows, so the ball's name keeps its room.
            int quickWidth = Math.min(rowWidth, 2 * smallWidth + 12 + (quickCount() > 1 ? 2 * QUICK_ARROW : 0));
            quickBall(pixels, font, state.options.get(quick), quick, (width - quickWidth) / 2,
                    y0 + used - QUICK_HEIGHT, quickWidth);
        }
        return true;
    }

    /**
     * A Poké Ball as a button beneath the commands, at first the one thrown
     * last: its picture, its name and how many are left. With more than one
     * in the Bag, arrows at its ends (or left and right on it) show the
     * others, in the Bag's order, as the game's quick-ball menu does.
     * Choosing it throws the one shown at the opponent, through that menu.
     */
    private void quickBall(Pixels pixels, Pixels.Font font, BattleState.Option option, int index, int x, int y,
            int width) {
        while (boxes.size() < index) boxes.add(null);
        boxes.add(new int[]{x, y, width, QUICK_HEIGHT});
        boolean enabled = option.enabled && !pending;
        int color = readable(QUICK_COLOR);
        button(pixels, x, y, width, QUICK_HEIGHT, 14, color, marked(index), enabled);
        Pixels.Font small = PanelStyle.smallFont(art);
        int base = enabled ? TEXT : Color.rgb(224, 224, 228), outline = darker(color, 0.6f);
        int left = x, right = x + width;
        if (quickCount() > 1) {
            // The arrows take the ends of the button; a touch there shows the previous or next ball.
            quickPrevBox = new int[]{x, y, QUICK_ARROW, QUICK_HEIGHT};
            quickNextBox = new int[]{x + width - QUICK_ARROW, y, QUICK_ARROW, QUICK_HEIGHT};
            pixels.outlined(font, "◀", x, y, QUICK_ARROW, QUICK_HEIGHT, Pixels.CENTER, base, outline);
            pixels.outlined(font, "▶", x + width - QUICK_ARROW, y, QUICK_ARROW, QUICK_HEIGHT, Pixels.CENTER, base,
                    outline);
            left += QUICK_ARROW - 8;
            right -= QUICK_ARROW - 4;
        }
        int textLeft = left + 16;
        Bitmap icon = option.item == null ? null : image(GameFiles.ITEMS, option.item);
        if (icon != null) {
            int size = Math.min(48, Math.min(icon.getWidth(), icon.getHeight()));
            pixels.image(icon, 0, 0, size, size, left + 8 + (48 - size) / 2, y + (QUICK_HEIGHT - size) / 2);
            textLeft = left + 60;
        }
        int detailWidth = option.detail == null || option.detail.isEmpty() ? 0 : pixels.measure(small, option.detail) + 8;
        String text = Lang.t("Lanzar ", "Throw ") + option.label;
        int textWidth = right - 14 - detailWidth - textLeft;
        pixels.outlined(DaisyStyle.fit(pixels, art, text, textWidth), text, textLeft, y, textWidth, QUICK_HEIGHT,
                Pixels.LEFT, base, outline);
        if (detailWidth > 0)
            pixels.outlined(small, option.detail, right - 14 - detailWidth, y, detailWidth, QUICK_HEIGHT,
                    Pixels.RIGHT, base, outline);
    }

    /** Shows the previous or next Poké Ball of the Bag on the quick button, and marks it. */
    private boolean turnQuick(int step) {
        int shown = shownQuick();
        if (shown < 0 || pending || !commandLayout()) return true;
        int next = cycleQuick(shown, step);
        if (next == shown) return true;
        quickItem = state.options.get(next).item;
        selected = next;
        if (sounds != null) sounds.play(MenuSounds.CURSOR);
        describe();
        redraw();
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
        int color = blend(DaisyStyle.NAVY_BOTTOM, Color.WHITE, 0.05f);
        for (int row = 0; row * PATTERN_STEP - PATTERN_STEP / 2 < height + PATTERN_RADIUS; row++) {
            int y = row * PATTERN_STEP;
            for (int x = (row % 2) * PATTERN_STEP / 2; x < width + PATTERN_RADIUS; x += PATTERN_STEP)
                pixels.ring(x, y, PATTERN_RADIUS, PATTERN_THICKNESS, color);
        }
    }

    /**
     * Whether the commands are the usual four (or fewer), drawn in the
     * fourth-generation layout, with the quick Poké Ball after them if offered.
     */
    private boolean commandLayout() {
        if (state == null || !"command".equals(state.phase)) return false;
        int count = commandCount();
        if (count < 1 || count > 4) return false;
        for (int i = count; i < state.options.size(); i++) if (!state.options.get(i).quick) return false;
        return true;
    }

    /** Where the Poké Balls start among the choices (after the commands), or -1. */
    private int firstQuick() {
        if (state != null) for (int i = 0; i < state.options.size(); i++) if (state.options.get(i).quick) return i;
        return -1;
    }

    private boolean isQuick(int index) {
        return state != null && index >= 0 && index < state.options.size() && state.options.get(index).quick;
    }

    private int quickCount() {
        int first = firstQuick();
        return first < 0 ? 0 : state.options.size() - first;
    }

    /** The Poké Ball on the quick button: the one chosen here, else the game's (current), else the first. */
    private int shownQuick() {
        int first = firstQuick();
        if (first < 0) return -1;
        int current = -1;
        for (int i = first; i < state.options.size(); i++) {
            BattleState.Option option = state.options.get(i);
            if (!option.quick) continue;
            if (quickItem != null && quickItem.equals(option.item)) return i;
            if (option.current && current < 0) current = i;
        }
        return current >= 0 ? current : first;
    }

    /** The Poké Ball before or after {@code from}, round the Bag as the game's menu goes. */
    private int cycleQuick(int from, int step) {
        int first = firstQuick(), count = quickCount();
        if (first < 0 || count < 2) return from;
        return first + Math.floorMod(from - first + step, count);
    }

    /** The commands proper, without the Poké Balls. */
    private int commandCount() {
        int first = firstQuick();
        return first >= 0 ? first : state.options.size();
    }

    /**
     * Where the d-pad goes among the fourth-generation command buttons: down
     * from Luchar to the centre button, left and right from it to the bag and
     * the party, along the row beneath, and up back to Luchar.
     */
    private int commandStep(int key) {
        int count = commandCount();
        int quick = shownQuick();
        int[] row = {1, 3, 2};
        int position = -1;
        for (int i = 0; i < row.length; i++) if (row[i] == selected) position = i;
        int next = -1;
        // The quick Poké Ball lies beneath the row: down from it, and up from the ball to the centre.
        if (isQuick(selected)) {
            if (key == KeyEvent.KEYCODE_DPAD_UP) next = count > 3 ? 3 : count > 1 ? 1 : 0;
            else if (key == KeyEvent.KEYCODE_DPAD_LEFT) next = cycleQuick(selected, -1);
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) next = cycleQuick(selected, 1);
        } else if (quick >= 0 && position >= 0 && key == KeyEvent.KEYCODE_DPAD_DOWN) {
            next = quick;
        } else if (selected == 0) {
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) next = count > 3 ? 3 : count > 1 ? 1 : quick;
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
        return next >= 0 && (next < count || isQuick(next)) && state.options.get(next).enabled ? next : -1;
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
            // As in PokeDaisy: how hard the move hits the opponent, and how much of its HP it may take.
            BattleState.MoveInfo known = state.info != null && index < state.info.moves.size()
                    ? state.info.moves.get(index) : null;
            if (known != null && known.name.trim().equals(option.label.trim()) && known.damaging) {
                String hint = fightHint(known);
                if (!hint.isEmpty())
                    pixels.outlined(small, hint, x + 10, y + cellHeight / 2 - 8, cellWidth - 20, 22, Pixels.CENTER,
                            known.ko == 2 ? DaisyStyle.YELLOW : known.quarters >= 0 && known.quarters != 4
                                    ? effectColor(known.quarters) : TEXT, DaisyStyle.EDGE);
            }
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

    /** The selection frame: PokeDaisy's red corners round the box. */
    private static void frame(Pixels pixels, int x, int y, int width, int height, int radius) {
        DaisyStyle.cursor(pixels, x + 2, y + 2, width - 4, height - 4);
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
            pixels.text(font, Lang.t("Nada que usar en este bolsillo.", "Nothing to use in this pocket."), MARGIN,
                    gridTop, inner, ITEM_ROW, Pixels.CENTER, PanelStyle.LIGHT_BASE, PanelStyle.LIGHT_SHADOW);
        if (pages <= 1) return;
        // The pages: arrows at the foot, beside Volver, and which page this is.
        int y = height - GAP - CANCEL;
        String where = Lang.f("Página %d de %d", "Page %d of %d", gridPage + 1, pages);
        int whereWidth = pixels.measure(small, where) + 16;
        previousPageBox = new int[]{MARGIN, y, 64, CANCEL};
        nextPageBox = new int[]{MARGIN + 64 + whereWidth, y, 64, CANCEL};
        pageButton(pixels, previousPageBox, false, gridPage > 0);
        pixels.text(small, where, MARGIN + 64, y, whereWidth, CANCEL, Pixels.CENTER, DaisyStyle.WHITE,
                DaisyStyle.SHADOW);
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
            pixels.text(small, "▲", width - MARGIN - 24, top - GAP - 14, 20, 14, Pixels.CENTER, DaisyStyle.WHITE, 0);
        if (first + visible < count)
            pixels.text(small, "▼", width - MARGIN - 24, bottom, 20, 14, Pixels.CENTER, DaisyStyle.WHITE, 0);
    }

    private void cell(Pixels pixels, Pixels.Font font, BattleState.Option option, int index, int x, int y, int width,
            int height) {
        boolean chosen = marked(index);
        boolean enabled = option.enabled && !pending;
        boxes.set(index, new int[]{x, y, width, height});
        DaisyStyle.box(pixels, x, y, width, height, chosen ? DaisyStyle.FILL_LIGHT : DaisyStyle.FILL);
        Pixels.Font small = PanelStyle.smallFont(art);
        int detailWidth = option.detail == null || option.detail.isEmpty() ? 0
                : Math.min(width / 2, pixels.measure(small, option.detail) + 8);
        DaisyStyle.text(pixels, font, option.label, x + 12, y, width - 24 - detailWidth, height, Pixels.LEFT,
                enabled ? DaisyStyle.WHITE : DaisyStyle.DIM);
        if (detailWidth > 0)
            DaisyStyle.text(pixels, small, option.detail, x + width - 12 - detailWidth, y, detailWidth, height,
                    Pixels.RIGHT, enabled ? DaisyStyle.YELLOW : DaisyStyle.DIM);
        if (chosen) frame(pixels, x, y, width, height, 6);
    }

    // ------------------------------------------------------------------ PokeDaisy additions

    /** The party's Poké Balls, right-aligned at {@code right}; returns the width used. */
    private int balls(Pixels pixels, int right, int cy) {
        int radius = 8, step = 2 * radius + 4;
        int count = 6;
        int left = right - count * step + 4;
        for (int i = 0; i < count; i++) {
            TeamSnapshot.Member member = i < party.size() ? party.get(i) : null;
            ball(pixels, left + i * step + radius, cy, radius, member);
        }
        return count * step;
    }

    /** A Poké Ball for a party slot: red and white, grey when fainted, empty socket when there is no one. */
    private static void ball(Pixels pixels, int cx, int cy, int radius, TeamSnapshot.Member member) {
        pixels.ring(cx, cy, radius, radius, DaisyStyle.EDGE);
        if (member == null) {
            pixels.ring(cx, cy, radius - 2, 1, DaisyStyle.DIM);
            return;
        }
        boolean fainted = !member.egg && member.hp <= 0;
        boolean ailing = !fainted && member.status != null && !member.status.isEmpty();
        int upper = fainted ? Color.rgb(110, 110, 110) : ailing ? DaisyStyle.ORANGE : Color.rgb(232, 64, 48);
        int lower = fainted ? Color.rgb(150, 150, 150) : Color.rgb(244, 244, 244);
        Canvas canvas = pixels.canvas();
        canvas.save();
        canvas.clipRect(cx - radius, cy - radius, cx + radius + 1, cy);
        pixels.ring(cx, cy, radius - 1, radius - 1, upper);
        canvas.restore();
        canvas.save();
        canvas.clipRect(cx - radius, cy, cx + radius + 1, cy + radius + 1);
        pixels.ring(cx, cy, radius - 1, radius - 1, lower);
        canvas.restore();
        pixels.rect(cx - radius + 1, cy - 1, 2 * radius - 1, 2, DaisyStyle.EDGE);
        pixels.ring(cx, cy, 3, 3, DaisyStyle.EDGE);
        pixels.ring(cx, cy, 2, 2, lower);
    }

    private String infoTitle() {
        return "INFO" + (state != null && state.turn > 0 ? Lang.t(" · TURNO ", " · TURN ") + state.turn : "");
    }

    /**
     * PokeDaisy's INFO view: the player's Pokémon and the opponent side by
     * side, the player's moves with how hard they hit the opponent, and what
     * the opponent is weak to, resists and is immune to.
     */
    private void info(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        BattleState.Info info = state.info;
        Pixels.Font small = PanelStyle.smallFont(art);
        int inner = width - 2 * MARGIN;
        int half = (inner - GAP) / 2;
        int fightersHeight = 112;
        side(pixels, font, small, Lang.t("TÚ", "YOU"), info.player, MARGIN, top, half, fightersHeight);
        side(pixels, font, small, Lang.t("RIVAL", "FOE"), info.foe, MARGIN + half + GAP, top, inner - half - GAP,
                fightersHeight);
        int y = top + fightersHeight + GAP;
        int matchupHeight = 3 * 32 + 12;
        int movesHeight = Math.max(60, bottom - y - GAP - matchupHeight);
        moveBox(pixels, font, small, info, MARGIN, y, inner, movesHeight);
        y += movesHeight + GAP;
        matchupBox(pixels, small, info, MARGIN, y, inner, bottom - y);
    }

    private void side(Pixels pixels, Pixels.Font font, Pixels.Font small, String title,
            List<BattleState.Fighter> fighters, int x, int y, int width, int height) {
        DaisyStyle.box(pixels, x, y, width, height);
        if (fighters.isEmpty()) {
            DaisyStyle.text(pixels, small, title, x, y, width, height, Pixels.CENTER, DaisyStyle.DIM);
            return;
        }
        int each = (height - 6) / fighters.size();
        for (int i = 0; i < fighters.size(); i++)
            fighter(pixels, font, small, fighters.get(i), x + 3, y + 3 + i * each, width - 6, each, i == 0 ? title : null);
    }

    private void fighter(Pixels pixels, Pixels.Font font, Pixels.Font small, BattleState.Fighter fighter,
            int x, int y, int width, int height, String title) {
        boolean compact = height < 80;
        int iconArea = compact ? 0 : 64;
        if (!compact) {
            String[] where = GameFiles.picture(fighter.icon);
            Bitmap sheet = where == null ? null : image(where[0], where[1]);
            if (sheet != null && sheet.getHeight() > 0) {
                int size = sheet.getHeight();
                pixels.image(sheet, 0, 0, Math.min(size, sheet.getWidth()), size, x + 2 + (iconArea - size) / 2,
                        y + 18 + (height - 18 - size) / 2);
            }
        }
        int left = x + 6 + iconArea, w = x + width - 6 - left;
        if (title != null)
            DaisyStyle.text(pixels, small, title, x + 6, y + 2, width - 12, 18, Pixels.LEFT, DaisyStyle.YELLOW);
        int row = y + (title != null ? 18 : 2);
        DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, fighter.name, w - 56), fighter.name, left, row, w - 56, 24,
                Pixels.LEFT, DaisyStyle.WHITE);
        DaisyStyle.text(pixels, small, Lang.t("Nv.", "Lv.") + fighter.level, left, row, w, 24, Pixels.RIGHT,
                DaisyStyle.YELLOW);
        row += 26;
        int hp = fighter.hp >= 0 ? fighter.hp : fighter.hpPercent;
        int max = fighter.hp >= 0 ? fighter.totalHp : 100;
        DaisyStyle.hpBar(pixels, left, row, w, 8, hp, max);
        String amount = fighter.hp >= 0 ? fighter.hp + "/" + fighter.totalHp : fighter.hpPercent + "%";
        row += 10;
        DaisyStyle.text(pixels, small, amount, left, row, w, 18, Pixels.RIGHT, DaisyStyle.WHITE);
        if (!compact) {
            Bitmap types = image(GameFiles.UI, "types");
            int typeX = left;
            for (int typeRow : fighter.types) {
                if (types == null || types.getHeight() < (typeRow + 1) * TYPE_HEIGHT || typeX + 64 > left + w - 60) break;
                pixels.image(types, 0, typeRow * TYPE_HEIGHT, Math.min(64, types.getWidth()), TYPE_HEIGHT, typeX,
                        row + 20);
                typeX += 66;
            }
            Bitmap statuses = fighter.status >= 0 ? image(GameFiles.UI, "statuses") : null;
            if (statuses != null && statuses.getHeight() >= (fighter.status + 1) * 16)
                pixels.image(statuses, 0, fighter.status * 16, Math.min(44, statuses.getWidth()), 16, left, row + 1);
        }
    }

    private void moveBox(Pixels pixels, Pixels.Font font, Pixels.Font small, BattleState.Info info,
            int x, int y, int width, int height) {
        DaisyStyle.box(pixels, x, y, width, height);
        String foe = info.foe.isEmpty() ? null : info.foe.get(0).name;
        DaisyStyle.bar(pixels, x + 3, y + 3, width - 6, 22);
        DaisyStyle.text(pixels, small, foe == null ? Lang.t("MOVIMIENTOS", "MOVES")
                : Lang.t("MOVIMIENTOS CONTRA ", "MOVES AGAINST ") + foe.toUpperCase(),
                x + 10, y + 3, width - 20, 22, Pixels.LEFT, DaisyStyle.WHITE);
        if (info.moves.isEmpty()) return;
        Bitmap types = image(GameFiles.UI, "types");
        int top = y + 28, rows = (info.moves.size() + 1) / 2;
        int cellWidth = (width - 12 - GAP) / 2;
        int cellHeight = Math.min(52, (y + height - 4 - top - (rows - 1) * 4) / Math.max(1, rows));
        for (int i = 0; i < info.moves.size(); i++) {
            BattleState.MoveInfo move = info.moves.get(i);
            int cx = x + 6 + (i % 2) * (cellWidth + GAP), cy = top + (i / 2) * (cellHeight + 4);
            DaisyStyle.button(pixels, cx, cy, cellWidth, cellHeight, false);
            int textLeft = cx + 8;
            if (types != null && move.typeIcon >= 0 && types.getHeight() >= (move.typeIcon + 1) * TYPE_HEIGHT) {
                pixels.image(types, 0, move.typeIcon * TYPE_HEIGHT, Math.min(64, types.getWidth()), TYPE_HEIGHT,
                        cx + 6, cy + (cellHeight - TYPE_HEIGHT) / 2);
                textLeft = cx + 74;
            }
            String effect = move.damaging ? (move.quarters < 0 ? "" : effect(move.quarters)) : Lang.t("Estado",
                    "Status");
            int effectColor = move.damaging ? effectColor(move.quarters) : DaisyStyle.MUTED;
            int effectWidth = pixels.measure(small, effect) + 4;
            String damage = move.damaging && move.quarters != 0 ? damageText(move.damage) : "";
            int damageWidth = damage.isEmpty() ? 0 : pixels.measure(small, damage) + 6;
            int nameWidth = cx + cellWidth - 8 - textLeft - damageWidth;
            DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, move.name, nameWidth), move.name, textLeft, cy + 1,
                    nameWidth, cellHeight / 2 + 2, Pixels.LEFT, move.pp > 0 ? DaisyStyle.WHITE : DaisyStyle.DIM);
            if (damageWidth > 0)
                DaisyStyle.text(pixels, small, damage, cx + cellWidth - 8 - damageWidth, cy + 1, damageWidth,
                        cellHeight / 2 + 2, Pixels.RIGHT, move.ko == 2 ? DaisyStyle.YELLOW : DaisyStyle.WHITE);
            DaisyStyle.text(pixels, small, effect, textLeft, cy + cellHeight / 2 - 2, effectWidth, cellHeight / 2,
                    Pixels.LEFT, effectColor);
            DaisyStyle.text(pixels, small, "PP " + move.pp + "/" + move.maxPp, textLeft + effectWidth, cy + cellHeight / 2 - 2,
                    cx + cellWidth - 8 - textLeft - effectWidth, cellHeight / 2, Pixels.RIGHT, DaisyStyle.MUTED);
        }
    }

    /** The estimated damage as a share of the opponent's HP, capped at 100: "35-42%", or "" when not told. */
    static String damageText(int[] damage) {
        if (damage == null) return "";
        int least = Math.min(100, damage[0]), most = Math.min(100, damage[1]);
        return least == most ? least + "%" : least + "-" + most + "%";
    }

    /** What the fight button says beneath a move's name: its effect when not normal, the damage and a knock-out. */
    static String fightHint(BattleState.MoveInfo move) {
        StringBuilder hint = new StringBuilder();
        if (move.quarters >= 0 && move.quarters != 4) hint.append(effect(move.quarters));
        if (move.damage != null && move.quarters != 0) {
            if (hint.length() > 0) hint.append(" · ");
            hint.append(damageText(move.damage));
            if (move.ko == 2) hint.append(" · KO");
            else if (move.ko == 1) hint.append(Lang.t(" · KO posible", " · KO possible"));
        }
        return hint.toString();
    }

    private static String effect(int quarters) {
        if (quarters < 0) return "";
        if (quarters == 0) return Lang.t("No afecta", "No effect");
        if (quarters >= 16) return Lang.t("Eficaz ×4", "Super ×4");
        if (quarters >= 8) return Lang.t("Eficaz ×2", "Super ×2");
        if (quarters <= 1) return Lang.t("Poco ×¼", "Weak ×¼");
        if (quarters < 4) return Lang.t("Poco ×½", "Weak ×½");
        return "Normal";
    }

    private static int effectColor(int quarters) {
        if (quarters < 0) return DaisyStyle.MUTED;
        if (quarters == 0) return DaisyStyle.HP_RED;
        if (quarters >= 8) return DaisyStyle.HP_GREEN;
        if (quarters < 4) return DaisyStyle.ORANGE;
        return DaisyStyle.WHITE;
    }

    private void matchupBox(Pixels pixels, Pixels.Font small, BattleState.Info info, int x, int y, int width,
            int height) {
        DaisyStyle.box(pixels, x, y, width, height);
        if (info.foe.isEmpty()) return;
        List<Integer> weak = new ArrayList<>();
        List<Integer> doubled = new ArrayList<>();
        for (int[] entry : info.weak) {
            weak.add(entry[0]);
            if (entry[1] >= 4) doubled.add(entry[0]);
        }
        int rowHeight = (height - 8) / 3;
        typeRow(pixels, small, Lang.t("DÉBIL", "WEAK"), weak, doubled, x + 6, y + 4, width - 12, rowHeight,
                DaisyStyle.HP_GREEN);
        typeRow(pixels, small, Lang.t("RESISTE", "RESISTS"), info.resist, null, x + 6, y + 4 + rowHeight, width - 12,
                rowHeight, DaisyStyle.ORANGE);
        typeRow(pixels, small, Lang.t("INMUNE", "IMMUNE"), info.immune, null, x + 6, y + 4 + 2 * rowHeight, width - 12,
                rowHeight, DaisyStyle.HP_RED);
    }

    /** A label and type icons in a row; ×4 marks the types in {@code marked}; what does not fit is counted. */
    private void typeRow(Pixels pixels, Pixels.Font small, String label, List<Integer> rows, List<Integer> marked,
            int x, int y, int width, int height, int color) {
        int labelWidth = 86;
        DaisyStyle.text(pixels, small, label, x + 4, y, labelWidth, height, Pixels.LEFT, color);
        Bitmap types = image(GameFiles.UI, "types");
        int left = x + labelWidth, right = x + width;
        if (rows.isEmpty()) {
            DaisyStyle.text(pixels, small, "—", left, y, 40, height, Pixels.LEFT, DaisyStyle.DIM);
            return;
        }
        int step = 66;
        int fits = Math.max(1, (right - left) / step);
        int shown = rows.size() > fits ? fits - 1 : rows.size();
        for (int i = 0; i < shown; i++) {
            int row = rows.get(i);
            int tx = left + i * step, ty = y + (height - TYPE_HEIGHT) / 2;
            if (types != null && types.getHeight() >= (row + 1) * TYPE_HEIGHT)
                pixels.image(types, 0, row * TYPE_HEIGHT, Math.min(64, types.getWidth()), TYPE_HEIGHT, tx, ty);
            if (marked != null && marked.contains(row)) {
                pixels.rect(tx + 44, ty - 4, 22, 14, DaisyStyle.EDGE);
                DaisyStyle.text(pixels, small, "×4", tx + 44, ty - 6, 22, 16, Pixels.CENTER, DaisyStyle.YELLOW);
            }
        }
        if (shown < rows.size())
            DaisyStyle.text(pixels, small, "+" + (rows.size() - shown), left + shown * step, y, step, height,
                    Pixels.CENTER, DaisyStyle.MUTED);
    }

    /** A switch in battle whose choices are the player's party, in order: drawn as PokeDaisy's grid of cards. */
    private boolean partyLayout() {
        if (state == null || !"switch".equals(state.phase)) return false;
        int count = state.options.size();
        if (count < 1 || count > 6 || count != party.size()) return false;
        for (int i = 0; i < count; i++) {
            String name = party.get(i).name;
            if (name == null || !name.trim().equals(state.options.get(i).label.trim())) return false;
        }
        return true;
    }

    private boolean partyGrid(Pixels pixels, Pixels.Font font, int top, int width, int bottom) {
        Pixels.Font small = PanelStyle.smallFont(art);
        int count = state.options.size();
        columns = 2;
        int cellWidth = (width - 2 * MARGIN - SPACE) / 2;
        int cellHeight = Math.min(110, (bottom - top - 2 * SPACE) / 3);
        java.util.Set<Integer> active = new java.util.HashSet<>();
        if (state.info != null) for (BattleState.Fighter own : state.info.player) if (own.slot >= 0) active.add(own.slot);
        for (int i = 0; i < count; i++) {
            BattleState.Option option = state.options.get(i);
            TeamSnapshot.Member member = party.get(i);
            int x = MARGIN + (i % 2) * (cellWidth + SPACE), y = top + 4 + (i / 2) * (cellHeight + SPACE);
            boxes.add(new int[]{x, y, cellWidth, cellHeight});
            boolean enabled = option.enabled && !pending;
            boolean fainted = !member.egg && member.hp <= 0;
            DaisyStyle.box(pixels, x, y, cellWidth, cellHeight, marked(i) ? DaisyStyle.FILL_LIGHT : DaisyStyle.FILL);
            String[] where = GameFiles.picture(member.iconPath);
            Bitmap sheet = where == null ? null : image(where[0], where[1]);
            if (sheet != null && sheet.getHeight() > 0) {
                int size = sheet.getHeight();
                if (fainted || !enabled) pixels.alpha(130);
                pixels.image(sheet, 0, 0, Math.min(size, sheet.getWidth()), size, x + 4, y + (cellHeight - size) / 2);
                pixels.alpha(255);
            }
            int left = x + 72, w = x + cellWidth - 8 - left;
            DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, option.label, w), option.label, left, y + 6, w, 24,
                    Pixels.LEFT, enabled ? DaisyStyle.WHITE : DaisyStyle.DIM);
            DaisyStyle.text(pixels, small, member.egg ? "" : Lang.t("Nv.", "Lv.") + member.level, left, y + 30, w, 20,
                    Pixels.LEFT, DaisyStyle.YELLOW);
            boolean best = !active.contains(i) && !fainted && option.best;
            String tag = active.contains(i) ? Lang.t("ACTIVO", "ACTIVE") : fainted ? Lang.t("DEB.",
                    "FNT") : best ? Lang.t("MEJOR", "BEST") : null;
            if (tag != null) {
                int tagWidth = pixels.measure(small, tag) + 10;
                int tagLeft = x + cellWidth - 8 - tagWidth;
                pixels.rect(tagLeft, y + 32, tagWidth, 18, DaisyStyle.EDGE);
                pixels.rect(tagLeft + 1, y + 33, tagWidth - 2, 16, active.contains(i) ? DaisyStyle.GOLD
                        : best ? BEST_COLOR : DaisyStyle.HP_EMPTY);
                DaisyStyle.text(pixels, small, tag, tagLeft, y + 32, tagWidth, 18, Pixels.CENTER, DaisyStyle.WHITE);
            }
            if (!member.egg) {
                int barTop = y + cellHeight - 30;
                DaisyStyle.hpBar(pixels, left, barTop, w, 8, member.hp, member.maxHp);
                DaisyStyle.text(pixels, small, member.hp + "/" + member.maxHp, left, barTop + 8, w, 18, Pixels.RIGHT,
                        DaisyStyle.WHITE);
            }
            if (marked(i)) frame(pixels, x - FRAME_OUT, y - FRAME_OUT, cellWidth + 2 * FRAME_OUT,
                    cellHeight + 2 * FRAME_OUT, 0);
        }
        return true;
    }

    private void cancel(Pixels pixels, int width, int height) {
        Pixels.Font small = PanelStyle.smallFont(art);
        String label = Lang.t("B: Volver", "B: Back");
        int boxWidth = pixels.measure(small, label) + 44;
        int x = width - MARGIN - boxWidth, y = height - GAP - CANCEL;
        cancelBox = new int[]{x, y, boxWidth, CANCEL};
        DaisyStyle.button(pixels, x, y, boxWidth, CANCEL, false);
        DaisyStyle.text(pixels, small, label, x, y, boxWidth, CANCEL, Pixels.CENTER,
                pending ? DaisyStyle.DIM : DaisyStyle.WHITE);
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
                || key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_BUTTON_Y || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }
}
