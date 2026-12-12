// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Datos: a party member's summary as Añil's summary screen ([SV] Summary
 * Screen with Enhanced Pokémon UI) lays it out, page by page, on the game's
 * own backgrounds and at the game's coordinates: Información, Notas,
 * Estadísticas with the IV stars, EV/IV and Movimientos with each move's
 * details. Below the game's screen, the item's or ability's description and
 * what the keys do. It only reads: nothing here changes the Pokémon.
 */
final class SummaryPage extends PixelView {
    interface Listener {
        /** Show the summary of the party member in {@code slot}. */
        void showMember(int slot);

        void close();
    }

    static final String SUMMARY = GameFiles.UI + "/Summary";
    static final String ENHANCED = GameFiles.PLUGINS + "/Enhanced Pokemon UI";
    private static final int SCREEN_WIDTH = 512, SCREEN_HEIGHT = 384, TOP = 2, MARGIN = 6, GAP = 4;
    private static final int INFO = 0, MEMO = 1, SKILLS = 2, ALLSTATS = 3, MOVES = 4;
    private static final String[] PAGE_NAMES = {"info", "memo", "skills", "allstats", "moves"};
    private static String pageTitle(int page) {
        switch (page) {
            case INFO: return Lang.t("Información", "Info");
            case MEMO: return memoTitle();
            case MOVES: return Lang.t("Movimientos", "Moves");
            default: return Lang.t("Estadísticas", "Stats");
        }
    }

    private static String memoTitle() {
        return Lang.t("Notas Entrenador", "Trainer Memo");
    }
    private static final int PAGE_ICON = 28, PAGE_ICONS_X = 216;
    // [SV] Summary Screen's colours.
    private static final int WHITE = Color.rgb(248, 248, 248), WHITE_SHADOW = Color.rgb(74, 112, 175);
    private static final int GOLD = Color.rgb(246, 198, 6), GOLD_SHADOW = Color.rgb(74, 97, 103);
    private static final int BLUE = Color.rgb(108, 168, 216), BLUE_SHADOW = Color.rgb(32, 88, 165);
    private static final int RAISED = Color.rgb(228, 66, 66), RAISED_SHADOW = Color.rgb(68, 57, 121);
    private static final int LOWERED = Color.rgb(102, 178, 255), LOWERED_SHADOW = Color.rgb(18, 73, 176);
    private static final int MALE = Color.rgb(60, 120, 252), MALE_SHADOW = Color.rgb(18, 73, 176);
    private static final int GREY = Color.rgb(64, 64, 64), GREY_SHADOW = Color.rgb(162, 162, 162);
    private static final int[] PP_BASE = {WHITE, GOLD, Color.rgb(246, 136, 32), Color.rgb(246, 72, 72)};
    private static final int[] PP_SHADOW = {WHITE_SHADOW, GOLD_SHADOW, Color.rgb(74, 80, 111), Color.rgb(74, 60, 123)};
    private static final int STATUS_WIDTH = 44, STATUS_HEIGHT = 16, MINI = 24, TYPE_WIDTH = 64, TYPE_HEIGHT = 28;
    /** The hexagons' vertices, from the top clockwise, as stat indexes (HP, Sp. Atk, Sp. Def, Speed, Defense, Attack). */
    private static final int[] HEXAGON = {0, 3, 4, 5, 2, 1};
    private static final int STAT_FILL = Color.argb(191, 72, 204, 240), BASE_FILL = Color.argb(191, 210, 255, 168);
    // Where each statistic's name, value and IV stars go on Estadísticas: HP, Atk, Def, SpA, SpD, Spe.
    private static final int[][] STAT_LABEL = {{364, 44}, {310, 102}, {310, 162}, {416, 102}, {416, 162}, {364, 220}};
    private static final int[] STAT_ALIGN = {Pixels.CENTER, Pixels.RIGHT, Pixels.RIGHT, Pixels.LEFT, Pixels.LEFT,
            Pixels.CENTER};
    private static String[] statNames() {
        return new String[]{Lang.t("PS", "HP"), Lang.t("Ataque", "Attack"), Lang.t("Defensa", "Defense"),
                Lang.t("At. Esp.", "Sp. Atk"), Lang.t("Def. Esp.", "Sp. Def"), Lang.t("Velocidad", "Speed")};
    }
    private static final int[][] STARS = {{412, 72}, {252, 130}, {252, 190}, {458, 130}, {458, 190}, {388, 248}};
    private static final int MOVE_ROW = 64;
    /** Notas is formatted text: two pixels higher than positioned text, wrapped at 274. */
    private static final int MEMO_RISE = 2, MEMO_WIDTH = 274, EGG_WIDTH = 268;
    /** The summary's key buttons: rows of 28 (0 use, 1 back, 2 special), "Detalles" on the back one. */
    private static final int BUTTON_ROW = 28, BUTTON_WIDTH = 154;

    private final Listener listener;
    private final List<int[]> pageBoxes = new ArrayList<>();
    private final List<int[]> moveBoxes = new ArrayList<>();
    /** The party strip's icons ({x, y, width, height, slot}) and its two arrows. */
    private final List<int[]> partyBoxes = new ArrayList<>();
    private boolean iconTicking;
    private final Runnable iconTick = () -> {
        iconTicking = false;
        redraw();
    };
    private final int[][] stripBoxes = new int[3][];
    private MenuSounds sounds;
    private SummaryState state;
    private List<TeamSnapshot.Member> party = new ArrayList<>();
    private boolean connected = true;
    private int slot;
    private int page = INFO;
    /** The chosen move while its details are shown, or -1. */
    private int move = -1;
    private Bitmap hexagon;

    SummaryPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Datos", "Summary"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    /** Opens on the given party member, at the first page. */
    void open(int value) {
        slot = value;
        page = INFO;
        move = -1;
        redraw();
    }

