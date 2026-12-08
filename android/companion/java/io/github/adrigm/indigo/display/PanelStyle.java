// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;

/**
 * The companion's look in game pixels, in the theme of the view being drawn
 * ({@link PanelTheme}). Añil's theme uses the game's fonts, the window frame
 * the player chose in the game's options and the game's text colours when the
 * imported copy has them, and Indigo's own indigo palette otherwise (first
 * start, a damaged copy, public screenshots). The other themes draw their own
 * frames, and Nítido and Moderno a clean font.
 */
final class PanelStyle {
    // Añil's MessageConfig: font files and sizes.
    static final String FONT = "power green";
    static final String SMALL_FONT = "power green small";
    static final String NARROW_FONT = "power green narrow";
    static final int FONT_SIZE = 27, SMALL_FONT_SIZE = 21, NARROW_FONT_SIZE = 27;
    /** MessageConfig's FONT_Y_OFFSET, the same for the three fonts. */
    static final int FONT_Y_OFFSET = 8;
    /** Frame 0 of the game's menu frames, its default. */
    static final String DEFAULT_SKIN = "black";

    // Text colours of MessageConfig: light text for dark windows, dark text for light ones.
    static final int LIGHT_BASE = Color.rgb(248, 248, 248), LIGHT_SHADOW = Color.rgb(72, 80, 88);

    /** Card tones: a fainted Pokémon, one picked to swap. */
    static final int FAINTED = 0, PICKED = 1;
    // HP bar colours of the themes that draw their own screens: plenty, half, a quarter.
    private static final int[] HP = {Color.rgb(0x3c, 0xc8, 0x64), Color.rgb(0xf0, 0xb8, 0x20), Color.rgb(0xe8, 0x48, 0x48)};

    /** The clean font of the smooth themes. */
    private static final Typeface CLEAN_FONT = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    /** The look the player chose in Ajustes. */
    private static PanelTheme chosen = PanelTheme.GAME;
    /** The look of the view being drawn: the chosen one, or Añil's for the game's own screens. */
    private static PanelTheme active = PanelTheme.GAME;

    private PanelStyle() {}

    static PanelTheme chosen() {
        return chosen;
    }

    /** Returns whether the look changed. */
    static boolean choose(PanelTheme theme) {
        if (theme == null || theme == chosen) return false;
        chosen = theme;
        return true;
    }

    static PanelTheme theme() {
        return active;
    }

    /** Draws with {@code theme} until {@link #end}; returns the look to restore. Main thread only. */
    static PanelTheme begin(PanelTheme theme) {
        PanelTheme previous = active;
        active = theme == null ? PanelTheme.GAME : theme;
        return previous;
    }

    static void end(PanelTheme previous) {
        active = previous;
    }

    // The active theme's colours.
    static int background() { return active.background; }
    static int backgroundDark() { return active.backgroundDark; }
    static int surface() { return active.surface; }
    static int surfaceBorder() { return active.surfaceBorder; }
    static int highlight() { return active.highlight; }
    static int cursorColor() { return active.cursor; }

    /** Text written straight on the page's background. */
    static int onBackground(boolean enabled) {
        return base(active.darkBackground, enabled);
    }

    static int onBackgroundShadow(boolean enabled) {
        return shadow(active.darkBackground, enabled);
    }

    /** Whether a chosen row's or button's text takes the light colours over {@link #selection}. */
    static boolean selectionDark() {
        return active.darkHighlight;
    }

    /** Text on a button lit in the cursor colour. */
    static int onCursor() {
        return active.lightBase;
    }

    static int onCursorShadow() {
        return active.lightShadow;
    }

    /** Fills a page with the theme's background: flat, a soft gradient or wide stripes. */
    static void paintBackground(Pixels pixels, int width, int height) {
        switch (active.backdrop) {
            case GRADIENT:
                pixels.gradient(0, 0, width, height, active.background, active.backgroundAlt);
                break;
            case STRIPES:
                pixels.clear(active.background);
                for (int y = 0; y < height; y += 32) pixels.rect(0, y + 16, width, 16, active.backgroundAlt);
                break;
            default:
                pixels.clear(active.background);
        }
    }

