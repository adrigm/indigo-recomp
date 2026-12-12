// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.KeyEvent;

import java.util.Locale;

/**
 * Tarjeta: the trainer card as Añil's card screen (HGSS-style card plugin)
 * draws it, front and back, on the game's own card pictures and at the
 * game's coordinates. A or a tap turns it over. It only reads.
 */
final class CardPage extends PixelView {
    interface Listener {
        void close();
    }

    static final String CARD = GameFiles.UI + "/Trainer Card";
    private static final int SCREEN_WIDTH = 512, SCREEN_HEIGHT = 384, TOP = 2;
    private static final int BASE = Color.rgb(72, 72, 72), SHADOW = Color.rgb(160, 160, 160);
    /** A five-star card writes in gold. */
    private static final int GOLD = Color.rgb(255, 198, 74), GOLD_SHADOW = Color.rgb(123, 107, 74);
    private static final int HELP = Color.rgb(216, 216, 216), HELP_SHADOW = Color.rgb(80, 80, 80);
    private static final int BADGE = 48;

    private final Listener listener;
    private final int[][] stripBoxes = new int[3][];
    private int[] cardBox;
    private MenuSounds sounds;
    private CardState state;
    private boolean connected = true;
    private boolean back, gold;

    CardPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Tarjeta de entrenador", "Trainer card"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    /** Opens on the front. */
    void open() {
        back = false;
        state = null;
        redraw();
    }

    void render(CardState next, boolean connected) {
        state = next;
        this.connected = connected;
        describe();
        redraw();
    }

