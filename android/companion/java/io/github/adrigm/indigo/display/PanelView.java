// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Original local-input diagnostic shared by the secondary activity and fallback. */
public final class PanelView extends ScrollView {
    private static final int BACKGROUND = Color.rgb(13, 21, 35);
    private static final int SURFACE = Color.rgb(24, 38, 59);
    private static final int TEXT = Color.rgb(243, 247, 255);
    private static final int MUTED = Color.rgb(186, 201, 222);
    private static final int ACCENT = Color.rgb(112, 224, 193);

    private final TextView displayStatus;
    private final TextView gameStatus;
    private final TextView countStatus;
    private volatile int touchCount;

    public PanelView(Context context, boolean embedded, Runnable closeAction) {
        super(context);
        setBackgroundColor(BACKGROUND);
        setFillViewport(true);
        setClipToPadding(false);
        setFocusable(false);
        setVerticalScrollBarEnabled(true);
        setContentDescription("Panel de diagnóstico de pantallas");

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(18), dp(20), dp(18));
        addView(content, new ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        if (!embedded)
            content.addView(text(context, "Panel de diagnóstico", 11, ACCENT, true));
        content.addView(text(context, embedded ? "Panel de diagnóstico" : "Prueba de pantallas",
                23, TEXT, true), fullWidth(5));
        if (!embedded)
            content.addView(text(context,
                    "Comprueba el tacto y el foco mientras el juego sigue abierto.",
                    14, MUTED, false), fullWidth(6));

        LinearLayout statusCard = card(context);
        content.addView(statusCard, fullWidth(16));
        statusCard.addView(text(context, "ESTADO ACTUAL", 11, MUTED, true));
        displayStatus = text(context, "Esperando información de las pantallas…", 13, TEXT, false);
        displayStatus.setContentDescription("m3-display-status");
        statusCard.addView(displayStatus, fullWidth(7));
        gameStatus = text(context, "Juego: esperando estado", 15, MUTED, true);
        gameStatus.setContentDescription("m3-game-status");
        gameStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusCard.addView(gameStatus, fullWidth(10));

        LinearLayout touchCard = card(context);
        content.addView(touchCard, fullWidth(12));
        touchCard.addView(text(context, "RESPUESTA LOCAL DEL PANEL", 11, MUTED, true));
        countStatus = text(context, "Pulsaciones: 0", 26, TEXT, true);
        // A stable selector for local UI validation; the visible text carries the value.
        countStatus.setContentDescription("m3-touch-count");
        touchCard.addView(countStatus, fullWidth(6));

        Button action = button(context, "Registrar pulsación", true);
        action.setId(View.generateViewId());
        action.setContentDescription("Registrar una pulsación de diagnóstico");
        touchCard.addView(action, fullWidth(12));
        action.setOnClickListener(view -> {
            if (touchCount < Integer.MAX_VALUE) {
                setTouchCount(touchCount + 1);
            }
            Display display = getDisplay();
            Log.i("IndigoDisplays", "panel-touch display="
                    + (display == null ? -1 : display.getDisplayId())
                    + " count=" + touchCount);
            action.announceForAccessibility("Pulsaciones registradas: " + touchCount);
        });
        if (!embedded)
            touchCard.addView(text(context, "El mando sigue asignado al juego.", 12, MUTED, false),
                    fullWidth(9));

        Button close = button(context, embedded ? "Volver al juego" : "Cerrar panel", false);
        close.setId(View.generateViewId());
        close.setContentDescription(embedded ? "Volver al juego" : "Cerrar panel de diagnóstico");
        close.setEnabled(closeAction != null);
        close.setOnClickListener(view -> {
            if (closeAction != null) {
                closeAction.run();
            }
        });
        content.addView(close, fullWidth(16));

        // Keep navigation local and predictable without requesting focus on attachment.
        action.setNextFocusDownId(close.getId());
        action.setNextFocusForwardId(close.getId());
        close.setNextFocusUpId(action.getId());
    }

    /** Updates only the diagnostic labels; this view owns no game state. */
    public void setStatus(String displaySummary, boolean gameRunning) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post(() -> setStatus(displaySummary, gameRunning));
            return;
        }
        displayStatus.setText(displaySummary == null || displaySummary.trim().isEmpty()
                ? "Información de pantalla no disponible" : displaySummary);
        gameStatus.setText(gameRunning ? "Juego: en ejecución" : "Juego: en espera");
        gameStatus.setTextColor(gameRunning ? ACCENT : MUTED);
    }

    public int getTouchCount() {
        return touchCount;
    }

    /** Restores the local counter when its owner recreates the panel. */
    public void setTouchCount(int count) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post(() -> setTouchCount(count));
            return;
        }
        touchCount = Math.max(0, count);
        countStatus.setText("Pulsaciones: " + touchCount);
    }

    private TextView text(Context context, String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(2), 1.0f);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    private LinearLayout card(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(15), dp(14), dp(15), dp(14));
        layout.setBackground(shape(SURFACE, Color.rgb(47, 67, 94), 1));
        return layout;
    }

    private Button button(Context context, String label, boolean primary) {
        Button button = new Button(context);
        button.setText(label);
        button.setTextSize(16);
        button.setAllCaps(false);
        button.setTextColor(primary ? BACKGROUND : TEXT);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));
        button.setPadding(dp(14), dp(12), dp(14), dp(12));
        button.setFocusable(true);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{-android.R.attr.state_enabled},
                shape(Color.rgb(45, 54, 68), Color.rgb(67, 79, 96), 1));
        background.addState(new int[]{android.R.attr.state_pressed},
                shape(primary ? Color.rgb(161, 241, 220) : Color.rgb(48, 71, 103), TEXT, 2));
        background.addState(new int[]{android.R.attr.state_focused},
                shape(primary ? ACCENT : SURFACE, TEXT, 3));
        background.addState(new int[]{},
                shape(primary ? ACCENT : SURFACE,
                        primary ? ACCENT : Color.rgb(112, 133, 161), 1));
        button.setBackground(background);
        return button;
    }

    private GradientDrawable shape(int fill, int border, int borderDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(10));
        drawable.setStroke(dp(borderDp), border);
        return drawable;
    }

    private LinearLayout.LayoutParams fullWidth(int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
