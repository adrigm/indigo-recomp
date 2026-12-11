// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import java.util.Calendar;

/**
 * The gold bar on top of the panel, as PokeDaisy has it: the game's name and
 * who has the controller on the left; money, the time and the battery on the
 * right. A tap on the controller chip passes it between game and panel.
 */
final class StatusBar extends PixelView {
    interface Listener {
        void toggleFocus();
        void close();
    }

    /** Height of the bar in game pixels. */
    static final int HEIGHT = 28;
    private static final long TICK = 20_000;

    private final Listener listener;
    private String title = "AÑIL";
    private String money;
    private boolean panelFocus;
    private final boolean canToggle;
    private final String closeLabel;
    private int closeLeft, closeWidth;
    private int chipLeft, chipWidth;
    private int battery = -1;
    private boolean charging;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            readBattery();
            redraw();
            postDelayed(this, TICK);
        }
    };

    /** {@code closeLabel}: a button back to the game, over it on one screen; null on a screen of its own. */
    StatusBar(Context context, boolean canToggle, String closeLabel, Listener listener) {
        super(context);
        this.canToggle = canToggle;
        this.closeLabel = closeLabel;
        this.listener = listener;
        setContentDescription("Barra de estado");
    }

    /** The page's name, in capitals, or the game's name on Inicio. */
    void setTitle(String value) {
        String next = value == null ? "AÑIL" : value;
        if (next.equals(title)) return;
        title = next;
        redraw();
    }

    void setMoney(String value) {
        if (value == null || value.equals(money)) return;
        money = value;
        redraw();
    }

    void setPanelFocus(boolean focused) {
        if (panelFocus == focused) return;
        panelFocus = focused;
        redraw();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(tick);
        post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private void readBattery() {
        try {
            Intent status = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status == null) return;
            int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            battery = level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
            int plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            charging = plugged != 0;
        } catch (RuntimeException ignored) {
            battery = -1;
        }
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        DaisyStyle.backdrop(pixels, width, height);
        int top = 3, barHeight = height - 4;
        DaisyStyle.bar(pixels, 6, top, width - 12, barHeight);
        Pixels.Font font = PanelStyle.font(art);
        Pixels.Font small = PanelStyle.smallFont(art);
        int left = 14;
        int titleWidth = Math.min(width / 3, pixels.measure(font, title) + 2);
        DaisyStyle.text(pixels, font, title, left, top, titleWidth, barHeight, Pixels.LEFT, DaisyStyle.WHITE);
        left += titleWidth + 8;

        // Who has the controller: the chip is lit while the panel has it.
        String chip = panelFocus ? "MANDO: PANEL" : "MANDO: JUEGO";
        chipWidth = Math.max(pixels.measure(small, "MANDO: PANEL"), pixels.measure(small, "MANDO: JUEGO")) + 14;
        chipLeft = left;
        int chipTop = top + 3, chipHeight = barHeight - 6;
        pixels.rect(chipLeft, chipTop, chipWidth, chipHeight, DaisyStyle.EDGE);
        pixels.rect(chipLeft + 1, chipTop + 1, chipWidth - 2, chipHeight - 2,
                panelFocus ? DaisyStyle.CURSOR : DaisyStyle.GOLD_DARK);
        DaisyStyle.text(pixels, small, chip, chipLeft, chipTop, chipWidth, chipHeight, Pixels.CENTER,
                panelFocus ? DaisyStyle.WHITE : DaisyStyle.MUTED);

        // Right side, from the edge inwards: the way back, battery, clock, money.
        int right = width - 14;
        closeWidth = 0;
        if (closeLabel != null) {
            closeWidth = pixels.measure(small, closeLabel) + 14;
            closeLeft = right - closeWidth;
            pixels.rect(closeLeft, chipTop, closeWidth, chipHeight, DaisyStyle.EDGE);
            pixels.rect(closeLeft + 1, chipTop + 1, closeWidth - 2, chipHeight - 2, DaisyStyle.GOLD_DARK);
            DaisyStyle.text(pixels, small, closeLabel, closeLeft, chipTop, closeWidth, chipHeight, Pixels.CENTER,
                    DaisyStyle.WHITE);
            right = closeLeft - 10;
        }
        if (battery >= 0) {
            String percent = battery + "%";
            int textWidth = pixels.measure(font, percent);
            DaisyStyle.text(pixels, font, percent, right - textWidth, top, textWidth, barHeight, Pixels.RIGHT,
                    DaisyStyle.WHITE);
            right -= textWidth + 4;
            int iconWidth = 22, iconHeight = 11, iconTop = top + (barHeight - iconHeight) / 2;
            int iconLeft = right - iconWidth;
            pixels.rect(iconLeft - 1, iconTop - 1, iconWidth + 2, iconHeight + 2, DaisyStyle.SHADOW);
            pixels.rect(iconLeft, iconTop, iconWidth - 2, iconHeight, DaisyStyle.WHITE);
            pixels.rect(iconLeft + 1, iconTop + 1, iconWidth - 4, iconHeight - 2, DaisyStyle.BAR);
            pixels.rect(iconLeft + iconWidth - 2, iconTop + 3, 2, iconHeight - 6, DaisyStyle.WHITE);
            int level = Math.max(1, (iconWidth - 6) * battery / 100);
            pixels.rect(iconLeft + 2, iconTop + 2, level, iconHeight - 4,
                    charging ? DaisyStyle.HP_GREEN : battery <= 15 ? DaisyStyle.HP_RED : DaisyStyle.WHITE);
            right = iconLeft - 12;
        }
        Calendar now = Calendar.getInstance();
        String clock = now.get(Calendar.HOUR_OF_DAY) + ":" + (now.get(Calendar.MINUTE) < 10 ? "0" : "")
                + now.get(Calendar.MINUTE);
        int clockWidth = pixels.measure(font, clock);
        DaisyStyle.text(pixels, font, clock, right - clockWidth, top, clockWidth, barHeight, Pixels.RIGHT,
                DaisyStyle.WHITE);
        right -= clockWidth + 14;
        if (money != null) {
            String value = "₽" + money;
            int moneyWidth = pixels.measure(font, value);
            if (right - moneyWidth > chipLeft + chipWidth + 8)
                DaisyStyle.text(pixels, font, value, right - moneyWidth, top, moneyWidth, barHeight, Pixels.RIGHT,
                        DaisyStyle.WHITE);
        }
    }

    @Override protected boolean tap(int x, int y) {
        if (closeWidth > 0 && x >= closeLeft && x < closeLeft + closeWidth) {
            listener.close();
            return true;
        }
        if (canToggle && x >= chipLeft && x < chipLeft + chipWidth) {
            listener.toggleFocus();
            return true;
        }
        return false;
    }
}