    boolean back() {
        play(MenuSounds.CANCEL);
        listener.close();
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.getRepeatCount() == 0) turn();
            return true;
        }
        return key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    private void turn() {
        if (state == null) return;
        back = !back;
        play(MenuSounds.CURSOR);
        describe();
        redraw();
    }

    @Override protected boolean tap(int x, int y) {
        if (ScreenStrip.inside(stripBoxes[0], x, y) || ScreenStrip.inside(cardBox, x, y)) {
            turn();
            return true;
        }
        if (ScreenStrip.inside(stripBoxes[2], x, y)) return back();
        return false;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (state == null) setContentDescription(Lang.t("Tarjeta de entrenador. Cargando…", "Trainer card. Loading…"));
        else setContentDescription(Lang.t("Tarjeta de ", "Trainer card of ") + state.name
                + (back ? Lang.t(". Dorso, medallas", ". Back, badges") : Lang.t(". Anverso", ". Front")));
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        int x0 = Math.max(0, (width - SCREEN_WIDTH) / 2), y0 = TOP;
        cardBox = new int[]{x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT};
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        CardState s = connected ? state : null;
        // The scrolling background, standing still: its tile doubled.
        Bitmap tile = image(CARD, "bg");
        if (tile != null) {
            int step = tile.getWidth() * 2, rise = tile.getHeight() * 2;
            for (int y = 0; y < SCREEN_HEIGHT; y += rise)
                for (int x = 0; x < SCREEN_WIDTH; x += step)
                    pixels.imageScaled(tile, 0, 0, Math.min(tile.getWidth(), (SCREEN_WIDTH - x + 1) / 2),
                            Math.min(tile.getHeight(), (SCREEN_HEIGHT - y + 1) / 2), x0 + x, y0 + y, 2);
        } else {
            pixels.rect(x0, y0, SCREEN_WIDTH, SCREEN_HEIGHT, PanelStyle.SURFACE);
        }
        if (s == null) {
            pixels.text(font, connected ? Lang.t("Cargando…", "Loading…") : Lang.t("En pausa", "Paused"), x0, y0 + 160,
                    SCREEN_WIDTH, 40, Pixels.CENTER, HELP, HELP_SHADOW);
        } else {
            Bitmap card = image(CARD, "card_" + s.stars + (back ? "b" : ""));
            if (card == null) card = image(CARD, back ? "card_0b" : "card_0");
            gold = s.stars == 5;
            if (card != null)
                pixels.imageScaled(card, 0, 0, card.getWidth(), card.getHeight(),
                        x0 + (SCREEN_WIDTH - card.getWidth() * 2) / 2, y0 + (SCREEN_HEIGHT - card.getHeight() * 2) / 2, 2);
            if (back) back(pixels, font, x0, y0, s);
            else front(pixels, font, x0, y0, s);
            Bitmap help = image(CARD, "overlay_0");
            if (help != null)
                pixels.imageScaled(help, 0, 0, help.getWidth(), help.getHeight(), x0, y0 + 336, 2);
            pixels.textAt(font, Lang.t("Pulsa A para girar la tarjeta.", "Press A to flip the card."), x0 + 16,
                    y0 + 350, Pixels.LEFT, HELP, HELP_SHADOW);
        }
        ScreenStrip.draw(pixels, art, small, width, height, y0 + SCREEN_HEIGHT + ScreenStrip.GAP, null,
                new String[]{Lang.t("A: Girar", "A: Flip"), null, Lang.t("B: Volver", "B: Back")},
                        new boolean[]{s != null, false, true}, stripBoxes);
    }

    private void front(Pixels pixels, Pixels.Font font, int x0, int y0, CardState s) {
        text(pixels, font, Lang.t("NOMBRE", "NAME"), x0 + 272, y0 + 54, Pixels.LEFT);
        text(pixels, font, s.name, x0 + 480, y0 + 54, Pixels.RIGHT);
        text(pixels, font, Lang.t("Nº ID", "ID No."), x0 + 32, y0 + 54, Pixels.LEFT);
        text(pixels, font, String.format(Locale.ROOT, "%05d", s.id), x0 + 224, y0 + 54, Pixels.RIGHT);
        text(pixels, font, Lang.t("DINERO", "MONEY"), x0 + 32, y0 + 102, Pixels.LEFT);
        text(pixels, font, "$" + s.money, x0 + 304, y0 + 102, Pixels.RIGHT);
        text(pixels, font, Lang.t("PUNTOS", "POINTS"), x0 + 32, y0 + 150, Pixels.LEFT);
        text(pixels, font, Integer.toString(s.points), x0 + 304, y0 + 150, Pixels.RIGHT);
        text(pixels, font, Lang.t("MEDALLAS", "BADGES"), x0 + 32, y0 + 214, Pixels.LEFT);
        text(pixels, font, Integer.toString(s.badgeCount), x0 + 304, y0 + 214, Pixels.RIGHT);
        text(pixels, font, Lang.t("TIEMPO", "TIME"), x0 + 32, y0 + 262, Pixels.LEFT);
        long minutes = s.seconds / 60;
        text(pixels, font, String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60), x0 + 478, y0 + 262,
                Pixels.RIGHT);
        text(pixels, font, Lang.t("COMIENZO AVENTURA", "ADVENTURE STARTED"), x0 + 32, y0 + 294, Pixels.LEFT);
        text(pixels, font, s.start == null ? "---" : s.start, x0 + 480, y0 + 294, Pixels.RIGHT);
        String[] where = GameFiles.picture(s.sprite);
        Bitmap trainer = where == null ? null : image(where[0], where[1]);
        // The game centres the picture on x 426 (half its width) and keeps its foot at y 235.
        if (trainer != null)
            pixels.image(trainer, x0 + 426 - (trainer.getWidth() - 128) / 2 - trainer.getWidth() / 2,
                    y0 + 107 - (trainer.getHeight() - 128));
    }

    private void back(Pixels pixels, Pixels.Font font, int x0, int y0, CardState s) {
        text(pixels, font, Lang.t("DEBUT HALL DE LA FAMA", "HALL OF FAME DEBUT"), x0 + 32, y0 + 22, Pixels.LEFT);
        text(pixels, font, s.fameDate == null ? "--- --, ----" : s.fameDate, x0 + 480, y0 + 22, Pixels.RIGHT);
        text(pixels, font, s.fameTime == null ? "--:--" : s.fameTime, x0 + 480, y0 + 54, Pixels.RIGHT);
        text(pixels, font, s.fullName, x0 + 32, y0 + 102, Pixels.LEFT);
        text(pixels, font, Lang.t("Combates Online", "Online Battles"), x0 + 32, y0 + 134, Pixels.LEFT);
        text(pixels, font, Lang.t("V", "W"), x0 + 254, y0 + 134, Pixels.LEFT);
        text(pixels, font, Integer.toString(s.onlineWins), x0 + 352, y0 + 134, Pixels.RIGHT);
        text(pixels, font, Lang.t("D", "L"), x0 + 384, y0 + 134, Pixels.LEFT);
        text(pixels, font, Integer.toString(s.onlineLosses), x0 + 478, y0 + 134, Pixels.RIGHT);
        text(pixels, font, Lang.t("Intercambios Online", "Online Trades"), x0 + 32, y0 + 166, Pixels.LEFT);
        text(pixels, font, Integer.toString(s.onlineTrades), x0 + 266, y0 + 166, Pixels.RIGHT);
        Bitmap badges = image(CARD, "badges0");
        if (badges == null) return;
        for (int i = 0; i < 8; i++) {
            if (!s.badges[i] || badges.getWidth() < (i + 1) * BADGE) continue;
            pixels.image(badges, i * BADGE, 0, BADGE, Math.min(BADGE, badges.getHeight()), x0 + 36 + 56 * i, y0 + 234);
        }
    }

    private void text(Pixels pixels, Pixels.Font font, String value, int x, int y, int align) {
        pixels.textAt(font, value, x, y, align, gold ? GOLD : BASE, gold ? GOLD_SHADOW : SHADOW);
    }

    private Bitmap image(String folder, String name) {
        return art == null ? null : art.image(folder, name);
    }
}
