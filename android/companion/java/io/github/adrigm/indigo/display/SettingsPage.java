// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

import java.util.List;

/**
 * The panel's own settings, behind the cog as in PokeDaisy: the controller
 * and panel switches the app's Ajustes also holds, changed here with A or
 * left and right, and a last row that opens Ajustes de Indigo for the rest.
 */
final class SettingsPage extends PixelView {
    private static final class Row {
        final String title, key;
        final String[] choices;
        final boolean fallback, firstValue;

        Row(String title, String key, boolean fallback, boolean firstValue, String... choices) {
            this.title = title;
            this.key = key;
            this.fallback = fallback;
            this.firstValue = firstValue;
            this.choices = choices;
        }
    }

    private static final Row[] ROWS = {
        new Row("Botón L1", GameSettings.L1_TURBO, true, true,
                "Turbo del juego", "Pasa el mando aquí"),
        new Row("Botón R1", GameSettings.SHOULDER_PANEL, true, true,
                "Pasa el mando aquí", "R del juego"),
        new Row("Mapa arriba", GameSettings.WIDE_MAP, true, true,
                "Panorámico", "4:3 original"),
        new Row("L2 / R2", GameSettings.TRIGGER_RUN, true, true,
                "Correr al mantener", "Sin uso"),
        new Row("Botones A / B", GameSettings.SWAP_AB, false, false,
                "A confirma", "B confirma"),
        new Row("B en el mapa", GameSettings.B_OPENS_PANEL, true, true,
                "Menú aquí abajo", "Menú original"),
        new Row("Mando en combate", GameSettings.BATTLE_ON_PANEL, true, true,
                "Aquí abajo", "En el juego"),
        new Row("Sonidos del panel", GameSettings.PANEL_SOUNDS, true, true,
                "Sí", "No"),
    };
    private static final int MARGIN = 6, GAP = 5, HEADER = 24;

    private final int[][] boxes = new int[ROWS.length + 1][];
    private MenuSounds sounds;
    private int cursor;
    private boolean focused;

    SettingsPage(Context context) {
        super(context);
        setContentDescription("Ajustes del panel");
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void setPanelFocus(boolean value) {
        if (focused == value) return;
        focused = value;
        redraw();
    }

    private int choice(Row row) {
        return GameSettings.read(getContext()).getBoolean(row.key, row.fallback) == row.firstValue ? 0 : 1;
    }

    private void toggle(int index) {
        if (index == ROWS.length) {
            openAppSettings();
            return;
        }
        Row row = ROWS[index];
        int next = 1 - choice(row);
        GameSettings.set(getContext(), row.key, (next == 0) == row.firstValue);
        if (sounds != null) sounds.play(MenuSounds.DECISION);
        redraw();
    }

    private void openAppSettings() {
        try {
            Intent intent = new Intent();
            intent.setClassName(getContext(), "io.github.adrigm.indigo.app.SettingsActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            if (sounds != null) sounds.play(MenuSounds.DECISION);
        } catch (RuntimeException unavailable) {
            if (sounds != null) sounds.play(MenuSounds.BUZZER);
        }
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        boolean first = event.getRepeatCount() == 0;
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (first) toggle(cursor);
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (first && cursor < ROWS.length) toggle(cursor);
            return true;
        }
        int next = cursor;
        if (key == KeyEvent.KEYCODE_DPAD_UP) next = Math.max(0, cursor - 1);
        else if (key == KeyEvent.KEYCODE_DPAD_DOWN) next = Math.min(ROWS.length, cursor + 1);
        else return false;
        if (next != cursor) {
            cursor = next;
            if (sounds != null) sounds.play(MenuSounds.CURSOR);
            redraw();
        }
        return true;
    }

    @Override protected boolean tap(int x, int y) {
        for (int index = 0; index < boxes.length; index++) {
            int[] box = boxes[index];
            if (box != null && x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3]) {
                cursor = index;
                toggle(index);
                return true;
            }
        }
        return false;
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        DaisyStyle.backdrop(pixels, width, height);
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        DaisyStyle.bar(pixels, MARGIN, MARGIN, width - 2 * MARGIN, HEADER);
        DaisyStyle.text(pixels, font, "AJUSTES DEL PANEL", MARGIN + 8, MARGIN, width - 2 * MARGIN - 16, HEADER,
                Pixels.LEFT, DaisyStyle.WHITE);
        int top = MARGIN + HEADER + GAP;
        int count = ROWS.length + 1;
        int rowHeight = Math.min(56, (height - top - MARGIN - GAP * (count - 1)) / count);
        int titleWidth = (width - 2 * MARGIN) * 2 / 5;
        for (int index = 0; index < count; index++) {
            int y = top + index * (rowHeight + GAP);
            int x = MARGIN, w = width - 2 * MARGIN;
            boxes[index] = new int[]{x, y, w, rowHeight};
            boolean chosen = focused && index == cursor;
            if (index == ROWS.length) {
                DaisyStyle.button(pixels, x, y, w, rowHeight, chosen);
                DaisyStyle.text(pixels, font, "Más ajustes de Indigo…", x + 12, y, w - 24, rowHeight, Pixels.CENTER,
                        DaisyStyle.WHITE);
            } else {
                Row row = ROWS[index];
                DaisyStyle.box(pixels, x, y, w, rowHeight, chosen ? DaisyStyle.FILL_LIGHT : DaisyStyle.FILL);
                DaisyStyle.text(pixels, font, row.title, x + 12, y, titleWidth - 12, rowHeight, Pixels.LEFT,
                        DaisyStyle.YELLOW);
                int value = choice(row);
                int valueLeft = x + titleWidth, valueWidth = w - titleWidth - 12;
                // Both choices side by side; the one in use is gold.
                int half = (valueWidth - GAP) / 2;
                for (int c = 0; c < 2; c++) {
                    int bx = valueLeft + c * (half + GAP);
                    int by = y + 7, bh = rowHeight - 14;
                    DaisyStyle.button(pixels, bx, by, half, bh, c == value);
                    List<String> lines = pixels.wrap(small, row.choices[c], half - 8, 2);
                    int lh = 17, start = by + (bh - lines.size() * lh) / 2;
                    for (int l = 0; l < lines.size(); l++)
                        DaisyStyle.text(pixels, small, lines.get(l), bx + 4, start + l * lh, half - 8, lh,
                                Pixels.CENTER, c == value ? DaisyStyle.WHITE : DaisyStyle.DIM);
                }
            }
            if (chosen) DaisyStyle.cursor(pixels, x, y, w, rowHeight);
        }
    }
}