    int slot() {
        return slot;
    }

    void render(SummaryState next, List<TeamSnapshot.Member> members, boolean connected) {
        party = members == null ? new ArrayList<>() : members;
        this.connected = connected;
        state = next != null && next.slot == slot ? next : null;
        if (state != null && state.egg) page = MEMO;
        if (state == null || page != MOVES || move >= state.moves.size()) move = -1;
        describe();
        redraw();
    }

    /** B: leaves a move's details, or the summary. */
    boolean back() {
        if (move >= 0) {
            move = -1;
            play(MenuSounds.CANCEL);
            redraw();
            return true;
        }
        play(MenuSounds.CANCEL);
        listener.close();
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean first = event.getRepeatCount() == 0;
        boolean accept = key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER;
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (move < 0) turnPage(key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            int step = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            if (move >= 0 && state != null) {
                int count = state.moves.size();
                if (count > 1 && (first || (move + step >= 0 && move + step < count))) {
                    move = (move + step + count) % count;
                    play(MenuSounds.CURSOR);
                    describe();
                    redraw();
                }
            } else if (first) {
                changeMember(step);
            }
            return true;
        }
        if (accept) {
            if (first && move < 0 && page == MOVES && state != null && !state.moves.isEmpty()) {
                move = 0;
                play(MenuSounds.DECISION);
                describe();
                redraw();
            }
            return true;
        }
        return false;
    }

    private void turnPage(int step) {
        if (state == null || state.egg) return;
        page = (page + step + PAGE_NAMES.length) % PAGE_NAMES.length;
        play(MenuSounds.CURSOR);
        describe();
        redraw();
    }

    private void changeMember(int step) {
        int count = party.size();
        if (count < 2) return;
        jumpTo((slot + step + count) % count);
    }

    private void jumpTo(int index) {
        slot = index;
        move = -1;
        state = null;
        play(MenuSounds.CURSOR);
        listener.showMember(slot);
        redraw();
    }

    @Override protected boolean tap(int x, int y) {
        for (int[] box : partyBoxes) {
            if (!inside(box, x, y)) continue;
            if (box[4] == -1) changeMember(-1);
            else if (box[4] == -2) changeMember(1);
            else if (box[4] != slot) jumpTo(box[4]);
            return true;
        }
        for (int i = 0; i < pageBoxes.size(); i++) {
            if (!inside(pageBoxes.get(i), x, y)) continue;
            if (state != null && !state.egg && i != page) {
                page = i;
                move = -1;
                play(MenuSounds.CURSOR);
                describe();
                redraw();
            }
            return true;
        }
        for (int i = 0; i < moveBoxes.size(); i++) {
            if (!inside(moveBoxes.get(i), x, y)) continue;
            if (move != i) {
                play(move < 0 ? MenuSounds.DECISION : MenuSounds.CURSOR);
                move = i;
                describe();
                redraw();
            }
            return true;
        }
        if (stripBoxes[0] != null && inside(stripBoxes[0], x, y)) { changeMember(-1); return true; }
        if (stripBoxes[1] != null && inside(stripBoxes[1], x, y)) { changeMember(1); return true; }
        if (stripBoxes[2] != null && inside(stripBoxes[2], x, y)) return back();
        return false;
    }