    static Pixels.Font font(GameArt art) {
        return font(art, FONT, FONT_SIZE);
    }

    static Pixels.Font smallFont(GameArt art) {
        return font(art, SMALL_FONT, SMALL_FONT_SIZE);
    }

    static Pixels.Font narrowFont(GameArt art) {
        return font(art, NARROW_FONT, NARROW_FONT_SIZE);
    }

    private static Pixels.Font font(GameArt art, String name, int size) {
        Pixels.Font game = new Pixels.Font(art == null ? null : art.font(name), size, FONT_Y_OFFSET);
        return active.smooth ? Pixels.Font.clean(CLEAN_FONT, game) : game;
    }

    /**
     * Draws a window in the player's menu frame and returns whether it is dark,
     * so the text on it takes the light colours.
     */
    static boolean window(Pixels pixels, GameArt art, int x, int y, int width, int height) {
        switch (active.frame) {
            case FLAT:
                // A card with a soft shadow under it.
                pixels.roundRect(x, y + 2, width, height, 8, 0x1a000000);
                pixels.roundRect(x, y, width, height, 8, active.surfaceBorder);
                pixels.roundRect(x + 1, y + 1, width - 2, height - 2, 7, active.surface);
                return active.darkSurface;
            case RETRO:
                pixels.roundRect(x, y, width, height, 6, active.surfaceBorder);
                pixels.roundRect(x + 2, y + 2, width - 4, height - 4, 4, active.surfaceInner);
                pixels.roundRect(x + 4, y + 4, width - 8, height - 8, 3, active.surface);
                return active.darkSurface;
            default:
                Bitmap skin = art == null ? null : art.image(GameFiles.WINDOWSKINS, art.menuSkin());
                pixels.window(skin, x, y, width, height, active.surface, active.surfaceBorder);
                return skin == null || dark(skin);
        }
    }

    /** Whether a frame's middle is dark: sampled at its centre. */
    static boolean dark(Bitmap skin) {
        int frame = Pixels.rpgMakerFrame(skin);
        int x = frame > 0 ? frame / 2 : skin.getWidth() / 2;
        int y = frame > 0 ? frame / 2 : skin.getHeight() / 2;
        int pixel = skin.getPixel(x, y);
        return Color.alpha(pixel) < 128
                || Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114 < 128_000;
    }

    static int base(boolean darkWindow, boolean enabled) {
        if (darkWindow) return enabled ? active.lightBase : active.lightDisabled;
        return enabled ? active.darkBase : active.darkDisabled;
    }

    static int shadow(boolean darkWindow, boolean enabled) {
        if (darkWindow) return enabled ? active.lightShadow : active.lightDisabledShadow;
        return enabled ? active.darkShadow : active.darkDisabledShadow;
    }

    /** The marker around the chosen thing, two pixels wide, in the theme's cursor colour. */
    static void cursor(Pixels pixels, int x, int y, int width, int height) {
        switch (active.frame) {
            case FLAT:
                pixels.roundOutline(x, y, width, height, 8, 3, active.cursor);
                break;
            case RETRO:
                pixels.roundOutline(x, y, width, height, 6, 2, active.cursor);
                break;
            default:
                pixels.outline(x, y, width, height, active.cursor);
                pixels.outline(x + 1, y + 1, width - 2, height - 2, active.cursor);
        }
    }

