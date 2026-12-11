// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Color;

/**
 * The companion's frame in the manner of PokeDaisy's dual-screen layout:
 * a navy backdrop, dark bronze boxes with a gold rim, a gold status bar on
 * top and a row of tabs at the foot. Everything is drawn in game pixels, so
 * it scales with the pages it holds; the game's own fonts, icons and sprites
 * go inside.
 */
final class DaisyStyle {
    // Backdrop, top to bottom.
    static final int NAVY_TOP = Color.rgb(0x17, 0x20, 0x39), NAVY_BOTTOM = Color.rgb(0x1c, 0x27, 0x47);
    // Boxes.
    static final int EDGE = Color.rgb(0x17, 0x12, 0x07);
    static final int RIM = Color.rgb(0x74, 0x61, 0x33);
    static final int FILL = Color.rgb(0x36, 0x2f, 0x1a);
    static final int FILL_LIGHT = Color.rgb(0x41, 0x38, 0x1f);
    static final int FILL_EMPTY = Color.rgb(0x2c, 0x26, 0x16);
    // Buttons and tabs.
    static final int BUTTON = Color.rgb(0x46, 0x3c, 0x23);
    static final int BUTTON_RIM = Color.rgb(0x6e, 0x60, 0x3c);
    static final int GOLD = Color.rgb(0x9a, 0x7f, 0x41);
    static final int GOLD_LIGHT = Color.rgb(0xb8, 0x99, 0x4e);
    static final int GOLD_DARK = Color.rgb(0x5c, 0x4a, 0x22);
    static final int BAR = Color.rgb(0x94, 0x78, 0x38);
    // Text.
    static final int WHITE = Color.rgb(0xf3, 0xed, 0xde);
    static final int YELLOW = Color.rgb(0xef, 0xca, 0x74);
    static final int MUTED = Color.rgb(0xc8, 0xbc, 0x9f);
    static final int DIM = Color.rgb(0x86, 0x7b, 0x60);
    static final int SHADOW = Color.rgb(0x17, 0x12, 0x07);
    static final int ORANGE = Color.rgb(0xf0, 0x90, 0x60);
    // HP bars.
    static final int HP_GREEN = Color.rgb(0x99, 0xfc, 0xb4), HP_YELLOW = Color.rgb(0xfb, 0xe8, 0x5e),
            HP_RED = Color.rgb(0xf8, 0x70, 0x58), HP_EMPTY = Color.rgb(0x73, 0x73, 0x73);
    /** The controller's marker: PokeDaisy's red corners. */
    static final int CURSOR = Color.rgb(0xe0, 0x40, 0x30);

    private DaisyStyle() {}

    /** The navy backdrop behind every page. */
    static void backdrop(Pixels pixels, int width, int height) {
        for (int y = 0; y < height; y += 4) {
            float amount = height <= 1 ? 0 : (float) y / (height - 1);
            pixels.rect(0, y, width, Math.min(4, height - y), IndigoTheme.mix(NAVY_TOP, NAVY_BOTTOM, amount));
        }
    }

    /** A bronze box with a gold rim: the panels and cards. */
    static void box(Pixels pixels, int x, int y, int width, int height, int fill) {
        pixels.rect(x, y, width, height, EDGE);
        pixels.outline(x + 1, y + 1, width - 2, height - 2, RIM);
        pixels.rect(x + 2, y + 2, width - 4, height - 4, EDGE);
        pixels.rect(x + 3, y + 3, width - 6, height - 6, fill);
    }

    static void box(Pixels pixels, int x, int y, int width, int height) {
        box(pixels, x, y, width, height, FILL);
    }

    /** A gold bar with a title: the status bar and the headings of boxes and lists. */
    static void bar(Pixels pixels, int x, int y, int width, int height) {
        pixels.rect(x, y, width, height, EDGE);
        pixels.rect(x + 1, y + 1, width - 2, height - 2, BAR);
        pixels.rect(x + 1, y + 1, width - 2, 1, GOLD_LIGHT);
        pixels.rect(x + 1, y + height - 2, width - 2, 1, GOLD_DARK);
    }

    /** A button; gold while it is the chosen tab. */
    static void button(Pixels pixels, int x, int y, int width, int height, boolean chosen) {
        pixels.rect(x, y, width, height, EDGE);
        pixels.outline(x + 1, y + 1, width - 2, height - 2, chosen ? GOLD_LIGHT : BUTTON_RIM);
        pixels.rect(x + 2, y + 2, width - 4, height - 4, chosen ? GOLD : BUTTON);
        if (!chosen) pixels.rect(x + 2, y + height - 4, width - 4, 2, IndigoTheme.mix(BUTTON, EDGE, 0.35f));
    }