    private static boolean inside(int[] box, int x, int y) {
        return box != null && x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3];
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (state == null) {
            setContentDescription(Lang.t("Datos. Cargando…", "Summary. Loading…"));
            return;
        }
        String where = state.egg ? Lang.t("Notas", "Memo") : pageTitle(page);
        setContentDescription(Lang.t("Datos de ", "Summary of ") + state.name + ". " + where);
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        pageBoxes.clear();
        moveBoxes.clear();
        int x0 = Math.max(0, (width - SCREEN_WIDTH) / 2), y0 = TOP;
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        SummaryState s = connected ? state : null;
        boolean detail = s != null && page == MOVES && move >= 0;
        String background = s == null ? "bg_info" : s.egg ? "bg_egg" : detail ? "bg_movedetail" : "bg_" + PAGE_NAMES[page];
        Bitmap bg = image(SUMMARY, background);
        if (bg != null) pixels.image(bg, x0, y0);
        else pixels.rect(x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT, PanelStyle.SURFACE);
        if (s == null) {
            pixels.text(font, connected ? Lang.t("Cargando…", "Loading…") : Lang.t("En pausa", "Paused"), x0, y0 + 160,
                    SCREEN_WIDTH, 40, Pixels.CENTER, WHITE, WHITE_SHADOW);
            strip(pixels, small, width, height, y0, null);
            return;
        }
        pageIcons(pixels, x0, y0, s);
        pixels.textAt(font, s.egg ? memoTitle() : pageTitle(page), x0 + 14, y0 + 6, Pixels.LEFT, WHITE,
                WHITE_SHADOW);
        if (!detail) common(pixels, font, x0, y0, s);
        if (s.egg) egg(pixels, font, x0, y0, s);
        else if (detail) moveDetail(pixels, font, x0, y0, s);
        else if (page == INFO) info(pixels, font, x0, y0, s);
        else if (page == MEMO) memo(pixels, font, x0, y0, s);
        else if (page == SKILLS) skills(pixels, font, x0, y0, s, false);
        else if (page == ALLSTATS) skills(pixels, font, x0, y0, s, true);
        else moves(pixels, font, x0, y0, s);
        if (!s.egg && page != INFO && !detail) markings(pixels, x0, y0, s);
        if (!detail) partyStrip(pixels, x0, y0);
        strip(pixels, small, width, height, y0, s);
    }

    // The party strip's pieces: icon_party holds ▲, a dot and ▼, 20 x 20 each.
    private static final int STRIP_ROOM = 220, BIG = 64, SMALL = 32, DOT = 20, ICON_TICK = 125;

    /**
     * The strip under the sprite: the shown member in a big panel, its
     * nearest neighbours in small ones and the rest as dots, up to five, with
     * the arrows at both ends. Earlier members sit higher than later ones.
     */
    private void partyStrip(Pixels pixels, int x0, int y0) {
        partyBoxes.clear();
        int count = party.size();
        if (count == 0 || slot >= count) return;
        List<Integer> shown = new ArrayList<>();
        shown.add(slot);
        for (int d = 1; shown.size() < 5 && (slot - d >= 0 || slot + d < count); d++) {
            if (slot - d >= 0 && shown.size() < 5) shown.add(slot - d);
            if (slot + d < count && shown.size() < 5) shown.add(slot + d);
        }
        java.util.Collections.sort(shown);
        int near = slot == 0 || slot == count - 1 ? 2 : 1;
        int total = 2 * (shown.size() - 1);
        for (int index : shown) total += index == slot ? BIG : Math.abs(index - slot) <= near ? SMALL : DOT;
        Bitmap marks = image(SUMMARY, "icon_party");
        Bitmap bigPanel = image(SUMMARY, "party_panel_big"), smallPanel = image(SUMMARY, "party_panel_small");
        int x = (STRIP_ROOM - total) / 2;
        if (marks != null) pixels.image(marks, 0, 0, DOT, DOT, x0 + x - 20, y0 + 338);
        partyBoxes.add(new int[]{x0 + x - 24, y0 + 330, 26, 32, -1});
        boolean moving = false;
        for (int index : shown) {
            boolean before = index < slot;
            TeamSnapshot.Member member = party.get(index);
            if (index == slot) {
                if (bigPanel != null) pixels.image(bigPanel, x0 + x, y0 + 328);
                moving |= partyIcon(pixels, member, x0 + x + 32, y0 + 364, false);
                x += BIG + 2;
            } else if (Math.abs(index - slot) <= near) {
                int panelY = before ? 332 : 348;
                if (smallPanel != null) pixels.image(smallPanel, x0 + x, y0 + panelY);
                moving |= partyIcon(pixels, member, x0 + x + 16, y0 + panelY + 19, true);
                partyBoxes.add(new int[]{x0 + x, y0 + panelY, SMALL, SMALL, index});
                x += SMALL + 2;
            } else {
                int dotY = before ? 338 : 354;
                if (marks != null) pixels.image(marks, DOT, 0, DOT, DOT, x0 + x, y0 + dotY);
                partyBoxes.add(new int[]{x0 + x, y0 + dotY - 4, DOT, DOT + 8, index});
                x += DOT + 2;
            }
        }
        if (marks != null) pixels.image(marks, 2 * DOT, 0, DOT, DOT, x0 + x - 2, y0 + 354);
        partyBoxes.add(new int[]{x0 + x - 4, y0 + 346, 26, 32, -2});
        if (moving && !iconTicking && isShown()) {
            iconTicking = true;
            postDelayed(iconTick, ICON_TICK - android.os.SystemClock.uptimeMillis() % ICON_TICK + 1);
        }
    }

    /**
     * A party icon with its origin where the game puts it (the middle of its
     * width, five eighths down), at full or half size, moving as in the game:
     * two frames every quarter second, slower with less HP, still when
     * fainted. Returns whether it moves.
     */
    private boolean partyIcon(Pixels pixels, TeamSnapshot.Member member, int x, int y, boolean half) {
        String[] where = GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet == null) return false;
        int size = sheet.getHeight();
        int frames = Math.max(1, sheet.getWidth() / Math.max(1, size));
        boolean moving = frames > 1 && (member.egg || member.hp > 0);
        int frame = 0;
        if (moving) {
            long duration = 250;
            if (!member.egg && member.hp <= member.maxHp / 4) duration *= 4;
            else if (!member.egg && member.hp <= member.maxHp / 2) duration *= 2;
            frame = (int) (frames * (android.os.SystemClock.uptimeMillis() % duration) / duration);
        }
        if (half) pixels.stretch(sheet, frame * size, 0, size, size, x - size / 4, y - size * 5 / 16, size / 2, size / 2);
        else pixels.image(sheet, frame * size, 0, size, size, x - size / 2, y - size * 5 / 8);
        return moving;
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(iconTick);
        iconTicking = false;
        super.onDetachedFromWindow();
    }

    /** One icon per page, centred right of the title; the current one lit. */
    private void pageIcons(Pixels pixels, int x0, int y0, SummaryState s) {
        int count = s.egg ? 1 : PAGE_NAMES.length;
        int left = PAGE_ICONS_X + (SCREEN_WIDTH - PAGE_ICONS_X + 4) / 2 - count * 16;
        for (int i = 0; i < count; i++) {
            Bitmap icon = image(SUMMARY, "page_" + (s.egg ? "egg" : PAGE_NAMES[i]));
            int x = x0 + left + i * (PAGE_ICON + 4), y = y0 + 2;
            boolean lit = s.egg || i == page;
            if (icon != null) pixels.image(icon, lit ? PAGE_ICON : 0, 0, PAGE_ICON, PAGE_ICON, x, y);
            pageBoxes.add(new int[]{x - 2, y, PAGE_ICON + 4, PAGE_ICON + 6});
        }
    }

    /** What every page shows: the big sprite, the ball, the nickname, level, gender, status and types. */
    private void common(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        frontSprite(pixels, s.sprite, x0 + 110, y0 + 166, 192);
        pixels.image(ball(s), x0 + 8, y0 + 262);
        pixels.textAt(font, s.name, x0 + 42, y0 + 268, Pixels.LEFT, WHITE, WHITE_SHADOW);
        if (s.egg) return;
        Bitmap statuses = s.statusIcon >= 0 ? image(GameFiles.UI, "statuses") : null;
        if (statuses != null && statuses.getHeight() >= (s.statusIcon + 1) * STATUS_HEIGHT)
            pixels.image(statuses, 0, s.statusIcon * STATUS_HEIGHT, STATUS_WIDTH, STATUS_HEIGHT, x0 + 10, y0 + 44);
        if (s.pokerusCured) pixels.image(image(SUMMARY, "icon_pokerus"), x0 + (s.statusIcon >= 0 ? 58 : 10), y0 + 42);
        if (s.shiny) {
            Bitmap shiny = s.superShiny ? image(SUMMARY, "icon_super_shiny") : null;
            pixels.image(shiny != null ? shiny : image(SUMMARY, "icon_shiny"), x0 + 182, y0 + 40);
        }
        digits(pixels, s.level, x0 + 36, y0 + 306);
        Bitmap genders = image(SUMMARY, "icon_genders");
        if (genders != null && s.gender < 2)
            pixels.image(genders, s.gender * 22, 0, 22, genders.getHeight(), x0 + 188, y0 + 266);
        Bitmap mini = image(GameFiles.UI, "types_mini");
        int count = Math.min(2, s.types.size());
        for (int i = 0; i < count; i++)
            miniType(pixels, mini, s.types.get(i), x0 + (count == 1 ? 186 : 158 + 28 * i), y0 + 298);
        leaves(pixels, x0, y0, s);
    }

    private Bitmap ball(SummaryState s) {
        Bitmap ball = s.ball == null ? null : image(SUMMARY, "icon_ball_" + s.ball);
        return ball != null ? ball : image(SUMMARY, "icon_ball_POKEBALL");
    }

    /** A number in the summary's own digits (icon_numbers: 16 pixels a digit). */
    private void digits(Pixels pixels, int value, int x, int y) {
        Bitmap numbers = image(SUMMARY, "icon_numbers");
        if (numbers == null) return;
        String text = Integer.toString(Math.max(0, value));
        for (int i = 0; i < text.length(); i++)
            pixels.image(numbers, (text.charAt(i) - '0') * 16, 0, 16, numbers.getHeight(), x + i * 16, y);
    }

    private static void miniType(Pixels pixels, Bitmap mini, int row, int x, int y) {
        if (mini != null && row >= 0 && mini.getWidth() >= (row + 1) * MINI)
            pixels.image(mini, row * MINI, 0, MINI, MINI, x, y);
    }

    private void type(Pixels pixels, int row, int x, int y) {
        Bitmap types = image(GameFiles.UI, "types");
        if (types != null && row >= 0 && types.getHeight() >= (row + 1) * TYPE_HEIGHT)
            pixels.image(types, 0, row * TYPE_HEIGHT, Math.min(TYPE_WIDTH, types.getWidth()), TYPE_HEIGHT, x, y);
    }

    /** Enhanced Pokémon UI's shiny leaves, one every ten pixels leftwards, or the crown for all six. */
    private void leaves(Pixels pixels, int x0, int y0, SummaryState s) {
        if (s.shinyLeaf <= 0) return;
        if (s.shinyLeaf >= 6) {
            pixels.image(image(ENHANCED, "leaf_crown"), x0 + 195 - 18, y0 + 244 - 3);
            return;
        }
        Bitmap leaf = image(ENHANCED, "leaf");
        for (int i = 0; i < s.shinyLeaf; i++) pixels.image(leaf, x0 + 195 - i * 10, y0 + 244);
    }

    private void markings(Pixels pixels, int x0, int y0, SummaryState s) {
        Bitmap marks = image(SUMMARY, "markings");
        if (marks == null) return;
        for (int i = 0; i < 6; i++) {
            int mark = i < s.markings.size() ? s.markings.get(i) : 0;
            int row = Math.min(mark, marks.getHeight() / 22 - 1);
            pixels.image(marks, i * 22, Math.max(0, row) * 22, 22, 22, x0 + 352 + 26 * i, y0 + 354);
        }
    }

    // ---------------------------------------------------------------- pages

    private void info(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        label(pixels, font, Lang.t("Especie", "Species"), x0 + 222, y0 + 44);
        value(pixels, font, s.species, x0 + 352, y0 + 44, Pixels.LEFT);
        label(pixels, font, Lang.t("Tipo", "Type"), x0 + 222, y0 + 76);
        for (int i = 0; i < Math.min(2, s.types.size()); i++) type(pixels, s.types.get(i), x0 + 352 + 68 * i, y0 + 74);
        label(pixels, font, Lang.t("EO", "OT"), x0 + 222, y0 + 108);
        boolean loan = s.owner == null || s.owner.isEmpty();
        int ownerBase = s.ownerGender == 0 ? MALE : s.ownerGender == 1 ? RAISED : WHITE;
        int ownerShadow = s.ownerGender == 0 ? MALE_SHADOW : s.ownerGender == 1 ? RAISED_SHADOW : WHITE_SHADOW;
        pixels.textAt(font, loan ? Lang.t("PRÉSTAMO", "LOAN") : s.owner, x0 + 352, y0 + 108, Pixels.LEFT, ownerBase,
                ownerShadow);
        label(pixels, font, "ID No.", x0 + 222, y0 + 140);
        value(pixels, font, loan ? "?????" : String.format(Locale.ROOT, "%05d", s.ownerId), x0 + 352, y0 + 140,
                Pixels.LEFT);
        if (s.shadow) {
            pixels.image(image(SUMMARY, "overlay_shadow"), x0 + 220, y0 + 168);
        } else {
            label(pixels, font, Lang.t("Puntos Exp.", "Exp. Points"), x0 + 222, y0 + 172);
            value(pixels, font, grouped(s.exp), x0 + 504, y0 + 172, Pixels.RIGHT);
            if (s.nextExp >= 0) {
                value(pixels, font, Lang.t("Siguiente Nv.: ", "To next Lv.: ") + grouped(s.nextExp), x0 + 504, y0 + 220,
                        Pixels.RIGHT);
                Bitmap bar = image(SUMMARY, "overlay_exp");
                int width = Math.round(s.expFraction * 144 / 1000f / 2f) * 2;
                if (bar != null && width > 0)
                    pixels.image(bar, 0, 0, Math.min(width, bar.getWidth()), bar.getHeight(), x0 + 356, y0 + 206);
            }
        }
        label(pixels, font, Lang.t("Objeto Equipado", "Held Item"), x0 + 222, y0 + 254);
        value(pixels, font, s.item == null ? Lang.t("Ninguno", "None") : s.item, x0 + 222, y0 + 286, Pixels.LEFT);
        if (s.item != null) details(pixels, font, x0 + 286, y0 + 314);
        if (s.itemId != null) {
            Bitmap icon = image(GameFiles.ITEMS, s.itemId);
            if (icon != null) pixels.image(icon, x0 + 480 - icon.getWidth() / 2, y0 + 280 - icon.getHeight() / 2);
        }
        if (!s.shadow) {
            Bitmap meter = image(ENHANCED, "happy_meter");
            if (meter != null) {
                int half = meter.getHeight() / 2;
                pixels.image(meter, 0, 0, meter.getWidth(), half, x0 + 230, y0 + 352);
                int full = s.happiness * meter.getWidth() / 254 / 2 * 2;
                if (full > 0) pixels.image(meter, 0, half, Math.min(full, meter.getWidth()), half, x0 + 230, y0 + 352);
            }
            label(pixels, font, s.happiness + "/255", x0 + 340, y0 + 354);
        }
    }

    /**
     * Notas: two headings and, under each, a block the game writes as
     * formatted text, which sits two pixels higher than positioned text.
     */
    private void memo(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        int top = y0 - MEMO_RISE;
        label(pixels, font, Lang.t("Encuentro", "Met"), x0 + 226, y0 + 44);
        meeting(pixels, font, x0 + 226, top + 80, MEMO_WIDTH, s);
        label(pixels, font, Lang.t("Características", "Characteristics"), x0 + 226, y0 + 234);
        int y = top + 270;
        if (s.hideNature || s.nature == null) {
            value(pixels, font, "--", x0 + 226, y, Pixels.LEFT);
            return;
        }
        // "Naturaleza Firme." in Spanish, "Adamant nature." in English: the nature in blue either way.
        String before = Lang.t("Naturaleza ", ""), after = Lang.t(".", " nature.");
        value(pixels, font, before, x0 + 226, y, Pixels.LEFT);
        int left = x0 + 226 + pixels.measure(font, before);
        pixels.textAt(font, s.nature, left, y, Pixels.LEFT, BLUE, BLUE_SHADOW);
        value(pixels, font, after, left + pixels.measure(font, s.nature), y, Pixels.LEFT);
        if (s.characteristic != null) value(pixels, font, s.characteristic, x0 + 226, y + 32, Pixels.LEFT);
    }

    /**
     * Where, how and when the Pokémon was met, line after line from (x, y)
     * and wrapped at {@code width}, as the notes page writes it: the place in
     * blue, then how and when; for one hatched from an egg, also the place
     * and date it hatched.
     */
    private void meeting(Pixels pixels, Pixels.Font font, int x, int y, int width, SummaryState s) {
        List<String> lines = new ArrayList<>();
        List<Boolean> blue = new ArrayList<>();
        lines.add(s.metMap == null ? Lang.t("Lugar lejano", "Faraway place") : s.metMap);
        blue.add(true);
        String how = null;
        if (s.egg || s.metMethod == 1) how = Lang.t("Huevo recibido", "Egg received");
        else if (s.metMethod == 0) how = Lang.t("Encontrado con Nv. ", "Met at Lv. ") + s.metLevel;
        else if (s.metMethod == 2) how = Lang.t("Intercambiado a Nv. ", "Traded at Lv. ") + s.metLevel;
        else if (s.metMethod == 4) how = Lang.t("Encuentro fatídico a Nv. ", "Fateful encounter at Lv. ") + s.metLevel;
        if (how != null) {
            how += s.metDate != null ? Lang.t(" el ", " on ") + s.metDate + "." : ".";
            for (String line : pixels.wrap(font, how, width, 2)) { lines.add(line); blue.add(false); }
        }
        if (!s.egg && (s.hatchMap != null || s.hatchDate != null)) {
            lines.add(s.hatchMap == null ? Lang.t("Lugar lejano", "Faraway place") : s.hatchMap);
            blue.add(true);
            String hatched = s.hatchDate != null ? Lang.t("Huevo eclosionado el ",
                    "Egg hatched on ") + s.hatchDate + "." : Lang.t("Huevo eclosionado.", "Egg hatched.");
            for (String line : pixels.wrap(font, hatched, width, 2)) { lines.add(line); blue.add(false); }
        }
        // The block ends where the next heading starts.
        for (int i = 0; i < lines.size() && i < 5; i++) {
            if (blue.get(i)) pixels.textAt(font, lines.get(i), x, y + 32 * i, Pixels.LEFT, BLUE, BLUE_SHADOW);
            else value(pixels, font, lines.get(i), x, y + 32 * i, Pixels.LEFT);
        }
    }

    /** An egg's notes: its blocks start a little further right and wrap a little sooner. */
    private void egg(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        int top = y0 - MEMO_RISE;
        label(pixels, font, Lang.t("Encuentro", "Met"), x0 + 226, y0 + 44);
        meeting(pixels, font, x0 + 232, top + 80, EGG_WIDTH, s);
        label(pixels, font, Lang.t("\"El Observador de Huevos\"", "\"The Egg Watch\""), x0 + 226, y0 + 234);
        List<String> lines = pixels.wrap(font,
                Lang.f("Faltan %d pasos para que el huevo eclosione.", "%d steps left before the Egg hatches.",
                s.eggSteps), EGG_WIDTH, 3);
        for (int i = 0; i < lines.size(); i++) value(pixels, font, lines.get(i), x0 + 232, top + 270 + 32 * i, Pixels.LEFT);
    }

    /** Estadísticas (the stats and the IV stars) or, with {@code evIv}, EV/IV, with the two hexagons. */
    private void skills(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s, boolean evIv) {
        hexagons(pixels, x0 + 362, y0 + 154, s, evIv ? 255 : 300, evIv ? 26 : 30);
        for (int i = 0; i < 6; i++) {
            int[] at = STAT_LABEL[i];
            int base = GOLD, shadow = GOLD_SHADOW;
            if (!s.hideNature && i == s.natureUp) { base = RAISED; shadow = RAISED_SHADOW; }
            else if (!s.hideNature && i == s.natureDown) { base = LOWERED; shadow = LOWERED_SHADOW; }
            pixels.textAt(font, statNames()[i], x0 + at[0], y0 + at[1], STAT_ALIGN[i], base, shadow);
            String number = evIv ? s.ev[i] + "/" + s.iv[i] : i == 0 ? s.hp + "/" + s.stats[0] : Integer.toString(s.stats[i]);
            value(pixels, font, number, x0 + at[0], y0 + at[1] + 26, STAT_ALIGN[i]);
        }
        value(pixels, font, evIv ? "EV/IV" : Lang.t("Estad.", "Stats"), x0 + 468, y0 + 44, Pixels.CENTER);
        if (evIv) {
            int total = 0;
            for (int value : s.ev) total += value;
            label(pixels, font, Lang.t("EVs totales", "Total EVs"), x0 + 222, y0 + 280);
            value(pixels, font, total + "/510", x0 + 504, y0 + 280, Pixels.RIGHT);
            label(pixels, font, Lang.t("Poder Oculto", "Hidden Power"), x0 + 222, y0 + 308);
            type(pixels, s.hiddenPower, x0 + 428, y0 + 305);
            return;
        }
        Bitmap ratings = image(ENHANCED, "iv_ratings");
        if (ratings != null)
            for (int i = 0; i < 6; i++) {
                int iv = s.iv[i];
                int star = iv >= 31 ? 5 : iv == 30 ? 4 : iv >= 25 ? 3 : iv >= 16 ? 2 : iv >= 1 ? 1 : 0;
                pixels.image(ratings, star * 16, 0, 16, 16, x0 + STARS[i][0], y0 + STARS[i][1]);
            }
        label(pixels, font, Lang.t("Habilidad", "Ability"), x0 + 222, y0 + 280);
        if (s.ability != null) value(pixels, font, s.ability, x0 + 322, y0 + 280, Pixels.LEFT);
        if (s.ability != null) details(pixels, font, x0 + 286, y0 + 308);
    }

    /** The "Detalles" button the game draws where a description can be opened. */
    private void details(Pixels pixels, Pixels.Font font, int x, int y) {
        Bitmap buttons = image(SUMMARY, "button_desc");
        if (buttons == null || buttons.getHeight() < 2 * BUTTON_ROW) return;
        pixels.image(buttons, 0, BUTTON_ROW, Math.min(BUTTON_WIDTH, buttons.getWidth()), BUTTON_ROW, x, y);
        value(pixels, font, Lang.t("Detalles", "Details"), x + 92, y + 4, Pixels.CENTER);
    }

    /**
     * The two hexagons of Marin's Better Bitmaps as the game draws them: each
     * on its own half-size layer, shown doubled, the stats first and the base
     * stats over them. Within a layer the fill replaces pixels, so only the
     * two layers blend.
     */
    private void hexagons(Pixels pixels, int cx, int cy, SummaryState s, int maximum, int minimum) {
        if (hexagon == null) hexagon = Bitmap.createBitmap(HEX_SIDE, HEX_SIDE, Bitmap.Config.ARGB_8888);
        hexagon.eraseColor(0);
        fillHexagon(s.stats, 300, 30, STAT_FILL);
        pixels.imageScaled(hexagon, 0, 0, HEX_SIDE, HEX_SIDE, cx - HEX_SIDE, cy - HEX_SIDE, 2);
        hexagon.eraseColor(0);
        fillHexagon(s.base, maximum, minimum, BASE_FILL);
        pixels.imageScaled(hexagon, 0, 0, HEX_SIDE, HEX_SIDE, cx - HEX_SIDE, cy - HEX_SIDE, 2);
    }

    /** The layer holds the game's bitmap around its centre (181, 77). */
    private static final int HEX_SIDE = 52, HEX_X = 181, HEX_Y = 77;
    /** The corners on the game's bitmap, from the top clockwise: HP, Sp. Atk, Sp. Def, Speed, Defense, Attack. */
    private static final int[][] CORNERS = {{181, 53}, {202, 65}, {202, 89}, {181, 101}, {160, 89}, {160, 65}};

    /**
     * Fills one hexagon as the game does. Each corner moves along the pixels
     * of the line from its full position to the centre, by the share of the
     * value (at least {@code minimum}) in {@code maximum}; the outline joins
     * the corners pixel by pixel and every column is filled between its
     * highest and lowest outline pixel.
     */
    private void fillHexagon(int[] values, int maximum, int minimum, int color) {
        int[][] points = new int[6][];
        for (int i = 0; i < 6; i++)
            points[i] = hexagonCorner(i, values[HEXAGON[i]], maximum, minimum);
        int[] top = new int[HEX_SIDE], bottom = new int[HEX_SIDE];
        java.util.Arrays.fill(top, Integer.MAX_VALUE);
        java.util.Arrays.fill(bottom, Integer.MIN_VALUE);
        for (int i = 0; i < 6; i++) {
            for (int[] point : linePixels(points[i], points[(i + 1) % 6])) {
                int column = point[0] - HEX_X + HEX_SIDE / 2;
                if (column < 0 || column >= HEX_SIDE) continue;
                top[column] = Math.min(top[column], point[1]);
                bottom[column] = Math.max(bottom[column], point[1]);
            }
        }
        for (int column = 0; column < HEX_SIDE; column++) {
            if (top[column] > bottom[column]) continue;
            for (int y = top[column]; y <= bottom[column]; y++) {
                int row = y - HEX_Y + HEX_SIDE / 2;
                if (row >= 0 && row < HEX_SIDE) hexagon.setPixel(column, row, color);
            }
        }
    }

    /** Where corner {@code index} lands for a value: a pixel of its line to the centre, counted from the centre. */
    static int[] hexagonCorner(int index, int value, int maximum, int minimum) {
        double share = Math.min(Math.max(value, minimum) / (double) maximum, 1.0);
        int[] corner = CORNERS[index];
        List<int[]> line = linePixels(corner, new int[]{HEX_X, HEX_Y});
        // Sorted along x (keeping ties in order), then read from the corner's end.
        java.util.Collections.sort(line, (a, b) -> Integer.compare(a[0], b[0]));
        if (corner[0] > HEX_X) java.util.Collections.reverse(line);
        if (index == 3) java.util.Collections.reverse(line);
        int count = (int) roundHalfAway(line.size() * share);
        return count == 0 ? new int[]{HEX_X, HEX_Y} : line.get(line.size() - count);
    }

    /** A line's pixels as the game lists them: one per column, then one per row, with Ruby's rounding. */
    static List<int[]> linePixels(int[] from, int[] to) {
        List<int[]> pixels = new ArrayList<>();
        int x1 = from[0], y1 = from[1], x2 = to[0], y2 = to[1];
        if (x1 != x2)
            for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                pixels.add(new int[]{x, (int) roundHalfAway(y1 + (y2 - y1) * (double) (x - x1) / (x2 - x1))});
        if (y1 != y2)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                pixels.add(new int[]{(int) roundHalfAway(x1 + (x2 - x1) * (double) (y - y1) / (y2 - y1)), y});
        return pixels;
    }

    private static long roundHalfAway(double value) {
        return value < 0 ? -Math.round(-value) : Math.round(value);
    }

    private void moves(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        moveList(pixels, font, x0, y0, s, 248, 76, false);
    }

    /** The four move rows from (iconX, top): type, name and PP, as on Movimientos. */
    private void moveList(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s, int iconX, int top,
            boolean detail) {
        Bitmap mini = image(GameFiles.UI, "types_mini");
        int shift = iconX - 248;
        for (int i = 0; i < 4; i++) {
            int y = y0 + top + MOVE_ROW * i;
            if (i < s.moves.size()) moveBoxes.add(new int[]{x0 + iconX - 4, y - 10, 248, MOVE_ROW});
            if (detail && i == move) {
                Bitmap cursor = image(SUMMARY, "cursor_move");
                if (cursor != null)
                    pixels.image(cursor, 0, 0, cursor.getWidth(), cursor.getHeight() / 2, x0 + 264, y0 + 46 + MOVE_ROW * i);
            }
            if (i >= s.moves.size()) {
                value(pixels, font, "-", x0 + 276 + shift, y, Pixels.LEFT);
                value(pixels, font, "--", x0 + 474 + shift, detail ? y + 32 : y, Pixels.RIGHT);
                continue;
            }
            SummaryState.Move m = s.moves.get(i);
            miniType(pixels, mini, m.type, x0 + iconX, y - 2);
            value(pixels, font, m.name, x0 + 276 + shift, y, Pixels.LEFT);
            value(pixels, font, "PP", x0 + 356 + shift, y + 32, Pixels.LEFT);
            int level = m.maxPp <= 0 ? 0 : m.pp == 0 ? 3 : m.pp * 4 <= m.maxPp ? 2 : m.pp * 2 <= m.maxPp ? 1 : 0;
            pixels.textAt(font, m.pp + "/" + m.maxPp, x0 + 474 + shift, y + 32, Pixels.RIGHT, PP_BASE[level],
                    PP_SHADOW[level]);
        }
    }

    /** A move's details on bg_movedetail: the Pokémon on the left, the move's category, power, accuracy and text. */
    private void moveDetail(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        moveList(pixels, font, x0, y0, s, 266, 54, true);
        TeamSnapshot.Member member = s.slot < party.size() ? party.get(s.slot) : null;
        String[] where = member == null ? null : GameFiles.picture(member.iconPath);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet != null) {
            int size = sheet.getHeight();
            pixels.image(sheet, 0, 0, Math.min(size, sheet.getWidth()), size, x0 + 48 - size / 2, y0 + 86 - size / 2);
        }
        pixels.textAt(font, s.name, x0 + 84, y0 + 54, Pixels.LEFT, GREY, GREY_SHADOW);
        Bitmap genders = image(SUMMARY, "icon_genders");
        if (genders != null && s.gender < 2)
            pixels.image(genders, s.gender * 22, 0, 22, genders.getHeight(), x0 + 84, y0 + 84);
        Bitmap mini = image(GameFiles.UI, "types_mini");
        int count = Math.min(2, s.types.size());
        for (int i = 0; i < count; i++)
            miniType(pixels, mini, s.types.get(i), x0 + (count == 1 ? 222 : 194 + 28 * i), y0 + 84);
        if (move < 0 || move >= s.moves.size()) return;
        SummaryState.Move m = s.moves.get(move);
        pixels.textAt(font, Lang.t("Categoría", "Category"), x0 + 16, y0 + 118, Pixels.LEFT, GREY, GREY_SHADOW);
        Bitmap category = image(GameFiles.UI, "category");
        if (category != null && category.getHeight() >= (m.category + 1) * TYPE_HEIGHT)
            pixels.image(category, 0, m.category * TYPE_HEIGHT, Math.min(64, category.getWidth()), TYPE_HEIGHT,
                    x0 + 182, y0 + 114);
        pixels.textAt(font, Lang.t("Poder", "Power"), x0 + 16, y0 + 150, Pixels.LEFT, GREY, GREY_SHADOW);
        String power = m.power == 0 ? "---" : m.power == 1 ? "???" : Integer.toString(m.power);
        pixels.textAt(font, power, x0 + 246, y0 + 150, Pixels.RIGHT, GREY, GREY_SHADOW);
        pixels.textAt(font, Lang.t("Precisión", "Accuracy"), x0 + 16, y0 + 182, Pixels.LEFT, GREY, GREY_SHADOW);
        pixels.textAt(font, m.accuracy == 0 ? "---" : m.accuracy + "%", x0 + 246, y0 + 182, Pixels.RIGHT, GREY,
                GREY_SHADOW);
        List<String> lines = pixels.wrap(font, m.text, 230, 5);
        for (int i = 0; i < lines.size(); i++)
            pixels.textAt(font, lines.get(i), x0 + 16, y0 + 216 + 32 * i, Pixels.LEFT, GREY, GREY_SHADOW);
    }

    /**
     * Below the game's screen: the description that the game shows in a
     * window of its own (the item on Información, the ability on
     * Estadísticas), and buttons for the previous and next Pokémon and back.
     */
    private void strip(Pixels pixels, Pixels.Font small, int width, int height, int y0, SummaryState s) {
        int top = y0 + SCREEN_HEIGHT + GAP, room = height - top - GAP;
        for (int i = 0; i < 3; i++) stripBoxes[i] = null;
        if (room < 34) return;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, top, width - 2 * MARGIN, room);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int muted = PanelStyle.base(dark, false), mutedShadow = PanelStyle.shadow(dark, false);
        String text = null;
        if (s != null && !s.egg && move < 0) {
            if (page == INFO && s.itemText != null) text = s.item + ": " + s.itemText;
            else if (page == SKILLS && s.abilityText != null) text = s.ability + ": " + s.abilityText;
            else if (page == MOVES && !s.moves.isEmpty()) text = Lang.t("A: ver los movimientos", "A: see the moves");
        }
        int inner = width - 2 * MARGIN - 28;
        int buttons = 30;
        int textRoom = room - 16 - buttons;
        if (text == null && s != null && !s.egg && move < 0 && (page == MEMO || page == ALLSTATS)
                && !s.weak.isEmpty() && textRoom >= MINI) {
            weaknesses(pixels, small, MARGIN + 14, top + 8, inner, s, base, shadow);
        } else if (text != null && textRoom >= 20) {
            List<String> lines = pixels.wrap(small, text, inner, Math.max(1, textRoom / 22));
            for (int i = 0; i < lines.size(); i++)
                pixels.text(small, lines.get(i), MARGIN + 14, top + 8 + 22 * i, inner, 22, Pixels.LEFT, base, shadow);
        }
        String[] labels = {Lang.t("▲ Anterior", "▲ Previous"), Lang.t("▼ Siguiente", "▼ Next"),
                move >= 0 ? Lang.t("B: Lista", "B: List") : Lang.t("B: Volver", "B: Back")};
        int y = top + room - 8 - buttons, each = inner / 3;
        for (int i = 0; i < 3; i++) {
            int x = MARGIN + 14 + i * each;
            boolean enabled = i == 2 || party.size() > 1 && move < 0;
            stripBoxes[i] = enabled ? new int[]{x, y, each, buttons} : null;
            pixels.text(small, labels[i], x, y, each, buttons, Pixels.CENTER, enabled ? base : muted,
                    enabled ? shadow : mutedShadow);
        }
    }

    /**
     * Where the game's screen shows no description, the strip lists what the
     * Pokémon is weak to by its types: the game's small type icons, with ×4
     * after the ones that hit four times as hard.
     */
    private void weaknesses(Pixels pixels, Pixels.Font small, int x, int y, int width, SummaryState s, int base,
            int shadow) {
        Bitmap mini = image(GameFiles.UI, "types_mini");
        String label = Lang.t("Débil a:", "Weak to:");
        pixels.text(small, label, x, y, width, MINI, Pixels.LEFT, base, shadow);
        int left = x + pixels.measure(small, label) + 8, right = x + width;
        for (int[] weakness : s.weak) {
            int room = MINI + (weakness[1] == 4 ? 4 + pixels.measure(small, "×4") : 0);
            if (left + room > right) break;
            miniType(pixels, mini, weakness[0], left, y);
            if (weakness[1] == 4)
                pixels.text(small, "×4", left + MINI + 2, y, room - MINI, MINI, Pixels.LEFT, base, shadow);
            left += room + 4;
        }
    }

    private static void label(Pixels pixels, Pixels.Font font, String text, int x, int y) {
        pixels.textAt(font, text, x, y, Pixels.LEFT, GOLD, GOLD_SHADOW);
    }

    private static void label(Pixels pixels, Pixels.Font font, String text, int x, int y, int align) {
        pixels.textAt(font, text, x, y, align, GOLD, GOLD_SHADOW);
    }

    private static void value(Pixels pixels, Pixels.Font font, String text, int x, int y, int align) {
        pixels.textAt(font, text, x, y, align, WHITE, WHITE_SHADOW);
    }

    /** A number with the game's thousands separator (to_s_formatted: "1,234"). */
    private static String grouped(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }
}
