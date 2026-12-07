// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

/**
 * Shared colours and view helpers for every companion view.
 *
 * <p>Panels take their palette and primitives from here instead of keeping
 * private copies, so the companion can be restyled in one place.
 */
public final class IndigoTheme {
    private IndigoTheme() {}

    // Base surfaces and text.
    public static final int BACKGROUND = Color.rgb(17, 23, 34);
    public static final int SURFACE = Color.rgb(32, 43, 61);
    public static final int SELECTED = Color.rgb(51, 68, 91);
    public static final int BORDER = Color.rgb(57, 70, 90);
    public static final int BORDER_DARK = Color.rgb(9, 15, 25);
    public static final int DISABLED = Color.rgb(41, 51, 67);
    public static final int TEXT = Color.rgb(240, 243, 250);
    public static final int MUTED = Color.rgb(168, 181, 201);

    // Accents.
    public static final int RED = Color.rgb(226, 88, 99);
    public static final int RED_BRIGHT = Color.rgb(239, 93, 99);
    public static final int RED_PRESSED = Color.rgb(242, 118, 123);
    public static final int TEAL = Color.rgb(84, 198, 172);
    public static final int TEAL_DEEP = Color.rgb(73, 194, 164);
    public static final int GOLD = Color.rgb(224, 180, 92);
    public static final int OCHRE = Color.rgb(230, 179, 77);
    public static final int GREEN = Color.rgb(83, 189, 131);
    public static final int BLUE = Color.rgb(102, 168, 238);
    public static final int INDIGO = Color.rgb(111, 139, 196);

    public static final int CORNER_DP = 6;

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static TextView text(Context context, String value, int sp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        if (bold)
            view.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        return view;
    }

    public static GradientDrawable shape(Context context, int fill, int border, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, CORNER_DP));
        drawable.setStroke(dp(context, strokeDp), border);
        return drawable;
    }

    /** Linear mix of two colours; amount 0 returns base and 1 returns accent. */
    public static int mix(int base, int accent, float amount) {
        return Color.rgb(
                Math.round(Color.red(base) * (1 - amount) + Color.red(accent) * amount),
                Math.round(Color.green(base) * (1 - amount) + Color.green(accent) * amount),
                Math.round(Color.blue(base) * (1 - amount) + Color.blue(accent) * amount));
    }
}
