// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * The companion's look in game pixels: the game's fonts, the window frame the
 * player chose in the game's options and the game's text colours when the
 * imported copy has them, and Indigo's own indigo palette otherwise (first
 * start, a damaged copy, public screenshots).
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
    static final int DARK_BASE = Color.rgb(80, 80, 88), DARK_SHADOW = Color.rgb(160, 160, 168);
    static final int LIGHT_DISABLED = Color.rgb(140, 148, 156), LIGHT_DISABLED_SHADOW = Color.rgb(52, 58, 66);
    static final int DARK_DISABLED = Color.rgb(168, 168, 176), DARK_DISABLED_SHADOW = Color.rgb(216, 216, 224);

    // Indigo palette, taken from Añil's own pictures.
    /** Añil's RPG Maker window colour, the app's indigo. */
    static final int BACKGROUND = Color.rgb(0x2d, 0x2f, 0x66);
    static final int BACKGROUND_DARK = Color.rgb(0x1d, 0x1e, 0x45);
    /** The "black" frame's fill, for windows drawn without the game's frame. */
    static final int SURFACE = Color.rgb(0x32, 0x3c, 0x46);
    static final int SURFACE_BORDER = Color.rgb(0xc6, 0xc6, 0xc6);
    static final int HIGHLIGHT = Color.rgb(0x4e, 0x53, 0x64);
    /** The pause menu's selector. */
    static final int CURSOR = Color.rgb(0xff, 0x6b, 0x10);

    private PanelStyle() {}

    static Pixels.Font font(GameArt art) {
        return new Pixels.Font(art == null ? null : art.font(FONT), FONT_SIZE, FONT_Y_OFFSET);
    }

    static Pixels.Font smallFont(GameArt art) {
        return new Pixels.Font(art == null ? null : art.font(SMALL_FONT), SMALL_FONT_SIZE, FONT_Y_OFFSET);
    }

    static Pixels.Font narrowFont(GameArt art) {
        return new Pixels.Font(art == null ? null : art.font(NARROW_FONT), NARROW_FONT_SIZE, FONT_Y_OFFSET);
    }

    /**
     * Draws a window in the player's menu frame and returns whether it is dark,
     * so the text on it takes the light colours.
     */
    static boolean window(Pixels pixels, GameArt art, int x, int y, int width, int height) {
        Bitmap skin = art == null ? null : art.image(GameFiles.WINDOWSKINS, art.menuSkin());
        pixels.window(skin, x, y, width, height, SURFACE, SURFACE_BORDER);
        return skin == null || dark(skin);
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
        if (darkWindow) return enabled ? LIGHT_BASE : LIGHT_DISABLED;
        return enabled ? DARK_BASE : DARK_DISABLED;
    }

    static int shadow(boolean darkWindow, boolean enabled) {
        if (darkWindow) return enabled ? LIGHT_SHADOW : LIGHT_DISABLED_SHADOW;
        return enabled ? DARK_SHADOW : DARK_DISABLED_SHADOW;
    }

    /** The marker around the chosen thing, two pixels wide, in the pause menu's orange. */
    static void cursor(Pixels pixels, int x, int y, int width, int height) {
        pixels.outline(x, y, width, height, CURSOR);
        pixels.outline(x + 1, y + 1, width - 2, height - 2, CURSOR);
    }
}
