// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;

/**
 * A one-line note over the bottom of the panel, in the game's font and the
 * player's menu frame: what an action is doing or why it could not run. A
 * result hides itself after a few seconds; "applying" stays until the game
 * answers.
 */
final class NoteView extends PixelView {
    static final int HEIGHT = 36;
    private static final long SHOWN = 4000;

    private final Runnable hide = () -> show(null, false);
    private String message = "";

    NoteView(Context context) {
        super(context);
        setVisibility(GONE);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    String message() {
        return message;
    }

    /** Shows {@code value}, or hides the note when it is null or empty; {@code stay} keeps it until replaced. */
    void show(String value, boolean stay) {
        removeCallbacks(hide);
        message = value == null ? "" : value.trim();
        setContentDescription(message);
        setVisibility(message.isEmpty() ? GONE : VISIBLE);
        if (!message.isEmpty() && !stay) postDelayed(hide, SHOWN);
        redraw();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(hide);
        super.onDetachedFromWindow();
    }

    @Override protected void paint(Pixels pixels) {
        if (message.isEmpty()) return;
        int width = pixelWidth();
        int height = pixelHeight();
        boolean dark = PanelStyle.window(pixels, art, 6, 0, width - 12, height - 2);
        pixels.text(PanelStyle.smallFont(art), message, 18, 0, width - 36, height - 2, Pixels.CENTER,
                PanelStyle.base(dark, true), PanelStyle.shadow(dark, true));
    }
}