    /** PokeDaisy's marker around what the controller points at: four red corners. */
    static void cursor(Pixels pixels, int x, int y, int width, int height) {
        int arm = Math.max(6, Math.min(12, Math.min(width, height) / 4));
        int t = 3;
        // top left, top right, bottom left, bottom right
        pixels.rect(x - 1, y - 1, arm, t, CURSOR);
        pixels.rect(x - 1, y - 1, t, arm, CURSOR);
        pixels.rect(x + width + 1 - arm, y - 1, arm, t, CURSOR);
        pixels.rect(x + width + 1 - t, y - 1, t, arm, CURSOR);
        pixels.rect(x - 1, y + height + 1 - t, arm, t, CURSOR);
        pixels.rect(x - 1, y + height + 1 - arm, t, arm, CURSOR);
        pixels.rect(x + width + 1 - arm, y + height + 1 - t, arm, t, CURSOR);
        pixels.rect(x + width + 1 - t, y + height + 1 - arm, t, arm, CURSOR);
    }

    /** An HP bar in the game's three colours; empty grey behind. */
    static void hpBar(Pixels pixels, int x, int y, int width, int height, int hp, int max) {
        pixels.rect(x, y, width, height, EDGE);
        pixels.rect(x + 1, y + 1, width - 2, height - 2, HP_EMPTY);
        if (max <= 0 || hp <= 0) return;
        int fill = Math.max(1, (width - 2) * Math.min(hp, max) / max);
        int color = hp * 2 > max ? HP_GREEN : hp * 5 > max ? HP_YELLOW : HP_RED;
        pixels.rect(x + 1, y + 1, fill, height - 2, color);
    }

    /** Text with the dark shadow every label here uses. */
    static void text(Pixels pixels, Pixels.Font font, String value, int x, int y, int width, int height,
            int align, int color) {
        pixels.text(font, value, x, y, width, height, align, color, SHADOW);
    }

    /** Fits a label: the regular font, or the narrow one when it is too wide. */
    static Pixels.Font fit(Pixels pixels, GameArt art, String value, int width) {
        Pixels.Font font = PanelStyle.font(art);
        if (value == null || pixels.measure(font, value) <= width) return font;
        return PanelStyle.narrowFont(art);
    }

    // ------------------------------------------------------------ small icons

    /** A house, for Inicio's tab: (x, y) is its top left in a size-by-size square. */
    static void houseIcon(Pixels pixels, int x, int y, int size, int color) {
        int half = size / 2;
        for (int row = 0; row < half; row++)
            pixels.rect(x + half - row - 1, y + row, 2 * row + 2, 1, color);
        int bodyTop = y + half - 1, bodyHeight = size - half + 1;
        int inset = size / 6;
        pixels.rect(x + inset, bodyTop, size - 2 * inset, bodyHeight, color);
        int door = Math.max(2, size / 5);
        pixels.rect(x + half - door / 2, y + size - door - 2, door, door + 2, EDGE);
    }

    /** Nine squares, for Más. */
    static void gridIcon(Pixels pixels, int x, int y, int size, int color) {
        int cell = Math.max(2, (size - 4) / 3);
        for (int row = 0; row < 3; row++)
            for (int column = 0; column < 3; column++)
                pixels.rect(x + column * (cell + 2), y + row * (cell + 2), cell, cell, color);
    }

    /** A cog, for the panel's settings. */
    static void gearIcon(Pixels pixels, int x, int y, int size, int color, int hole) {
        int cx = x + size / 2, cy = y + size / 2;
        int outer = size / 2, inner = Math.max(2, size * 3 / 10);
        int tooth = Math.max(2, size / 5);
        pixels.rect(cx - tooth / 2, y, tooth, size, color);
        pixels.rect(x, cy - tooth / 2, size, tooth, color);
        for (int i = 0; i < 4; i++) {
            int dx = (i % 2 == 0 ? -1 : 1) * (outer * 7 / 10);
            int dy = (i < 2 ? -1 : 1) * (outer * 7 / 10);
            pixels.rect(cx + dx - tooth / 2, cy + dy - tooth / 2, tooth, tooth, color);
        }
        pixels.ring(cx, cy, outer - tooth / 2, outer - inner + 1, color);
        pixels.ring(cx, cy, inner - 1, inner - 1, hole);
    }

    /** A badge slot: a gold gem when earned, an empty socket otherwise. */
    static void badge(Pixels pixels, int cx, int cy, int radius, boolean earned) {
        pixels.ring(cx, cy, radius, radius, EDGE);
        if (earned) {
            pixels.ring(cx, cy, radius - 1, radius - 1, YELLOW);
            pixels.rect(cx - radius / 2, cy - radius / 2, Math.max(1, radius / 2), Math.max(1, radius / 2), WHITE);
        } else {
            pixels.ring(cx, cy, radius - 1, radius - 1, Color.rgb(0x22, 0x1c, 0x0e));
        }
    }
}