    /**
     * A small button or tab on the page: lit in the cursor colour, or plain.
     * Returns whether its text takes the light colours.
     */
    static boolean chip(Pixels pixels, int x, int y, int width, int height, boolean lit) {
        switch (active.frame) {
            case FLAT:
                if (lit) {
                    pixels.roundRect(x, y, width, height, height / 2, active.cursor);
                    return true;
                }
                pixels.roundRect(x, y, width, height, height / 2, active.surfaceBorder);
                pixels.roundRect(x + 1, y + 1, width - 2, height - 2, (height - 2) / 2, active.surface);
                return active.darkSurface;
            case RETRO:
                pixels.roundRect(x, y, width, height, 5, active.surfaceBorder);
                pixels.roundRect(x + 2, y + 2, width - 4, height - 4, 3, lit ? active.cursor : active.surface);
                return lit || active.darkSurface;
            default:
                pixels.rect(x, y, width, height, lit ? active.cursor : active.background);
                pixels.outline(x, y, width, height, lit ? active.lightBase : active.highlight);
                return lit || active.darkBackground;
        }
    }

    /**
     * Whether the party and the Bag are drawn by the panel in the theme's look
     * instead of from the game's pictures of those screens.
     */
    static boolean ownScreens() {
        return active.frame != PanelTheme.Frame.SKIN;
    }

    /**
     * A party member's card on a screen the panel draws itself: lit when
     * chosen, tinted for {@code tone} ({@link #FAINTED}, {@link #PICKED} or -1).
     * Returns whether its text takes the light colours.
     */
    static boolean card(Pixels pixels, int x, int y, int width, int height, boolean chosen, int tone) {
        int fill = tone == FAINTED ? (active.darkSurface ? 0xff5a3a44 : 0xfffbe2e2)
                : tone == PICKED ? (active.darkSurface ? 0xff5a5034 : 0xfffff0c8)
                : chosen ? active.highlight : active.surface;
        boolean dark = tone < 0 && chosen ? active.darkHighlight : active.darkSurface;
        if (active.frame == PanelTheme.Frame.RETRO) {
            pixels.roundRect(x, y, width, height, 8, active.surfaceBorder);
            pixels.roundRect(x + 2, y + 2, width - 4, height - 4, 6, chosen ? active.cursor : active.surfaceInner);
            pixels.roundRect(x + 5, y + 5, width - 10, height - 10, 4, fill);
            return dark;
        }
        pixels.roundRect(x, y + 2, width, height, 12, 0x1f000000);
        pixels.roundRect(x, y, width, height, 12, active.surfaceBorder);
        pixels.roundRect(x + 1, y + 1, width - 2, height - 2, 11, fill);
        if (chosen) pixels.roundOutline(x, y, width, height, 12, 3, active.cursor);
        return dark;
    }

    /** Where a party member would be, on a screen the panel draws itself. */
    static void emptyCard(Pixels pixels, int x, int y, int width, int height) {
        int radius = active.frame == PanelTheme.Frame.RETRO ? 8 : 12;
        pixels.roundRect(x, y, width, height, radius, 0x33ffffff);
        pixels.roundOutline(x, y, width, height, radius, 2, (active.surfaceBorder & 0xffffff) | 0x80000000);
    }

    /** An HP bar in its track: green, then yellow from half, red from a quarter. */
    static void hpBar(Pixels pixels, int x, int y, int width, int height, int hp, int maxHp) {
        boolean retro = active.frame == PanelTheme.Frame.RETRO;
        int radius = (height + 4) / 2;
        pixels.roundRect(x - 2, y - 2, width + 4, height + 4, radius, retro ? active.surfaceBorder : 0xffe3e8f0);
        if (retro) pixels.roundRect(x - 1, y - 1, width + 2, height + 2, radius - 1, 0xff303840);
        if (hp <= 0 || maxHp <= 0) return;
        int filled = Math.max(2, Math.round(Math.min(hp, maxHp) * width / (float) maxHp));
        int zone = hp <= maxHp / 4 ? 2 : hp <= maxHp / 2 ? 1 : 0;
        pixels.roundRect(x, y, filled, height, height / 2, HP[zone]);
    }

    /** The fill behind a chosen row or button. */
    static void selection(Pixels pixels, int x, int y, int width, int height) {
        if (active.frame == PanelTheme.Frame.SKIN) pixels.rect(x, y, width, height, active.highlight);
        else pixels.roundRect(x, y, width, height, active.frame == PanelTheme.Frame.FLAT ? 6 : 3, active.highlight);
    }
}
