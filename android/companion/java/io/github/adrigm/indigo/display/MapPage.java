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
 * and place names at the game's positions. A opens the game's map.
 */
final class MapPage extends PixelView {
    interface Listener {
        void openMap();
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

    MapPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("Mapa");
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

    /** Shows where the player is; loads the map picture only when it changes. */
    void render(ExplorationState.MapPosition next, boolean connected) {
        position = next;
        this.connected = connected;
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
        if (key != KeyEvent.KEYCODE_BUTTON_A && key != KeyEvent.KEYCODE_DPAD_CENTER && key != KeyEvent.KEYCODE_ENTER
                && key != KeyEvent.KEYCODE_BUTTON_X)
            return false;
        if (event.getRepeatCount() == 0) open();
        return true;
    }

    @Override protected boolean tap(int x, int y) {
        if (x < screen[0] || y < screen[1] || x >= screen[0] + screen[2] || y >= screen[1] + screen[3]) return false;
        open();
        return true;
    }

    private void open() {
        if (sounds != null) sounds.play(canOpen ? MenuSounds.DECISION : MenuSounds.BUZZER);
        listener.openMap();
    }

    private void describe() {
        String place = position == null ? null : clean(position.area);
        setContentDescription("Mapa" + (place == null ? "" : ". " + place));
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
        if (map != null && message == null) {
            int mapLeft = left + (SCREEN_WIDTH - map.getWidth()) / 2;
            int mapTop = TOP + (SCREEN_HEIGHT - map.getHeight()) / 2;
            pixels.canvas().save();
            pixels.canvas().clipRect(left, TOP, left + SCREEN_WIDTH, TOP + SCREEN_HEIGHT);
            pixels.image(map, mapLeft, mapTop);
            marker(pixels, mapLeft, mapTop);
            pixels.canvas().restore();
            if (position.region != null)
                pixels.textAt(font, position.region, left + 18, TOP + 4, Pixels.LEFT, TEXT, TEXT_SHADOW);
            // MapBottomSprite: the Town Map's place on the left and its point of interest on
            // the right; the map's own name when the Town Map has none for this square.
            String place = clean(position.place) != null ? position.place : position.area;
            if (place != null)
                pixels.textAt(font, place, left + 18, TOP + 360, Pixels.LEFT, TEXT, TEXT_SHADOW);
            if (clean(position.details) != null)
                pixels.textAt(font, position.details, left + SCREEN_WIDTH - 16, TOP + 360, Pixels.RIGHT, TEXT,
                        TEXT_SHADOW);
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
        String place = position == null ? null : clean(position.area);
        String status = status();
        int line = Math.min(30, (infoHeight - 16) / 2);
        if (place != null)
            pixels.text(font, place, MARGIN + 14, infoY + 8, width - 2 * MARGIN - 28, line, Pixels.LEFT,
                    PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
        String hint = canOpen ? "A: abrir el mapa del juego" : status;
        if (canOpen && status != null) hint = status + " · " + hint;
        if (hint != null)
            pixels.text(small, hint, MARGIN + 14, infoY + 8 + line, width - 2 * MARGIN - 28, line, Pixels.LEFT,
                    PanelStyle.base(dark, false), PanelStyle.shadow(dark, false));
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
        if (!connected) return "En pausa";
        if (position == null) return "Cargando…";
        if (clean(position.imagePath) == null)
            return position.mapUnlocked ? "No hay mapa de esta zona." : "Necesitas el mapa o la Pokégear.";
        if (map == null) return loading ? "Cargando mapa…" : "Mapa no disponible.";
        return null;
    }

    private String status() {
        if (!connected || position == null || map == null) return null;
        if (position.iconX == null || position.iconY == null) return "Sin posición en el mapa.";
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
