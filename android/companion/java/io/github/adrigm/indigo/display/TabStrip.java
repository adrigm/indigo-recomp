// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;

/**
 * The panel's top row in game pixels: its sections, who has the controller
 * (game or panel) and, over the game on one screen, the button back to it.
 * Taps choose a section.
 */
final class TabStrip extends PixelView {
    interface Listener {
        void selectTab(int section);
        void toggleFocus();
        void close();
    }

    /** Height of the row in game pixels. */
    static final int HEIGHT = 40;

    private final Listener listener;
    private final String closeLabel;
    private final boolean canToggle;
    private final boolean canClose;
    private int[] sections = new int[0];
    private String[] labels = new String[0];
    private int selected = -1;
    private boolean panelFocus;
    // Hit boxes from the last layout, in game pixels.
    private int[] tabLeft = new int[0];
    private int tabWidth;
    private int focusLeft, focusWidth, closeLeft, closeWidth;

    TabStrip(Context context, String closeLabel, boolean canToggle, boolean canClose, Listener listener) {
        super(context);
        this.closeLabel = closeLabel;
        this.canToggle = canToggle;
        this.canClose = canClose;
        this.listener = listener;
        setContentDescription("Secciones del panel");
    }

    void setTabs(int[] sections, String[] labels) {
        this.sections = sections.clone();
        this.labels = labels.clone();
        tabLeft = new int[sections.length];
        redraw();
    }

    void setSelected(int section) {
        if (selected == section) return;
        selected = section;
        redraw();
    }

    void setPanelFocus(boolean focused) {
        if (panelFocus == focused) return;
        panelFocus = focused;
        redraw();
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth();
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        pixels.clear(PanelStyle.BACKGROUND_DARK);
        String focusLabel = panelFocus ? "Mando: panel" : "Mando: juego";
        focusWidth = Math.max(pixels.measure(small, "Mando: panel"), pixels.measure(small, "Mando: juego")) + 20;
        closeWidth = canClose ? pixels.measure(small, closeLabel) + 20 : 0;
        closeLeft = width - 2 - closeWidth;
        focusLeft = closeLeft - (canClose ? 4 : 0) - focusWidth;
        int count = Math.max(1, sections.length);
        tabWidth = Math.max(40, (focusLeft - 6 - 2 - 4 * (count - 1)) / count);
        for (int index = 0; index < sections.length; index++) {
            int left = 2 + index * (tabWidth + 4);
            tabLeft[index] = left;
            boolean chosen = sections[index] == selected;
            if (chosen) {
                boolean dark = PanelStyle.window(pixels, art, left, 2, tabWidth, HEIGHT - 4);
                pixels.text(font, labels[index], left + 4, 2, tabWidth - 8, HEIGHT - 4, Pixels.CENTER,
                        PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
                if (panelFocus) PanelStyle.cursor(pixels, left, 2, tabWidth, HEIGHT - 4);
            } else {
                pixels.rect(left, 5, tabWidth, HEIGHT - 10, PanelStyle.BACKGROUND);
                pixels.outline(left, 5, tabWidth, HEIGHT - 10, PanelStyle.HIGHLIGHT);
                pixels.text(font, labels[index], left + 4, 5, tabWidth - 8, HEIGHT - 10, Pixels.CENTER,
                        PanelStyle.LIGHT_DISABLED, PanelStyle.LIGHT_DISABLED_SHADOW);
            }
        }
        button(pixels, small, focusLeft, focusWidth, focusLabel, panelFocus);
        if (canClose) button(pixels, small, closeLeft, closeWidth, closeLabel, false);
    }

    /** A small flat button; lit in the cursor colour while the panel has the controller. */
    private void button(Pixels pixels, Pixels.Font font, int left, int width, String label, boolean lit) {
        pixels.rect(left, 6, width, HEIGHT - 12, lit ? PanelStyle.CURSOR : PanelStyle.BACKGROUND);
        pixels.outline(left, 6, width, HEIGHT - 12, lit ? PanelStyle.LIGHT_BASE : PanelStyle.HIGHLIGHT);
        pixels.text(font, label, left + 2, 6, width - 4, HEIGHT - 12, Pixels.CENTER,
                PanelStyle.LIGHT_BASE, PanelStyle.LIGHT_SHADOW);
    }

    @Override protected boolean tap(int x, int y) {
        for (int index = 0; index < sections.length; index++) {
            if (x >= tabLeft[index] && x < tabLeft[index] + tabWidth) {
                listener.selectTab(sections[index]);
                return true;
            }
        }
        if (canToggle && x >= focusLeft && x < focusLeft + focusWidth) {
            listener.toggleFocus();
            return true;
        }
        if (canClose && x >= closeLeft && x < closeLeft + closeWidth) {
            listener.close();
            return true;
        }
        return false;
    }
}
