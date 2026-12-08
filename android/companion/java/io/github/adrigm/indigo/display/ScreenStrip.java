// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import java.util.List;

/**
 * The window under a copy of a game screen: a few lines of text and a row of
 * touch buttons for what the keys do, in the player's menu frame. A button
 * with a null label leaves its place empty.
 */
final class ScreenStrip {
    static final int MARGIN = 6, GAP = 4, BUTTONS = 30, LINE = 22;

    private ScreenStrip() {}

    /**
     * Draws the strip from {@code top} to the page's foot and fills
     * {@code boxes} with each enabled button's box (or null). Returns false
     * when there is no room for it.
     */
    static boolean draw(Pixels pixels, GameArt art, Pixels.Font font, int width, int height, int top, String text,
            String[] labels, boolean[] enabled, int[][] boxes) {
        int room = height - top - GAP;
        for (int i = 0; i < boxes.length; i++) boxes[i] = null;
        if (room < 34) return false;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, top, width - 2 * MARGIN, room);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int muted = PanelStyle.base(dark, false), mutedShadow = PanelStyle.shadow(dark, false);
        int inner = width - 2 * MARGIN - 28;
        int textRoom = room - 16 - BUTTONS;
        if (text != null && textRoom >= 20) {
            List<String> lines = pixels.wrap(font, text, inner, Math.max(1, textRoom / LINE));
            for (int i = 0; i < lines.size(); i++)
                pixels.text(font, lines.get(i), MARGIN + 14, top + 8 + LINE * i, inner, LINE, Pixels.LEFT, base, shadow);
        }
        int y = top + room - 8 - BUTTONS, each = inner / Math.max(1, labels.length);
        for (int i = 0; i < labels.length && i < boxes.length; i++) {
            if (labels[i] == null) continue;
            int x = MARGIN + 14 + i * each;
            boolean on = enabled == null || enabled[i];
            boxes[i] = on ? new int[]{x, y, each, BUTTONS} : null;
            pixels.text(font, labels[i], x, y, each, BUTTONS, Pixels.CENTER, on ? base : muted, on ? shadow : mutedShadow);
        }
        return true;
    }

    static boolean inside(int[] box, int x, int y) {
        return box != null && x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3];
    }
}
