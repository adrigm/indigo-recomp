// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;

/**
 * The row of tabs at the foot of the panel, as PokeDaisy has it: a house for
 * Inicio, the named sections, then a grid for Más and a cog for the panel's
 * settings. The chosen tab is gold. In battle the row holds only Combate.
 */
final class TabBar extends PixelView {
    interface Listener {
        void selectTab(int section);
    }

    /** Height of the row in game pixels. */
    static final int HEIGHT = 44;
    /** Labels that draw as icons instead of words. */
    static final String HOUSE = "@house", GRID = "@grid", GEAR = "@gear";
    private static final int ICON_WIDTH = 54, GAP = 4, MARGIN = 6;

    private final Listener listener;
    private int[] sections = new int[0];
    private String[] labels = new String[0];
    private int selected = -1;
    private boolean panelFocus;
    private int[] tabLeft = new int[0], tabWidth = new int[0];

    TabBar(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Secciones del panel", "Panel sections"));
    }

    void setTabs(int[] sections, String[] labels) {
        this.sections = sections.clone();
        this.labels = labels.clone();
        tabLeft = new int[sections.length];
        tabWidth = new int[sections.length];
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
        int width = pixelWidth(), height = pixelHeight();
        DaisyStyle.backdrop(pixels, width, height);
        Pixels.Font font = PanelStyle.font(art);
        int icons = 0;
        for (String label : labels) if (label.startsWith("@")) icons++;
        int words = labels.length - icons;
        int free = width - 2 * MARGIN - GAP * Math.max(0, labels.length - 1) - icons * ICON_WIDTH;
        int wordWidth = words == 0 ? 0 : free / words;
        if (words == 0 && labels.length > 0) wordWidth = 0;
        int left = MARGIN;
        if (words == 0) left = (width - (icons * ICON_WIDTH + GAP * (icons - 1))) / 2;
        else if (labels.length == 1) {
            wordWidth = Math.min(wordWidth, 220);
            left = (width - wordWidth) / 2;
        }
        int top = 2, boxHeight = height - 6;
        for (int index = 0; index < labels.length; index++) {
            String label = labels[index];
            int tabW = label.startsWith("@") ? ICON_WIDTH : wordWidth;
            tabLeft[index] = left;
            tabWidth[index] = tabW;
            boolean chosen = sections[index] == selected;
            DaisyStyle.button(pixels, left, top, tabW, boxHeight, chosen);
            int color = chosen ? DaisyStyle.WHITE : DaisyStyle.MUTED;
            int size = Math.min(22, boxHeight - 14);
            int iconX = left + (tabW - size) / 2, iconY = top + (boxHeight - size) / 2;
            if (HOUSE.equals(label)) DaisyStyle.houseIcon(pixels, iconX, iconY, size, color);
            else if (GRID.equals(label)) DaisyStyle.gridIcon(pixels, iconX, iconY, size, color);
            else if (GEAR.equals(label))
                DaisyStyle.gearIcon(pixels, iconX, iconY, size, color, chosen ? DaisyStyle.GOLD : DaisyStyle.BUTTON);
            else {
                Pixels.Font fitted = DaisyStyle.fit(pixels, art, label, tabW - 8);
                DaisyStyle.text(pixels, fitted, label, left + 4, top, tabW - 8, boxHeight, Pixels.CENTER, color);
            }
            if (chosen && panelFocus) {
                // A thin red line under the chosen tab while the panel has the controller.
                pixels.rect(left + 4, top + boxHeight - 4, tabW - 8, 2, DaisyStyle.CURSOR);
            }
            left += tabW + GAP;
        }
    }

    @Override protected boolean tap(int x, int y) {
        for (int index = 0; index < sections.length; index++) {
            if (x >= tabLeft[index] && x < tabLeft[index] + tabWidth[index]) {
                listener.selectTab(sections[index]);
                return true;
            }
        }
        return false;
    }
}
