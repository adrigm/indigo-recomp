// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.KeyEvent;

/**
 * Mapa: the region map as the game's Town Map screen shows it (Essentials
 * 21's PokemonRegionMap_Scene): its background, the map with the places the
 * player has opened, the player's own marker on their square, and the region
 * and place names at the game's positions. A opens the game's map. With the
 * Pokérider, the places it can fly to are marked as its fly screen marks
 * them: the cross chooses one, A asks to fly there, and X opens the game's map.
 */
final class MapPage extends PixelView {
    interface Listener {
        void openMap();

        /** Fly with the Pokérider to the Town Map point {@code point}. */
        void fly(int point);
    }

    static final String TOWN_MAP = GameFiles.UI + "/Town Map";
    private static final int SCREEN_WIDTH = 512, SCREEN_HEIGHT = 384;
    private static final int TOP = 2, MARGIN = 6, GAP = 4;
    // MapBottomSprite's colours.
    private static final int TEXT = Color.rgb(248, 248, 248), TEXT_SHADOW = Color.rgb(0, 0, 0);

    private final Listener listener;
    private ExplorationPanel.MapLoader loader;
    private MenuSounds sounds;
    private ExplorationState.MapPosition position;
    private boolean connected;
    private boolean canOpen;
    private Bitmap map;
    private String mapKey;
    private long generation;
    private boolean loading;
    private int[] screen = new int[4];
    private boolean canFly;
    /** The fly destination marked, as an index in the position's list, or -1. */
    private int flyCursor = -1;
    /** Whether "¿Volar a …?" is open, and its marked answer (0 yes, 1 no). */
    private boolean confirming;
    private int answer;
    private final java.util.List<int[]> flyBoxes = new java.util.ArrayList<>();
    private final int[][] answerBoxes = new int[2][];
    private int mapLeft, mapTop;
    /** Whether the wild Pokémon of the zone are shown over the map (Y), and the box that switches them. */
    private boolean wild;
    private int[] infoBox;

    MapPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Mapa", "Map"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void setLoader(ExplorationPanel.MapLoader value) {
        loader = value;
        mapKey = null;
        map = null;
        generation++;
        if (position != null) render(position, connected);
    }

    void setCanOpen(boolean value) {
        if (canOpen == value) return;
        canOpen = value;
        redraw();
    }

    void setCanFly(boolean value) {
        if (canFly == value) return;
        canFly = value;
        if (!value) confirming = false;
        redraw();
    }

    /** B: closes "¿Volar a …?". Returns false when it was not open. */
    boolean cancel() {
        if (!confirming) return false;
        confirming = false;
        play(MenuSounds.CANCEL);
        redraw();
        return true;
    }

    private java.util.List<ExplorationState.FlyPoint> flights() {
        return connected && position != null && map != null ? position.fly : java.util.Collections.emptyList();
    }

    /** Shows where the player is; loads the map picture only when it changes. */
    void render(ExplorationState.MapPosition next, boolean connected) {
        int marked = flyCursor >= 0 && position != null && flyCursor < position.fly.size()
                ? position.fly.get(flyCursor).id : -1;
        position = next;
        this.connected = connected;
        // Keep the mark on the same destination, or start nearest the player.
        flyCursor = -1;
        if (next != null) {
            for (int i = 0; i < next.fly.size(); i++) if (next.fly.get(i).id == marked) flyCursor = i;
            if (flyCursor < 0 && !next.fly.isEmpty()) flyCursor = nearest(next);
        }
        if (flyCursor < 0) confirming = false;
        String path = next == null ? null : next.imagePath;
        if (!connected || path == null || path.trim().isEmpty()) {
            if (path == null) {
                mapKey = null;
                map = null;
                loading = false;
                generation++;
            }
            describe();
            redraw();
            return;
        }
        String key = identity(next);
        if (!key.equals(mapKey)) {
            mapKey = key;
            map = null;
            final long current = ++generation;
            loading = loader != null;
            if (loader != null) {
                loader.load(next, new ExplorationPanel.MapLoader.Callback() {
                    @Override public void loaded(Bitmap bitmap, int width, int height) {
                        post(() -> {
                            if (current != generation) return;
                            loading = false;
                            map = bitmap;
                            describe();
                            redraw();
                        });
                    }

                    @Override public void unavailable() {
                        post(() -> {
                            if (current != generation) return;
                            loading = false;
                            map = null;
                            describe();
                            redraw();
                        });
                    }
                });
            }
        }
        describe();
        redraw();
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean first = event.getRepeatCount() == 0;
        boolean accept = key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER
                || key == KeyEvent.KEYCODE_ENTER;
        boolean flying = !flights().isEmpty() && flyCursor >= 0 && !showingWild();
        if (confirming) {
            if (accept && first) answer(answer);
            else if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                answer = 1 - answer;
                play(MenuSounds.CURSOR);
                redraw();
            }
            return accept || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                    || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_X) {
            if (first) open();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_Y) {
            if (first) toggleWild();
            return true;
        }
        if (accept) {
            if (first) {
                if (showingWild() && !mapMissing()) toggleWild();
                else if (flying) ask();
                else open();
            }
            return true;
        }
        if (!flying) return false;
        int dx = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        int dy = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        if (dx == 0 && dy == 0) return false;
        int next = step(dx, dy);
        if (next >= 0 && next != flyCursor) {
            flyCursor = next;
            play(MenuSounds.CURSOR);
            describe();
            redraw();
        }
        return true;
    }

    /** The destination nearest the marked one in a direction, as a region map cursor would reach it. */
    private int step(int dx, int dy) {
        java.util.List<ExplorationState.FlyPoint> points = flights();
        ExplorationState.FlyPoint from = points.get(flyCursor);
        int best = -1;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            ExplorationState.FlyPoint to = points.get(i);
            int ax = to.x - from.x, ay = to.y - from.y;
            int along = ax * dx + ay * dy;
            if (along <= 0) continue;
            int across = Math.abs(dx != 0 ? ay : ax);
            long score = (long) along * along + 4L * across * across;
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private static int nearest(ExplorationState.MapPosition at) {
        if (at.x == null || at.y == null) return 0;
        int best = 0;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 0; i < at.fly.size(); i++) {
            long dx = at.fly.get(i).x - at.x, dy = at.fly.get(i).y - at.y;
            if (dx * dx + dy * dy < bestDistance) {
                bestDistance = dx * dx + dy * dy;
                best = i;
            }
        }
        return best;
    }

    private void ask() {
        if (!canFly) {
            play(MenuSounds.BUZZER);
            listener.fly(-1);
            return;
        }
        confirming = true;
        answer = 0;
        play(MenuSounds.DECISION);
        redraw();
    }

    private void answer(int choice) {
        confirming = false;
        if (choice != 0 || flyCursor < 0 || flyCursor >= flights().size()) {
            play(MenuSounds.CANCEL);
            redraw();
            return;
        }
        play(MenuSounds.DECISION);
        redraw();
        listener.fly(flights().get(flyCursor).id);
    }

    /** The wild Pokémon of the zone, or the map again; the map stays shown when there is none. */
    private void toggleWild() {
        if (!WildList.any(position) || mapMissing()) {
            play(MenuSounds.BUZZER);
            return;
        }
        wild = !wild;
        play(wild ? MenuSounds.DECISION : MenuSounds.CANCEL);
        redraw();
    }

    /** Without a map to show, the wild Pokémon take its place. */
    private boolean mapMissing() {
        return position == null || clean(position.imagePath) == null;
    }

    private boolean showingWild() {
        return connected && WildList.any(position) && (wild || mapMissing());
    }

    @Override protected boolean tap(int x, int y) {
        if (infoBox != null && ScreenStrip.inside(infoBox, x, y) && WildList.any(position) && !mapMissing()) {
            toggleWild();
            return true;
        }
        if (confirming) {
            for (int i = 0; i < answerBoxes.length; i++)
                if (ScreenStrip.inside(answerBoxes[i], x, y)) {
                    answer(i);
                    return true;
                }
            cancel();
            return true;
        }
        for (int[] box : flyBoxes) {
            if (!ScreenStrip.inside(box, x, y)) continue;
            flyCursor = box[4];
            describe();
            ask();
            return true;
        }
        if (x < screen[0] || y < screen[1] || x >= screen[0] + screen[2] || y >= screen[1] + screen[3]) return false;
        if (showingWild()) return false;
        open();
        return true;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void open() {
        if (sounds != null) sounds.play(canOpen ? MenuSounds.DECISION : MenuSounds.BUZZER);
        listener.openMap();
    }

    private void describe() {
        String place = position == null ? null : clean(position.area);
        java.util.List<ExplorationState.FlyPoint> points = position == null ? null : position.fly;
        String target = points != null && flyCursor >= 0 && flyCursor < points.size() ? points.get(flyCursor).name : null;
        setContentDescription(Lang.t("Mapa", "Map") + (place == null ? "" : ". " + place)
                + (target == null ? "" : Lang.t(". Volar a ", ". Fly to ") + target));
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        int height = pixelHeight();
        int left = Math.max(0, (width - SCREEN_WIDTH) / 2);
        Bitmap background = image(TOWN_MAP, "bg");
        pixels.backdrop(background, left, TOP, width, height, PanelStyle.BACKGROUND_DARK);
        screen = new int[]{left, TOP, Math.min(SCREEN_WIDTH, width), SCREEN_HEIGHT};
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);

        String message = message();
        flyBoxes.clear();
        answerBoxes[0] = answerBoxes[1] = null;
        infoBox = null;
        boolean wildShown = showingWild();
        if (wildShown) {
            confirming = false;
            int boxWidth = SCREEN_WIDTH - 32, boxHeight = SCREEN_HEIGHT - 24;
            int boxX = left + 16, boxY = TOP + 12;
            DaisyStyle.box(pixels, boxX, boxY, boxWidth, boxHeight);
            DaisyStyle.bar(pixels, boxX + 3, boxY + 3, boxWidth - 6, 26);
            String area = clean(position.area);
            int[] count = WildList.caught(position);
            String title = area == null ? Lang.t("POKÉMON DE ESTA ZONA", "POKÉMON IN THIS AREA")
                    : Lang.t("POKÉMON DE ", "POKÉMON IN ") + area.toUpperCase(java.util.Locale.ROOT);
            String tally = count[0] + "/" + count[1] + Lang.t(" capturados", " caught");
            int tallyWidth = pixels.measure(small, tally) + 8;
            DaisyStyle.text(pixels, DaisyStyle.fit(pixels, art, title, boxWidth - 28 - tallyWidth), title, boxX + 12,
                    boxY + 3, boxWidth - 28 - tallyWidth, 26, Pixels.LEFT, DaisyStyle.WHITE);
            DaisyStyle.text(pixels, small, tally, boxX + boxWidth - 12 - tallyWidth, boxY + 3, tallyWidth, 26,
                    Pixels.RIGHT, DaisyStyle.YELLOW);
            WildList.draw(pixels, art, small, position.encounters, boxX + 12, boxY + 36, boxWidth - 24,
                    boxHeight - 44, 64);
        } else if (map != null && message == null) {
            mapLeft = left + (SCREEN_WIDTH - map.getWidth()) / 2;
            mapTop = TOP + (SCREEN_HEIGHT - map.getHeight()) / 2;
            pixels.canvas().save();
            pixels.canvas().clipRect(left, TOP, left + SCREEN_WIDTH, TOP + SCREEN_HEIGHT);
            pixels.image(map, mapLeft, mapTop);
            // The fly screen draws its destinations and cursor over the player's head.
            marker(pixels, mapLeft, mapTop);
            flights(pixels);
            pixels.canvas().restore();
            if (position.region != null)
                pixels.textAt(font, position.region, left + 18, TOP + 4, Pixels.LEFT, TEXT, TEXT_SHADOW);
            // MapBottomSprite: the Town Map's place on the left and its point of interest on
            // the right; the map's own name when the Town Map has none for this square.
            String place = clean(position.place) != null ? position.place : position.area;
            String details = position.details;
            if (flyCursor >= 0 && flyCursor < flights().size()) {
                // As in the fly screen, the bottom line names the place marked.
                place = flights().get(flyCursor).name;
                details = flights().get(flyCursor).details;
            }
            if (place != null)
                pixels.textAt(font, place, left + 18, TOP + 360, Pixels.LEFT, TEXT, TEXT_SHADOW);
            if (clean(details) != null)
                pixels.textAt(font, details, left + SCREEN_WIDTH - 16, TOP + 360, Pixels.RIGHT, TEXT,
                        TEXT_SHADOW);
            if (confirming) confirm(pixels, font, left);
        } else if (message != null) {
            int boxWidth = Math.min(width - 2 * MARGIN, 420);
            int boxX = (width - boxWidth) / 2;
            boolean dark = PanelStyle.window(pixels, art, boxX, TOP + 150, boxWidth, 64);
            pixels.text(font, message, boxX + 12, TOP + 150, boxWidth - 24, 64, Pixels.CENTER,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        }

        // Below the game's screen: where the player is and what A does.
        int infoY = TOP + SCREEN_HEIGHT + GAP;
        int infoHeight = height - infoY - GAP;
        if (infoHeight < 40) return;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, infoY, width - 2 * MARGIN, infoHeight);
        infoBox = new int[]{MARGIN, infoY, width - 2 * MARGIN, infoHeight};
        String place = position == null ? null : clean(position.area);
        if (!wildShown && flyCursor >= 0 && flyCursor < flights().size()) {
            String target = clean(flights().get(flyCursor).name);
            place = Lang.t("Destino: ", "Destination: ") + (target == null ? Lang.t("sin nombre", "no name") : target);
        }
        String status = status();
        int line = Math.min(30, (infoHeight - 16) / 2);
        if (place != null)
            pixels.text(font, place, MARGIN + 14, infoY + 8, width - 2 * MARGIN - 28, line, Pixels.LEFT,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        boolean wild = WildList.any(position) && !mapMissing();
        String gameMap = Lang.t(" · X: mapa del juego", " · X: game map");
        String hint = canOpen ? Lang.t("A: abrir el mapa del juego", "A: open the game's map") : status;
        if (!flights().isEmpty())
            hint = Lang.t("Cruceta: ",
                    "D-pad: ") + (wild ? Lang.t("destino", "place") : Lang.t("elegir destino", "choose a place"))
                    + Lang.t(" · A: volar", " · A: fly") + (canOpen ? gameMap : "");
        else if (canOpen && status != null) hint = status + " · " + hint;
        if (wildShown)
            hint = (wild ? Lang.t("Y: mapa · ", "Y: map · ") : "")
                    + Lang.t("Silueta: sin ver · Gris: visto · Color: capturado",
                            "Shadow: not seen · Grey: seen · Colour: caught");
        else if (wild)
            hint = (hint == null ? "" : hint + " · ") + Lang.t("Y: Pokémon de la zona", "Y: Pokémon in the area");
        // A hint too long for the line loses what comes last, not its start: keep the beginning legible.
        int hintWidth = width - 2 * MARGIN - 28;
        if (hint != null && pixels.measure(small, hint) > hintWidth && hint.contains(gameMap))
            hint = hint.replace(gameMap, Lang.t(" · X: mapa", " · X: map"));
        if (hint != null)
            pixels.text(small, hint, MARGIN + 14, infoY + 8 + line, hintWidth, line, Pixels.LEFT,
                    PanelStyle.base(dark, false), PanelStyle.shadow(dark, false));
    }

    /** The Pokérider's destinations, as its fly screen marks them, and the one chosen. */
    private void flights(Pixels pixels) {
        java.util.List<ExplorationState.FlyPoint> points = flights();
        if (points.isEmpty()) return;
        Bitmap icon = image(TOWN_MAP, "icon_fly");
        int size = icon == null ? 16 : icon.getHeight();
        for (int i = 0; i < points.size(); i++) {
            ExplorationState.FlyPoint point = points.get(i);
            int cx = mapLeft + point.x * 16 + 8, cy = mapTop + point.y * 16 + 8;
            flyBoxes.add(new int[]{cx - 12, cy - 12, 24, 24, i});
            if (icon != null) pixels.image(icon, 0, 0, Math.min(size, icon.getWidth()), size, cx - size / 2, cy - size / 2);
            else pixels.outline(cx - 6, cy - 6, 12, 12, Color.WHITE);
        }
        if (flyCursor < 0 || flyCursor >= points.size()) return;
        ExplorationState.FlyPoint chosen = points.get(flyCursor);
        int cx = mapLeft + chosen.x * 16 + 8, cy = mapTop + chosen.y * 16 + 8;
        Bitmap cursor = image(TOWN_MAP, "cursor");
        if (cursor != null) {
            int frame = Math.min(cursor.getWidth(), cursor.getHeight());
            pixels.image(cursor, 0, 0, frame, frame, cx - frame / 2, cy - frame / 2);
        } else {
            PanelStyle.cursor(pixels, cx - 10, cy - 10, 20, 20);
        }
    }

    /** "¿Volar a …?" with Sí and No, in the player's menu frame. */
    private void confirm(Pixels pixels, Pixels.Font font, int left) {
        ExplorationState.FlyPoint point = flights().get(flyCursor);
        String question = Lang.t("¿Volar a ",
                "Fly to ") + (point.name == null ? Lang.t("este lugar", "this place") : point.name) + "?";
        int boxWidth = 360, boxHeight = 64;
        int x = left + (SCREEN_WIDTH - boxWidth) / 2, y = TOP + SCREEN_HEIGHT - 16 - boxHeight - 112;
        boolean dark = PanelStyle.window(pixels, art, x, y, boxWidth, boxHeight);
        pixels.text(font, question, x + 16, y, boxWidth - 32, boxHeight, Pixels.LEFT,
                PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        int answersWidth = 120, answersHeight = 32 + 2 * 32;
        int ax = x + boxWidth - answersWidth, ay = y + boxHeight + 4;
        boolean answersDark = PanelStyle.window(pixels, art, ax, ay, answersWidth, answersHeight);
        Bitmap arrow = image(GameFiles.UI, "sel_arrow");
        String[] labels = {Lang.t("Sí", "Yes"), "No"};
        for (int i = 0; i < 2; i++) {
            int rowY = ay + 16 + i * 32;
            answerBoxes[i] = new int[]{ax, rowY, answersWidth, 32};
            if (i == answer && arrow != null) pixels.image(arrow, ax + 16, rowY + (32 - arrow.getHeight()) / 2);
            pixels.text(font, labels[i], ax + 16 + (arrow != null ? arrow.getWidth() + 2 : 18), rowY, 60, 32,
                    Pixels.LEFT, PanelStyle.base(answersDark, true), PanelStyle.shadow(answersDark, true));
        }
    }

    /** The player's map icon centred on their square, as point_x_to_screen_x places it. */
    private void marker(Pixels pixels, int mapLeft, int mapTop) {
        if (position.iconX == null || position.iconY == null) return;
        int x = mapLeft + position.iconX;
        int y = mapTop + position.iconY;
        String[] where = GameFiles.picture(position.playerIcon);
        Bitmap icon = where == null ? null : image(where[0], where[1]);
        if (icon != null) {
            pixels.image(icon, x - 16, y - 16);
            return;
        }
        PanelStyle.cursor(pixels, x - 7, y - 7, 14, 14);
        pixels.outline(x - 5, y - 5, 10, 10, Color.WHITE);
    }

    private String message() {
        if (!connected) return Lang.t("En pausa", "Paused");
        if (position == null) return Lang.t("Cargando…", "Loading…");
        if (clean(position.imagePath) == null)
            return position.mapUnlocked ? Lang.t("No hay mapa de esta zona.",
                    "There is no map of this area.") : Lang.t("Necesitas el mapa o la Pokégear.",
                    "You need the Town Map or the Pokégear.");
        if (map == null) return loading ? Lang.t("Cargando mapa…", "Loading map…") : Lang.t("Mapa no disponible.",
                "Map not available.");
        return null;
    }

    private String status() {
        if (!connected || position == null || map == null) return null;
        if (position.iconX == null || position.iconY == null) return Lang.t("Sin posición en el mapa.",
                "No position on the map.");
        return null;
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }

    private static String identity(ExplorationState.MapPosition position) {
        StringBuilder key = new StringBuilder(position.imagePath).append('|').append(position.regionId);
        for (ExplorationState.Overlay overlay : position.overlays)
            key.append('|').append(overlay.imagePath).append(':').append(overlay.x).append(':').append(overlay.y);
        return key.toString();
    }

    private static String clean(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }
}
