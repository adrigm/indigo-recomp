// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
    private static final String[] PAGE_TITLES = {"Información", "Notas Entrenador", "Estadísticas", "Estadísticas",
            "Movimientos"};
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
    private static final String[] STAT_NAMES = {"PS", "Ataque", "Defensa", "At. Esp.", "Def. Esp.", "Velocidad"};
    private static final int[][] STARS = {{412, 72}, {252, 130}, {252, 190}, {458, 130}, {458, 190}, {388, 248}};
    private static final int MOVE_ROW = 64;
    /** Notas is formatted text: two pixels higher than positioned text, wrapped at 274. */
    private static final int MEMO_RISE = 2, MEMO_WIDTH = 274;
    /** The summary's key buttons: rows of 28 (0 use, 1 back, 2 special), "Detalles" on the back one. */
    private static final int BUTTON_ROW = 28, BUTTON_WIDTH = 154;

    private final Listener listener;
    private final List<int[]> pageBoxes = new ArrayList<>();
    private final List<int[]> moveBoxes = new ArrayList<>();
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
    private Canvas hexagonCanvas;
    private final Paint hexagonPaint = new Paint();
    private final Path hexagonPath = new Path();

    SummaryPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        hexagonPaint.setAntiAlias(false);
        setContentDescription("Datos");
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
        slot = (slot + step + count) % count;
        move = -1;
        state = null;
        play(MenuSounds.CURSOR);
        listener.showMember(slot);
        redraw();
    }

    @Override protected boolean tap(int x, int y) {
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
            setContentDescription("Datos. Cargando…");
            return;
        }
        String where = state.egg ? "Notas" : PAGE_TITLES[page];
        setContentDescription("Datos de " + state.name + ". " + where);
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
            pixels.text(font, connected ? "Cargando…" : "En pausa", x0, y0 + 160, SCREEN_WIDTH, 40, Pixels.CENTER,
                    WHITE, WHITE_SHADOW);
            strip(pixels, small, width, height, y0, null);
            return;
        }
        pageIcons(pixels, x0, y0, s);
        pixels.textAt(font, s.egg ? "Notas Entrenador" : PAGE_TITLES[page], x0 + 14, y0 + 6, Pixels.LEFT, WHITE,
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
        strip(pixels, small, width, height, y0, s);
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
        sprite(pixels, x0 + 110, y0 + 166, s.sprite);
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

    /** The front sprite, its first frame, centred; doubled when it is drawn at the game's half size. */
    private void sprite(Pixels pixels, int cx, int cy, String path) {
        String[] where = GameFiles.picture(path);
        Bitmap sheet = where == null ? null : image(where[0], where[1]);
        if (sheet == null) return;
        int size = Math.min(sheet.getHeight(), sheet.getWidth());
        int zoom = size <= 104 ? 2 : 1;
        int drawn = size * zoom;
        int box = 192;
        if (drawn > box && zoom == 1) {
            // Larger than the space the game gives it: show its middle.
            int cut = (size - box) / 2;
            pixels.image(sheet, cut, cut, box, box, cx - box / 2, cy - box / 2);
            return;
        }
        if (zoom == 2) pixels.imageScaled(sheet, 0, 0, size, size, cx - drawn / 2, cy - drawn / 2, 2);
        else pixels.image(sheet, 0, 0, size, size, cx - size / 2, cy - size / 2);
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
        label(pixels, font, "Especie", x0 + 222, y0 + 44);
        value(pixels, font, s.species, x0 + 352, y0 + 44, Pixels.LEFT);
        label(pixels, font, "Tipo", x0 + 222, y0 + 76);
        for (int i = 0; i < Math.min(2, s.types.size()); i++) type(pixels, s.types.get(i), x0 + 352 + 68 * i, y0 + 74);
        label(pixels, font, "EO", x0 + 222, y0 + 108);
        boolean loan = s.owner == null || s.owner.isEmpty();
        int ownerBase = s.ownerGender == 0 ? MALE : s.ownerGender == 1 ? RAISED : WHITE;
        int ownerShadow = s.ownerGender == 0 ? MALE_SHADOW : s.ownerGender == 1 ? RAISED_SHADOW : WHITE_SHADOW;
        pixels.textAt(font, loan ? "PRÉSTAMO" : s.owner, x0 + 352, y0 + 108, Pixels.LEFT, ownerBase, ownerShadow);
        label(pixels, font, "ID No.", x0 + 222, y0 + 140);
        value(pixels, font, loan ? "?????" : String.format(Locale.ROOT, "%05d", s.ownerId), x0 + 352, y0 + 140,
                Pixels.LEFT);
        if (s.shadow) {
            pixels.image(image(SUMMARY, "overlay_shadow"), x0 + 220, y0 + 168);
        } else {
            label(pixels, font, "Puntos Exp.", x0 + 222, y0 + 172);
            value(pixels, font, grouped(s.exp), x0 + 504, y0 + 172, Pixels.RIGHT);
            if (s.nextExp >= 0) {
                value(pixels, font, "Siguiente Nv.: " + grouped(s.nextExp), x0 + 504, y0 + 220, Pixels.RIGHT);
                Bitmap bar = image(SUMMARY, "overlay_exp");
                int width = Math.round(s.expFraction * 144 / 1000f / 2f) * 2;
                if (bar != null && width > 0)
                    pixels.image(bar, 0, 0, Math.min(width, bar.getWidth()), bar.getHeight(), x0 + 356, y0 + 206);
            }
        }
        label(pixels, font, "Objeto Equipado", x0 + 222, y0 + 254);
        value(pixels, font, s.item == null ? "Ninguno" : s.item, x0 + 222, y0 + 286, Pixels.LEFT);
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

    /** Notas: the game writes this page as formatted text, which sits two pixels higher than the rest. */
    private void memo(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        int top = y0 - MEMO_RISE;
        label(pixels, font, "Encuentro", x0 + 226, top + 44);
        meeting(pixels, font, x0 + 226, top + 80, s);
        label(pixels, font, "Características", x0 + 226, top + 234);
        int y = top + 270;
        if (s.hideNature || s.nature == null) {
            value(pixels, font, "--", x0 + 226, y, Pixels.LEFT);
            return;
        }
        String before = "Naturaleza ";
        value(pixels, font, before, x0 + 226, y, Pixels.LEFT);
        int left = x0 + 226 + pixels.measure(font, before);
        pixels.textAt(font, s.nature, left, y, Pixels.LEFT, BLUE, BLUE_SHADOW);
        value(pixels, font, ".", left + pixels.measure(font, s.nature), y, Pixels.LEFT);
        if (s.characteristic != null) value(pixels, font, s.characteristic, x0 + 226, y + 32, Pixels.LEFT);
    }

    /** Where, how and when the Pokémon was met, from (x, y), wrapped as the notes page writes it. */
    private void meeting(Pixels pixels, Pixels.Font font, int x, int y, SummaryState s) {
        boolean hatched = s.hatchMap != null || s.hatchDate != null;
        String place = hatched ? s.hatchMap : s.metMap;
        pixels.textAt(font, place == null ? "Lugar lejano" : place, x, y, Pixels.LEFT, BLUE, BLUE_SHADOW);
        String how;
        if (hatched) how = "Eclosionó del huevo";
        else if (s.metMethod == 1) how = "Huevo recibido";
        else if (s.metMethod == 2) how = "Intercambiado a Nv. " + s.metLevel;
        else if (s.metMethod == 4) how = "Encuentro fatídico a Nv. " + s.metLevel;
        else how = "Encontrado con Nv. " + s.metLevel;
        if (s.egg) how = "Huevo recibido";
        String when = hatched ? s.hatchDate : s.metDate;
        if (when != null) how += " el " + when + ".";
        List<String> lines = pixels.wrap(font, how, MEMO_WIDTH, 2);
        for (int i = 0; i < lines.size(); i++) value(pixels, font, lines.get(i), x, y + 32 * (i + 1), Pixels.LEFT);
    }

    private void egg(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s) {
        int top = y0 - MEMO_RISE;
        label(pixels, font, "Encuentro", x0 + 226, top + 44);
        meeting(pixels, font, x0 + 226, top + 80, s);
        label(pixels, font, "\"El Observador de Huevos\"", x0 + 226, top + 234);
        List<String> lines = pixels.wrap(font, "Faltan " + s.eggSteps + " pasos para que el huevo eclosione.",
                MEMO_WIDTH, 3);
        for (int i = 0; i < lines.size(); i++) value(pixels, font, lines.get(i), x0 + 226, top + 270 + 32 * i, Pixels.LEFT);
    }

    /** Estadísticas (the stats and the IV stars) or, with {@code evIv}, EV/IV, with the two hexagons. */
    private void skills(Pixels pixels, Pixels.Font font, int x0, int y0, SummaryState s, boolean evIv) {
        hexagons(pixels, x0 + 362, y0 + 154, s, evIv ? 255 : 300, evIv ? 26 : 30);
        for (int i = 0; i < 6; i++) {
            int[] at = STAT_LABEL[i];
            int base = GOLD, shadow = GOLD_SHADOW;
            if (!s.hideNature && i == s.natureUp) { base = RAISED; shadow = RAISED_SHADOW; }
            else if (!s.hideNature && i == s.natureDown) { base = LOWERED; shadow = LOWERED_SHADOW; }
            pixels.textAt(font, STAT_NAMES[i], x0 + at[0], y0 + at[1], STAT_ALIGN[i], base, shadow);
            String number = evIv ? s.ev[i] + "/" + s.iv[i] : i == 0 ? s.hp + "/" + s.stats[0] : Integer.toString(s.stats[i]);
            value(pixels, font, number, x0 + at[0], y0 + at[1] + 26, STAT_ALIGN[i]);
        }
        value(pixels, font, evIv ? "EV/IV" : "Estad.", x0 + 468, y0 + 44, Pixels.CENTER);
        if (evIv) {
            int total = 0;
            for (int value : s.ev) total += value;
            label(pixels, font, "EVs totales", x0 + 222, y0 + 280);
            value(pixels, font, total + "/510", x0 + 504, y0 + 280, Pixels.RIGHT);
            label(pixels, font, "Poder Oculto", x0 + 222, y0 + 308);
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
        label(pixels, font, "Habilidad", x0 + 222, y0 + 280);
        if (s.ability != null) value(pixels, font, s.ability, x0 + 322, y0 + 280, Pixels.LEFT);
        if (s.ability != null) details(pixels, font, x0 + 286, y0 + 308);
    }

    /** The "Detalles" button the game draws where a description can be opened. */
    private void details(Pixels pixels, Pixels.Font font, int x, int y) {
        Bitmap buttons = image(SUMMARY, "button_desc");
        if (buttons == null || buttons.getHeight() < 2 * BUTTON_ROW) return;
        pixels.image(buttons, 0, BUTTON_ROW, Math.min(BUTTON_WIDTH, buttons.getWidth()), BUTTON_ROW, x, y);
        value(pixels, font, "Detalles", x + 92, y + 4, Pixels.CENTER);
    }

    /**
     * The two hexagons of Marin's Better Bitmaps, drawn at half size and
     * doubled as the game does: the base stats and, over them, the stats.
     */
    private void hexagons(Pixels pixels, int cx, int cy, SummaryState s, int maximum, int minimum) {
        int width = 42, height = 48, side = 52;
        if (hexagon == null) {
            hexagon = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            hexagonCanvas = new Canvas(hexagon);
        }
        hexagon.eraseColor(0);
        polygon(s.base, side / 2, side / 2, width / 2f, height / 2f, maximum, minimum, BASE_FILL);
        polygon(s.stats, side / 2, side / 2, width / 2f, height / 2f, 300, 30, STAT_FILL);
        pixels.imageScaled(hexagon, 0, 0, side, side, cx - side, cy - side, 2);
    }

    private void polygon(int[] values, int cx, int cy, float rx, float ry, int maximum, int minimum, int color) {
        // Vertices from the top, clockwise: a regular hexagon squeezed into rx by ry.
        float[][] unit = {{0, -1}, {1, -0.5f}, {1, 0.5f}, {0, 1}, {-1, 0.5f}, {-1, -0.5f}};
        hexagonPath.reset();
        for (int i = 0; i < 6; i++) {
            float amount = Math.max(minimum, Math.min(maximum, values[HEXAGON[i]])) / (float) maximum;
            float x = cx + unit[i][0] * rx * amount, y = cy + unit[i][1] * ry * amount;
            if (i == 0) hexagonPath.moveTo(x, y);
            else hexagonPath.lineTo(x, y);
        }
        hexagonPath.close();
        hexagonPaint.setColor(color);
        hexagonCanvas.drawPath(hexagonPath, hexagonPaint);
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
                value(pixels, font, "--", x0 + 474 + shift, y, Pixels.RIGHT);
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
        pixels.textAt(font, "Categoría", x0 + 16, y0 + 118, Pixels.LEFT, GREY, GREY_SHADOW);
        Bitmap category = image(GameFiles.UI, "category");
        if (category != null && category.getHeight() >= (m.category + 1) * TYPE_HEIGHT)
            pixels.image(category, 0, m.category * TYPE_HEIGHT, Math.min(64, category.getWidth()), TYPE_HEIGHT,
                    x0 + 182, y0 + 114);
        pixels.textAt(font, "Poder", x0 + 16, y0 + 150, Pixels.LEFT, GREY, GREY_SHADOW);
        String power = m.power == 0 ? "---" : m.power == 1 ? "???" : Integer.toString(m.power);
        pixels.textAt(font, power, x0 + 246, y0 + 150, Pixels.RIGHT, GREY, GREY_SHADOW);
        pixels.textAt(font, "Precisión", x0 + 16, y0 + 182, Pixels.LEFT, GREY, GREY_SHADOW);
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
            else if (page == MOVES && !s.moves.isEmpty()) text = "A: ver los movimientos";
        }
        int inner = width - 2 * MARGIN - 28;
        int buttons = 30;
        int textRoom = room - 16 - buttons;
        if (text != null && textRoom >= 20) {
            List<String> lines = pixels.wrap(small, text, inner, Math.max(1, textRoom / 22));
            for (int i = 0; i < lines.size(); i++)
                pixels.text(small, lines.get(i), MARGIN + 14, top + 8 + 22 * i, inner, 22, Pixels.LEFT, base, shadow);
        }
        String[] labels = {"▲ Anterior", "▼ Siguiente", move >= 0 ? "B: Lista" : "B: Volver"};
        int y = top + room - 8 - buttons, each = inner / 3;
        for (int i = 0; i < 3; i++) {
            int x = MARGIN + 14 + i * each;
            boolean enabled = i == 2 || party.size() > 1 && move < 0;
            stripBoxes[i] = enabled ? new int[]{x, y, each, buttons} : null;
            pixels.text(small, labels[i], x, y, each, buttons, Pixels.CENTER, enabled ? base : muted,
                    enabled ? shadow : mutedShadow);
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
