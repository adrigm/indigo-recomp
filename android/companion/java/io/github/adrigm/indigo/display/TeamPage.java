// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Equipo: the party as the game's own party screen draws it, panel by panel
 * and pixel by pixel (Essentials 21's PokemonPartyPanel), with the chosen
 * Pokémon's types, held item and moves in a window below. A on a Pokémon
 * opens the game's choice of "Datos", "Cambiar" and "Cancelar": Datos shows
 * its summary, Cambiar and then A on another swaps them, as in the game, and
 * so does dragging one onto another; the game applies the new order.
 */
final class TeamPage extends PixelView {
    interface Listener {
        /** The party ids in their new order after two members swapped places. */
        void reorder(List<String> memberIds);

        /** A swap was asked for and cannot happen; {@code reason} says why. */
        void reorderRefused(String reason);

        /** "Datos" on the party member in {@code slot}. */
        void showSummary(int slot);
    }

    static final String PARTY = GameFiles.UI + "/Party";
    /** The game's screen width: the party grid is two 256-pixel columns. */
    private static final int GRID_WIDTH = 512, PANEL_WIDTH = 256, PANEL_HEIGHT = 98;
    /** Panel 5 ends at 16 + 2 * 96 + 98. */
    private static final int GRID_HEIGHT = 306;
    private static final int TOP = 2, MARGIN = 6, GAP = 4;
    // PokemonPartyPanel's colours and sizes.
    private static final int TEXT = Color.rgb(248, 248, 248), TEXT_SHADOW = Color.rgb(40, 40, 40);
    private static final int MALE = Color.rgb(0, 112, 248), MALE_SHADOW = Color.rgb(120, 184, 232);
    private static final int FEMALE = Color.rgb(232, 32, 16), FEMALE_SHADOW = Color.rgb(248, 168, 184);
    private static final int HP_BAR_WIDTH = 96, STATUS_WIDTH = 44, STATUS_HEIGHT = 16;
    private static final int TYPE_WIDTH = 64, TYPE_HEIGHT = 28;
    /** A card of the themes that draw their own party: inset in the game's panel box. */
    private static final int CARD_INSET = 4, CARD_TOP = 4, CARD_HEIGHT = 88;
    /** The party screen's blue, behind everything when its background is missing. */
    private static final int PARTY_BLUE = Color.rgb(0x2d, 0x50, 0x8b);
    /** PokemonIconSprite: one cycle of a full-health icon, in milliseconds. */
    private static final long ANIMATION = 250;
    /** Every icon frame lasts a multiple of this, so one tick on it catches every change. */
    private static final long TICK = 125;
    // The summary screen's PP colours: half, a quarter and none left.
    private static final int[] PP_BASE = {0, Color.rgb(248, 192, 0), Color.rgb(248, 136, 32), Color.rgb(248, 72, 72)};
    private static final int[] PP_SHADOW = {0, Color.rgb(144, 104, 0), Color.rgb(144, 72, 24), Color.rgb(136, 48, 48)};
    /** The party screen's choices for a Pokémon, in the game's words. */
    private static final String[] COMMANDS = {"Datos", "Cambiar", "Cancelar"};
    private static final int SUMMARY = 0, SWITCH = 1, COMMAND_ROW = 32, COMMAND_WIDTH = 168;

    private final Listener listener;
    private final List<TeamSnapshot.Member> members = new ArrayList<>();
    private final int[][] boxes = new int[6][];
    private final int[][] commandBoxes = new int[COMMANDS.length][];
    private MenuSounds sounds;
    private String sessionId;
    private String message = "Esperando…";
    private int selected;
    private String selectedId;
    /** The member picked first for a swap, or null. */
    private String swapId;
    private boolean canReorder;
    private boolean focused;
    /** Whether the choice of {@link #COMMANDS} is open for the chosen member, and the one marked. */
    private boolean commands;
    private int command;
    /** The member being dragged and the one under the finger, or -1; where the finger is. */
    private int dragIndex = -1, dropIndex = -1, dragX, dragY;
    private boolean ticking;
    /** An icon tick redraws only the icons, between the two cached layers. */
    private final Runnable tick = () -> {
        ticking = false;
        if (isShown()) redraw();
    };
    /**
     * The page without its moving icons, cached: what lies under them (the
     * background, the panels, the HP bar frames and balls) and what lies over
     * them (items, text, bars and the window below). Each animation frame
     * copies the two and draws only the icons between, instead of setting
     * all the page's text again eight times a second.
     */
    private Bitmap under, over;
    private boolean layersDirty = true;
    private final int[][] icons = new int[6][];

    TeamPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("Equipo");
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void render(TeamSnapshot next, boolean connected) {
        if (next != null && !Objects.equals(next.sessionId, sessionId)) {
            sessionId = next.sessionId;
            selected = 0;
            selectedId = null;
            swapId = null;
            commands = false;
        }
        members.clear();
        message = null;
        if (!connected) message = "En pausa";
        else if (next == null) message = "Esperando…";
        else if (next.capabilities == null || !next.capabilities.contains("view_party"))
            message = "title".equals(next.scene) ? "Abre una partida." : "Cargando…";
        else {
            for (int i = 0; i < next.party.size() && i < 6; i++) members.add(next.party.get(i));
            if (members.isEmpty()) message = "Tu equipo está vacío.";
        }
        if (message != null) {
            swapId = null;
            commands = false;
        } else {
            int restored = indexOf(selectedId);
            if (restored >= 0) selected = restored;
            else commands = false;
            selected = Math.max(0, Math.min(selected, members.size() - 1));
            selectedId = members.get(selected).id;
            if (indexOf(swapId) < 0) swapId = null;
        }
        updateDescription();
        refresh();
    }

    /** Whether the game can take a new party order now. */
    void setCanReorder(boolean value) {
        if (canReorder == value) return;
        canReorder = value;
        if (!value) swapId = null;
        refresh();
    }

    void setPanelFocus(boolean value) {
        if (focused == value) return;
        focused = value;
        refresh();
    }

    /** B: closes the choice or drops the first pick of a swap. Returns false when neither was open. */
    boolean back() {
        if (commands) {
            closeCommands();
            return true;
        }
        return cancelSwap();
    }

    private boolean cancelSwap() {
        if (swapId == null) return false;
        swapId = null;
        play(MenuSounds.CANCEL);
        refresh();
        return true;
    }

    private void closeCommands() {
        commands = false;
        play(MenuSounds.CANCEL);
        updateDescription();
        refresh();
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean accept = key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_BUTTON_X;
        boolean direction = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!accept && !direction) return false;
        if (members.isEmpty()) return true;
        if (commands) {
            if (accept) {
                if (event.getRepeatCount() == 0) runCommand();
            } else if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                int step = key == KeyEvent.KEYCODE_DPAD_UP ? COMMANDS.length - 1 : 1;
                command = (command + step) % COMMANDS.length;
                play(MenuSounds.CURSOR);
                refresh();
            }
            return true;
        }
        if (accept) {
            if (event.getRepeatCount() == 0) choose(selected);
            return true;
        }
        int count = members.size();
        int next = selected;
        // The party screen's moves: left and right step through the party,
        // up and down keep the column.
        if (key == KeyEvent.KEYCODE_DPAD_LEFT) next = (selected + count - 1) % count;
        else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) next = (selected + 1) % count;
        else if (key == KeyEvent.KEYCODE_DPAD_UP) {
            next = selected - 2;
            if (next < 0) {
                next = selected % 2;
                while (next + 2 < count) next += 2;
            }
        } else {
            next = selected + 2;
            if (next >= count) next = selected % 2;
        }
        select(next);
        return true;
    }

    private void select(int index) {
        if (index == selected || index < 0 || index >= members.size()) return;
        selected = index;
        selectedId = members.get(index).id;
        play(MenuSounds.CURSOR);
        updateDescription();
        refresh();
    }

    /** A on a member: the choice of what to do with it, or the second pick of a swap. */
    private void choose(int index) {
        if (swapId != null) {
            swapWith(index);
            return;
        }
        selected = index;
        selectedId = members.get(index).id;
        commands = true;
        command = SUMMARY;
        play(MenuSounds.DECISION);
        updateDescription();
        refresh();
    }

    private void runCommand() {
        if (selected >= members.size()) return;
        commands = false;
        if (command == SUMMARY) {
            play(MenuSounds.DECISION);
            refresh();
            listener.showSummary(selected);
        } else if (command == SWITCH) {
            if (!canReorder || members.size() < 2) {
                play(MenuSounds.BUZZER);
                refresh();
                listener.reorderRefused(members.size() < 2
                        ? "Necesitas dos Pokémon o más para cambiar el orden."
                        : "Podrás cambiar el orden cuando vuelvas a moverte por el mapa.");
                return;
            }
            swapId = members.get(selected).id;
            play(MenuSounds.DECISION);
            refresh();
        } else {
            play(MenuSounds.CANCEL);
            refresh();
        }
        updateDescription();
    }

    /** The second pick of a swap: the two change places and the game is asked for the new order. */
    private void swapWith(int index) {
        int from = indexOf(swapId);
        if (from < 0 || from == index) {
            cancelSwap();
            return;
        }
        swapId = null;
        Collections.swap(members, from, index);
        // The cursor stays where it is, now on the Pokémon that moved there.
        selected = index;
        selectedId = members.get(index).id;
        List<String> order = new ArrayList<>(members.size());
        for (TeamSnapshot.Member member : members) order.add(member.id);
        play(MenuSounds.DECISION);
        updateDescription();
        refresh();
        listener.reorder(Collections.unmodifiableList(order));
    }

    @Override protected boolean dragStart(int x, int y) {
        int index = indexAt(x, y);
        if (index < 0 || message != null) return false;
        if (!canReorder || members.size() < 2) {
            // Swallow the drag, so that lifting the finger elsewhere does not pick another Pokémon.
            play(MenuSounds.BUZZER);
            listener.reorderRefused(members.size() < 2
                    ? "Necesitas dos Pokémon o más para cambiar el orden."
                    : "Podrás cambiar el orden cuando vuelvas a moverte por el mapa.");
            return true;
        }
        swapId = null;
        commands = false;
        dragIndex = index;
        dropIndex = -1;
        dragX = x;
        dragY = y;
        play(MenuSounds.DECISION);
        refresh();
        return true;
    }

    @Override protected void dragMove(int x, int y) {
        if (dragIndex < 0) return;
        dragX = x;
        dragY = y;
        int over = indexAt(x, y);
        int target = over == dragIndex ? -1 : over;
        if (target != dropIndex) {
            dropIndex = target;
            if (target >= 0) play(MenuSounds.CURSOR);
            refresh();
        } else {
            redraw();
        }
    }

    @Override protected void dragEnd(int x, int y, boolean cancelled) {
        if (dragIndex < 0) return;
        int from = dragIndex, to = cancelled ? -1 : dropIndex;
        dragIndex = dropIndex = -1;
        if (to < 0 || from >= members.size() || !canReorder) {
            play(MenuSounds.CANCEL);
            refresh();
            return;
        }
        swapId = members.get(from).id;
        swapWith(to);
    }

    private int indexAt(int x, int y) {
        for (int index = 0; index < members.size(); index++) {
            int[] box = boxes[index];
            if (box != null && x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3]) return index;
        }
        return -1;
    }

    @Override protected boolean tap(int x, int y) {
        if (commands) {
            for (int i = 0; i < commandBoxes.length; i++) {
                int[] box = commandBoxes[i];
                if (box == null || x < box[0] || y < box[1] || x >= box[0] + box[2] || y >= box[1] + box[3]) continue;
                command = i;
                runCommand();
                return true;
            }
            closeCommands();
            return true;
        }
        for (int index = 0; index < members.size(); index++) {
            int[] box = boxes[index];
            if (box == null || x < box[0] || y < box[1] || x >= box[0] + box[2] || y >= box[1] + box[3]) continue;
            if (swapId != null || index == selected) choose(index);
            else select(index);
            return true;
        }
        return false;
    }

    private int indexOf(String id) {
        if (id == null) return -1;
        for (int i = 0; i < members.size(); i++) if (id.equals(members.get(i).id)) return i;
        return -1;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void updateDescription() {
        if (message != null) {
            setContentDescription("Equipo. " + message);
            return;
        }
        TeamSnapshot.Member member = members.get(selected);
        setContentDescription("Equipo. " + name(member) + (member.egg ? "" : ", nivel " + member.level
                + ", " + member.hp + " de " + member.maxHp + " PS")
                + (commands ? ". Elige: " + String.join(", ", COMMANDS) : ""));
    }

    // ---------------------------------------------------------------- animation

    /** Redraws after a change to what the page shows, not only to its icons. */
    private void refresh() {
        layersDirty = true;
        redraw();
    }

    @Override public void artChanged() {
        refresh();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) redraw();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        ticking = false;
        super.onDetachedFromWindow();
    }

    /** Asks for the next frame on the next tick boundary while an icon is moving. */
    private void scheduleTick() {
        if (ticking || message != null || !isShown()) return;
        boolean moving = false;
        for (TeamSnapshot.Member member : members) moving |= !fainted(member);
        if (!moving) return;
        ticking = true;
        postDelayed(tick, TICK - SystemClock.uptimeMillis() % TICK + 1);
    }

    // ------------------------------------------------------------------ drawing

    @Override void themeChanged() {
        layersDirty = true;
        super.themeChanged();
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        Bitmap below = layer(under), above = layer(over);
        if (layersDirty || below != under || above != over) {
            under = below;
            over = above;
            layers(width, height);
            layersDirty = false;
        }
        pixels.layer(under, width, height);
        if (message == null)
            for (int index = 0; index < members.size() && index < 6; index++)
                if (icons[index] != null && index != dragIndex)
                    icon(pixels, members.get(index), index == selected, icons[index][0], icons[index][1]);
        pixels.layer(over, width, height);
        // The Pokémon being dragged follows the finger, over everything.
        if (message == null && dragIndex >= 0 && dragIndex < members.size())
            icon(pixels, members.get(dragIndex), true, dragX, dragY);
        scheduleTick();
    }

    private void layers(int width, int height) {
        under.eraseColor(0);
        over.eraseColor(0);
        Pixels below = pixelsOn(under);
        Pixels above = pixelsOn(over);
        int gridX = Math.max(0, (width - GRID_WIDTH) / 2);
        boolean own = PanelStyle.ownScreens();
        if (own) PanelStyle.paintBackground(below, width, height);
        else below.backdrop(image(PARTY, "bg"), gridX, TOP, width, height, PARTY_BLUE);
        for (int i = 0; i < boxes.length; i++) {
            boxes[i] = null;
            icons[i] = null;
        }
        for (int i = 0; i < commandBoxes.length; i++) commandBoxes[i] = null;
        if (message != null) {
            int boxWidth = Math.min(width - 2 * MARGIN, 400);
            int boxX = (width - boxWidth) / 2;
            boolean dark = PanelStyle.window(above, art, boxX, TOP + 120, boxWidth, 64);
            above.text(PanelStyle.font(art), message, boxX + 12, TOP + 120, boxWidth - 24, 64, Pixels.CENTER,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
            return;
        }
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        for (int index = 0; index < 6; index++) {
            int x = gridX + (index % 2) * PANEL_WIDTH;
            int y = TOP + 16 * (index % 2) + 96 * (index / 2);
            if (index < members.size()) {
                boxes[index] = new int[]{x, y, PANEL_WIDTH, PANEL_HEIGHT};
                icons[index] = new int[]{x + 60, y + 40};
                panel(below, above, font, small, members.get(index), index, x, y);
            } else if (own) {
                PanelStyle.emptyCard(below, x + CARD_INSET, y + CARD_TOP, PANEL_WIDTH - 2 * CARD_INSET, CARD_HEIGHT);
            } else {
                Bitmap blank = image(PARTY, "panel_blank");
                if (blank != null) below.image(blank, x, y);
            }
        }
        int detailY = TOP + GRID_HEIGHT + GAP;
        details(above, font, small, members.get(selected), MARGIN, detailY, width - 2 * MARGIN,
                height - detailY - GAP);
        if (commands) commands(above, font, width - MARGIN - COMMAND_WIDTH, height - GAP);
    }

    /** "Datos / Cambiar / Cancelar" in the player's menu frame at the bottom right, as the game's party screen asks. */
    private void commands(Pixels pixels, Pixels.Font font, int right, int bottom) {
        int boxHeight = 32 + COMMANDS.length * COMMAND_ROW;
        int x = right, y = bottom - boxHeight;
        boolean dark = PanelStyle.window(pixels, art, x, y, COMMAND_WIDTH, boxHeight);
        Bitmap arrow = image(GameFiles.UI, "sel_arrow");
        int textX = x + 16 + (arrow != null ? arrow.getWidth() + 2 : 18);
        boolean switching = canReorder && members.size() > 1;
        for (int i = 0; i < COMMANDS.length; i++) {
            int rowY = y + 16 + i * COMMAND_ROW;
            commandBoxes[i] = new int[]{x, rowY, COMMAND_WIDTH, COMMAND_ROW};
            boolean enabled = i != SWITCH || switching;
            if (i == command) {
                if (arrow != null) pixels.image(arrow, x + 16, rowY + (COMMAND_ROW - arrow.getHeight()) / 2);
                else pixels.text(font, "▶", x + 14, rowY, 18, COMMAND_ROW, Pixels.LEFT,
                        PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
            }
            pixels.text(font, COMMANDS[i], textX, rowY, x + COMMAND_WIDTH - 12 - textX, COMMAND_ROW, Pixels.LEFT,
                    PanelStyle.base(dark, enabled), PanelStyle.shadow(dark, enabled));
        }
    }

    /** One member's panel, laid out exactly as PokemonPartyPanel does. */
    private void panel(Pixels pixels, Pixels above, Pixels.Font font, Pixels.Font small, TeamSnapshot.Member member,
            int index, int x, int y) {
        boolean dragging = dragIndex >= 0;
        // While dragging, the panel under the finger is the chosen one.
        boolean chosen = dragging ? index == dropIndex : index == selected;
        boolean picked = member.id.equals(swapId) || index == dragIndex;
        boolean switching = swapId != null || dragging;
        boolean fainted = fainted(member);
        if (PanelStyle.ownScreens()) {
            ownPanel(pixels, above, font, small, member, x, y, chosen,
                    picked ? PanelStyle.PICKED : fainted ? PanelStyle.FAINTED : -1);
            return;
        }
        String shape = index == 0 ? "panel_round" : "panel_rect";
        String state;
        if (chosen) state = picked ? "_swap_sel2" : switching ? "_swap_sel" : fainted ? "_faint_sel" : "_sel";
        else state = picked ? "_swap" : fainted ? "_faint" : "";
        Bitmap background = image(PARTY, shape + state);
        if (background == null) background = image(PARTY, shape);
        if (background != null) pixels.image(background, x, y);
        else {
            pixels.rect(x + 2, y + 2, PANEL_WIDTH - 4, PANEL_HEIGHT - 4, PanelStyle.surface());
            pixels.outline(x + 2, y + 2, PANEL_WIDTH - 4, PANEL_HEIGHT - 4,
                    chosen ? PanelStyle.cursorColor() : PanelStyle.surfaceBorder());
        }
        if (!member.egg) {
            String hp = picked || chosen && switching ? "_swap" : fainted ? "_faint" : "";
            Bitmap hpBack = image(PARTY, "overlay_hp_back" + hp);
            pixels.image(hpBack != null ? hpBack : image(PARTY, "overlay_hp_back"), x + 96, y + 50);
        }
        Bitmap ball = chosen ? image(PARTY, "icon_ball_sel") : null;
        pixels.image(ball != null ? ball : image(PARTY, "icon_ball"), x + 10, y);
        // The icon goes between the two layers; the rest of the panel lies over it.
        pixels = above;
        if (member.itemId != null) pixels.image(image(PARTY, "icon_item"), x + 62, y + 48);

        pixels.textAt(font, name(member), x + 96, y + 22, Pixels.LEFT, TEXT, TEXT_SHADOW);
        if (member.egg) return;
        Bitmap level = image(PARTY, "overlay_lv");
        if (level != null) pixels.image(level, 0, 0, Math.min(22, level.getWidth()), Math.min(14, level.getHeight()),
                x + 20, y + 70);
        pixels.textAt(small, Integer.toString(member.level), x + 42, y + 68, Pixels.LEFT, TEXT, TEXT_SHADOW);
        if (member.gender == 0)
            pixels.textAt(font, "♂", x + 224, y + 22, Pixels.LEFT, MALE, MALE_SHADOW);
        else if (member.gender == 1)
            pixels.textAt(font, "♀", x + 224, y + 22, Pixels.LEFT, FEMALE, FEMALE_SHADOW);
        pixels.textAt(font, String.format(Locale.ROOT, "% 3d /% 3d", member.hp, member.maxHp), x + 224, y + 66,
                Pixels.RIGHT, TEXT, TEXT_SHADOW);
        if (member.hp > 0 && member.maxHp > 0) {
            Bitmap bar = image(PARTY, "overlay_hp");
            int width = Math.max(1, Math.round(member.hp * HP_BAR_WIDTH / (float) member.maxHp));
            width = Math.round(width / 2f) * 2;
            int zone = member.hp <= member.maxHp / 4 ? 2 : member.hp <= member.maxHp / 2 ? 1 : 0;
            if (bar != null && bar.getHeight() >= (zone + 1) * 8)
                pixels.image(bar, 0, zone * 8, Math.min(width, bar.getWidth()), 8, x + 128, y + 52);
        }
        Bitmap statuses = member.statusIcon >= 0 ? image(GameFiles.UI, "statuses") : null;
        if (statuses != null && statuses.getHeight() >= (member.statusIcon + 1) * STATUS_HEIGHT)
            pixels.image(statuses, 0, member.statusIcon * STATUS_HEIGHT, Math.min(STATUS_WIDTH, statuses.getWidth()),
                    STATUS_HEIGHT, x + 78, y + 68);
        if (member.shiny) {
            Bitmap shiny = image(GameFiles.UI, "shiny");
            if (shiny != null) pixels.image(shiny, 0, 0, Math.min(16, shiny.getWidth()), Math.min(16, shiny.getHeight()),
                    x + 80, y + 48);
        }
    }

    /**
     * A member's card in the theme's own look, for the themes that draw their
     * own screens: the parts where the game's party panel has them, so the
     * icon, the drag and the taps stay where they are.
     */
    private void ownPanel(Pixels below, Pixels above, Pixels.Font font, Pixels.Font small, TeamSnapshot.Member member,
            int x, int y, boolean chosen, int tone) {
        boolean dark = PanelStyle.card(below, x + CARD_INSET, y + CARD_TOP, PANEL_WIDTH - 2 * CARD_INSET, CARD_HEIGHT,
                chosen, tone);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        if (!member.egg) {
            above.text(small, "PS", x + 98, y + 48, 26, 16, Pixels.LEFT, base, shadow);
            PanelStyle.hpBar(below, x + 128, y + 52, HP_BAR_WIDTH, 8, member.hp, member.maxHp);
        }
        Pixels pixels = above;
        if (member.itemId != null) pixels.image(image(PARTY, "icon_item"), x + 62, y + 48);
        pixels.textAt(font, name(member), x + 96, y + 22, Pixels.LEFT, base, shadow);
        if (member.egg) return;
        pixels.textAt(small, "Nv. " + member.level, x + 18, y + 68, Pixels.LEFT, base, shadow);
        boolean flat = shadow == 0;
        if (member.gender == 0)
            pixels.textAt(font, "♂", x + 224, y + 22, Pixels.LEFT, MALE, flat ? 0 : MALE_SHADOW);
        else if (member.gender == 1)
            pixels.textAt(font, "♀", x + 224, y + 22, Pixels.LEFT, FEMALE, flat ? 0 : FEMALE_SHADOW);
        pixels.textAt(small, member.hp + " / " + member.maxHp, x + 232, y + 66, Pixels.RIGHT, base, shadow);
        Bitmap statuses = member.statusIcon >= 0 ? image(GameFiles.UI, "statuses") : null;
        if (statuses != null && statuses.getHeight() >= (member.statusIcon + 1) * STATUS_HEIGHT)
            pixels.image(statuses, 0, member.statusIcon * STATUS_HEIGHT, Math.min(STATUS_WIDTH, statuses.getWidth()),
                    STATUS_HEIGHT, x + 96, y + 68);
        if (member.shiny) {
            Bitmap shiny = image(GameFiles.UI, "shiny");
            if (shiny != null) pixels.image(shiny, 0, 0, Math.min(16, shiny.getWidth()), Math.min(16, shiny.getHeight()),
                    x + 80, y + 48);
        }
    }

    /**
     * The Pokémon's icon centred on (x, y), moving as in the party screen: two
     * frames every quarter second, slower with less HP, still when fainted,
     * and hopping while chosen.
     */
    private void icon(Pixels pixels, TeamSnapshot.Member member, boolean chosen, int x, int y) {
        String[] where = GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet == null) return;
        int size = sheet.getHeight();
        int frames = Math.max(1, sheet.getWidth() / Math.max(1, size));
        int frame = 0;
        if (frames > 1 && !fainted(member)) {
            long duration = ANIMATION;
            if (member.hp <= member.maxHp / 4) duration *= 4;
            else if (member.hp <= member.maxHp / 2) duration *= 2;
            frame = (int) (frames * (SystemClock.uptimeMillis() % duration) / duration);
        }
        int dx = chosen ? 4 : 0;
        int dy = chosen ? (frame >= frames / 2 ? -2 : 6) : 0;
        pixels.image(sheet, frame * size, 0, size, size, x - size / 2 + dx, y - size / 2 + dy);
    }

    /** The chosen member's types, held item and moves, in the player's menu frame. */
    private void details(Pixels pixels, Pixels.Font font, Pixels.Font small, TeamSnapshot.Member member,
            int x, int y, int width, int height) {
        if (height < 48) return;
        boolean dark = PanelStyle.window(pixels, art, x, y, width, height);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int muted = PanelStyle.base(dark, false), mutedShadow = PanelStyle.shadow(dark, false);
        int left = x + 14, top = y + 8;
        int inner = width - 28;
        String hint = hint();
        int hintHeight = hint.isEmpty() ? 0 : 22;
        int body = height - 16 - hintHeight;
        if (!hint.isEmpty())
            pixels.text(small, hint, left, y + height - 8 - hintHeight, inner, hintHeight, Pixels.CENTER,
                    swapId != null ? PanelStyle.cursorColor() : muted, mutedShadow);

        // Left: name, level and species, types, held item.
        int column = Math.min(224, inner / 2 - 8);
        pixels.text(font, name(member), left, top, column, 28, Pixels.LEFT, base, shadow);
        String species = member.species == null || member.species.equals(member.name) ? "" : member.species;
        String line = member.egg ? "" : "Nv. " + member.level + (species.isEmpty() ? "" : "  " + species);
        pixels.text(small, line, left, top + 28, column, 20, Pixels.LEFT, base, shadow);
        Bitmap types = image(GameFiles.UI, "types");
        int typeY = top + 52;
        for (int i = 0; i < member.types.size() && !member.egg; i++) {
            int typeX = left + (i % 2) * (TYPE_WIDTH + 4);
            int rowY = typeY + (i / 2) * (TYPE_HEIGHT + 4);
            int row = i < member.typeIcons.size() ? member.typeIcons.get(i) : -1;
            if (rowY + TYPE_HEIGHT > top + body) break;
            if (types != null && row >= 0 && types.getHeight() >= (row + 1) * TYPE_HEIGHT)
                pixels.image(types, 0, row * TYPE_HEIGHT, Math.min(TYPE_WIDTH, types.getWidth()), TYPE_HEIGHT, typeX, rowY);
            else
                pixels.text(small, member.types.get(i), typeX, rowY, TYPE_WIDTH, TYPE_HEIGHT, Pixels.LEFT, base, shadow);
        }
        int typeRows = member.egg ? 0 : (Math.min(member.types.size(), 4) + 1) / 2;
        int itemY = typeY + Math.max(1, typeRows) * (TYPE_HEIGHT + 4) + 2;
        Bitmap item = member.itemId == null ? null : image(GameFiles.ITEMS, member.itemId);
        if (member.item != null && itemY + 24 <= top + body) {
            int textLeft = left;
            int rowHeight = 24;
            if (item != null && itemY + item.getHeight() <= top + body) {
                rowHeight = item.getHeight();
                pixels.image(item, left, itemY);
                textLeft = left + item.getWidth() + 4;
            }
            pixels.text(small, member.item, textLeft, itemY, left + column - textLeft, rowHeight, Pixels.LEFT,
                    base, shadow);
        } else if (!member.egg && itemY + 24 <= top + body) {
            pixels.text(small, "Sin objeto", left, itemY, column, 24, Pixels.LEFT, muted, mutedShadow);
        }

        // Right: the moves, with their type and PP; the command box takes their place while it is open.
        int movesLeft = left + column + 12;
        int movesWidth = left + inner - movesLeft;
        if (member.egg || movesWidth < 120 || commands) return;
        int rows = 4;
        int rowHeight = Math.min(36, body / rows);
        if (member.moves.isEmpty()) {
            pixels.text(font, "Sin movimientos", movesLeft, top, movesWidth, rowHeight, Pixels.LEFT, muted, mutedShadow);
            return;
        }
        int ppWidth = 82;
        for (int i = 0; i < rows && i < member.moves.size(); i++) {
            TeamSnapshot.Move move = member.moves.get(i);
            int rowY = top + i * rowHeight;
            int nameLeft = movesLeft;
            if (types != null && move.typeIcon >= 0 && types.getHeight() >= (move.typeIcon + 1) * TYPE_HEIGHT
                    && rowHeight >= TYPE_HEIGHT) {
                pixels.image(types, 0, move.typeIcon * TYPE_HEIGHT, Math.min(TYPE_WIDTH, types.getWidth()), TYPE_HEIGHT,
                        movesLeft, rowY + (rowHeight - TYPE_HEIGHT) / 2);
                nameLeft = movesLeft + TYPE_WIDTH + 6;
            }
            pixels.text(font, move.name, nameLeft, rowY, movesLeft + movesWidth - ppWidth - 4 - nameLeft, rowHeight,
                    Pixels.LEFT, base, shadow);
            int level = move.pp <= 0 ? 3 : move.pp * 4 <= move.maxPp ? 2 : move.pp * 2 <= move.maxPp ? 1 : 0;
            pixels.text(small, "PP " + move.pp + "/" + move.maxPp, movesLeft + movesWidth - ppWidth, rowY, ppWidth,
                    rowHeight, Pixels.RIGHT, level == 0 ? base : PP_BASE[level], level == 0 ? shadow : PP_SHADOW[level]);
        }
    }

    private String hint() {
        if (dragIndex >= 0) return "Suéltalo sobre otro Pokémon para cambiarlos";
        if (swapId != null) return "Elige con quién cambiarlo · B: cancelar";
        if (commands) return "¿Qué hacer con " + name(members.get(selected)) + "?";
        return canReorder && members.size() > 1 ? "A: datos y cambiar · o arrástralo" : "A: ver datos";
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }

    private static boolean fainted(TeamSnapshot.Member member) {
        return !member.egg && member.hp <= 0;
    }

    private static String name(TeamSnapshot.Member member) {
        if (member.name != null && !member.name.trim().isEmpty()) return member.name.trim();
        if (member.species != null && !member.species.trim().isEmpty()) return member.species.trim();
        return member.egg ? "Huevo" : "Pokémon";
    }
}
