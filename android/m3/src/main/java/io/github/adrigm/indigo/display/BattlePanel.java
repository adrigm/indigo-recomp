// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Locale;
import java.text.Normalizer;

/** Displays legal choices from one engine decision; no battle rules live here. */
public final class BattlePanel extends LinearLayout {
    public interface Actions {
        void requestBattleChoice(String token);
        void requestBattleCancel();
    }

    private static final int PAPER = Color.rgb(14, 21, 32);
    private static final int CARD = Color.rgb(32, 43, 61);
    private static final int INK = Color.rgb(240, 243, 250);
    private static final int MUTED = Color.rgb(168, 181, 201);
    private static final int BORDER = Color.rgb(9, 15, 25);
    private static final int INDIGO = Color.rgb(111, 139, 196);
    private static final int RED = Color.rgb(239, 93, 99);
    private static final int OCHRE = Color.rgb(230, 179, 77);
    private static final int TEAL = Color.rgb(73, 194, 164);
    private static final int BLUE = Color.rgb(102, 168, 238);

    private final Actions actions;
    private final TextView actor;
    private final TextView turn;
    private final TextView prompt;
    private final TextView waiting;
    private final ScrollView choicesScroll;
    private final LinearLayout choices;
    private final Button cancel;
    private final List<LinearLayout> cards = new ArrayList<>();
    private final HashSet<Integer> held = new HashSet<>();
    private BattleState state;
    private boolean connected;
    private boolean panelFocus;
    private boolean pending;
    private int selected;
    private int columns = 2;
    private String layoutKey;

    public BattlePanel(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);
        setPadding(dp(13), dp(12), dp(13), dp(12));
        setBackgroundColor(PAPER);
        setFocusable(false);
        noDefaultHighlight(this);

        LinearLayout identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        actor = text("", 22, INK, true);
        actor.setSingleLine(true);
        actor.setEllipsize(TextUtils.TruncateAt.END);
        identity.addView(actor, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        turn = text("", 12, MUTED, true);
        turn.setVisibility(GONE);
        identity.addView(turn);
        addView(identity, full(0));

        prompt = text("", 15, INK, false);
        prompt.setMaxLines(3);
        prompt.setEllipsize(TextUtils.TruncateAt.END);
        addView(prompt, full(9));

        choicesScroll = new ScrollView(context);
        choicesScroll.setFillViewport(false);
        choicesScroll.setFocusable(false);
        choices = new LinearLayout(context);
        choices.setOrientation(VERTICAL);
        choicesScroll.addView(choices, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LayoutParams scrollParams = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1);
        scrollParams.topMargin = dp(14);
        addView(choicesScroll, scrollParams);

        waiting = text("…", 20, MUTED, false);
        waiting.setGravity(Gravity.CENTER);
        waiting.setPadding(dp(16), dp(24), dp(16), dp(24));
        addView(waiting, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        cancel = new Button(context);
        cancel.setText("Volver");
        cancel.setAllCaps(false);
        cancel.setTextSize(13);
        cancel.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{MUTED, INK}));
        cancel.setMinHeight(0);
        cancel.setMinimumHeight(0);
        cancel.setFocusable(false);
        cancel.setBackground(shape(CARD, INDIGO, 1));
        noDefaultHighlight(cancel);
        cancel.setOnClickListener(v -> handleBattleCancel());
        LayoutParams cancelParams = new LayoutParams(LayoutParams.MATCH_PARENT, dp(40));
        cancelParams.topMargin = dp(10);
        addView(cancel, cancelParams);
        render(null, true);
    }

    public void render(BattleState next, boolean connected) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> render(next, connected)); return; }
        String oldDecision = state == null ? null : state.decisionId;
        String oldBattle = state == null ? null : state.battleId;
        String oldToken = state != null && selected >= 0 && selected < state.options.size() ? state.options.get(selected).token : null;
        state = next;
        this.connected = connected;
        if (next == null || !connected) {
            actor.setText(connected ? "" : "En pausa");
            turn.setText("");
            prompt.setVisibility(GONE);
            showWaiting(connected ? "…" : "Reanuda la partida.");
            cancel.setVisibility(GONE);
            return;
        }
        actor.setText(next.actorName == null ? "" : next.actorName);
        actor.setVisibility(next.actorName == null || next.actorName.isEmpty() ? GONE : VISIBLE);
        turn.setVisibility(GONE);
        prompt.setVisibility("command".equals(next.phase) ? GONE : VISIBLE);
        prompt.setText(clean(next.prompt) == null ? phaseLabel(next.phase) : next.prompt);
        boolean offered = next.decisionId != null && !next.options.isEmpty();
        cancel.setVisibility(next.canCancel ? VISIBLE : GONE);
        if (!offered) {
            showWaiting("…");
            updateEnabled();
            return;
        }
        waiting.setVisibility(GONE);
        choicesScroll.setVisibility(VISIBLE);
        columns = "command".equals(next.phase) || "fight".equals(next.phase) ? 2 : 1;
        int nativeCursor = cursorIndex(next.cursorToken);
        boolean newDecision = !Objects.equals(oldBattle, next.battleId) || !Objects.equals(oldDecision, next.decisionId);
        if (!panelFocus && nativeCursor >= 0) selected = nativeCursor;
        else if (newDecision) selected = nativeCursor >= 0 && next.options.get(nativeCursor).enabled ? nativeCursor : firstEnabled();
        else if (oldToken != null) {
            for (int index = 0; index < next.options.size(); index++) if (oldToken.equals(next.options.get(index).token)) selected = index;
        }
        if (selected < 0 || selected >= next.options.size() || (panelFocus && !next.options.get(selected).enabled)) selected = firstEnabled();
        String key = optionsKey(next);
        if (!key.equals(layoutKey)) {
            layoutKey = key;
            rebuildChoices();
        }
        updateEnabled();
    }

    public void setPanelFocus(boolean focused) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setPanelFocus(focused)); return; }
        panelFocus = focused;
        int nativeCursor = state == null ? -1 : cursorIndex(state.cursorToken);
        if (!focused && nativeCursor >= 0) selected = nativeCursor;
        else if (focused && state != null && (selected < 0 || selected >= state.options.size() || !state.options.get(selected).enabled)) selected = nativeCursor >= 0 && state.options.get(nativeCursor).enabled ? nativeCursor : firstEnabled();
        updateEnabled();
    }

    /** Pending is owned by the core only after it accepts a command. */
    public void setActionPending(boolean pending) {
        if (Looper.myLooper() != Looper.getMainLooper()) { post(() -> setActionPending(pending)); return; }
        this.pending = pending;
        updateEnabled();
    }

    public boolean handleBattleCancel() {
        if (!connected || state == null || state.decisionId == null || !state.canCancel || actions == null) return false;
        if (!pending) actions.requestBattleCancel();
        return true;
    }

    public boolean handlePanelKey(KeyEvent event) {
        if (event == null) return false;
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_UP) return held.remove(key);
        if (!panelFocus || event.getAction() != KeyEvent.ACTION_DOWN || !handledKey(key)) return false;
        held.add(key);
        if (key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE) {
            if (event.getRepeatCount() == 0) return handleBattleCancel();
            return true;
        }
        if (pending || state == null || state.decisionId == null) return true;
        if (acceptKey(key)) {
            if (event.getRepeatCount() == 0 && selected >= 0 && selected < state.options.size()) choose(state.options.get(selected).token, state.decisionId, state.battleId);
            return true;
        }
        int step = key == KeyEvent.KEYCODE_DPAD_UP ? -columns : key == KeyEvent.KEYCODE_DPAD_DOWN ? columns : key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        int candidate = selected + step;
        while (candidate >= 0 && candidate < state.options.size()) {
            if (state.options.get(candidate).enabled) {
                selected = candidate;
                updateEnabled();
                if (selected < cards.size()) cards.get(selected).requestRectangleOnScreen(new android.graphics.Rect(0, 0, cards.get(selected).getWidth(), cards.get(selected).getHeight()), false);
                break;
            }
            candidate += step;
        }
        return true;
    }

    private void choose(String token, String decisionId, String battleId) {
        if (!connected || pending || actions == null || state == null || !Objects.equals(decisionId, state.decisionId) || !Objects.equals(battleId, state.battleId)) return;
        BattleState.Option option = state.option(token);
        if (option != null && option.enabled) actions.requestBattleChoice(token);
    }

    private void rebuildChoices() {
        choices.removeAllViews();
        cards.clear();
        LinearLayout line = null;
        for (int index = 0; index < state.options.size(); index++) {
            if (index % columns == 0) {
                line = new LinearLayout(getContext());
                line.setOrientation(HORIZONTAL);
                LayoutParams rowParams = full(index == 0 ? 0 : 9);
                choices.addView(line, rowParams);
            }
            BattleState.Option option = state.options.get(index);
            final String token = option.token;
            final String decision = state.decisionId;
            final String battleId = state.battleId;
            LinearLayout card = new LinearLayout(getContext());
            card.setOrientation(HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setMinimumHeight(dp(columns == 2 ? 94 : 70));
            card.setPadding(0, 0, 0, 0);
            card.setFocusable(false);
            noDefaultHighlight(card);
            View stripe = new View(getContext());
            stripe.setBackgroundColor(optionAccent(option));
            card.addView(stripe, new LayoutParams(dp(7), LayoutParams.MATCH_PARENT));
            LinearLayout words = new LinearLayout(getContext());
            words.setOrientation(VERTICAL);
            words.setGravity(Gravity.CENTER_VERTICAL);
            words.setPadding(dp(15), dp(14), dp(13), dp(14));
            card.addView(words, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            TextView label = text("command".equals(state.phase) ? option.label.toUpperCase(Locale.ROOT) : option.label, columns == 2 ? 21 : 18, INK, true);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(label, full(0));
            if (clean(option.detail) != null) {
                TextView detail = text(option.detail, 12, MUTED, false);
                detail.setMaxLines(3);
                detail.setEllipsize(TextUtils.TruncateAt.END);
                words.addView(detail, full(5));
            }
            card.setContentDescription(option.label + (clean(option.detail) == null ? "" : ", " + option.detail));
            card.setOnClickListener(v -> choose(token, decision, battleId));
            LayoutParams params = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (index % columns > 0) params.leftMargin = dp(9);
            line.addView(card, params);
            cards.add(card);
        }
        if (columns == 2 && state.options.size() % 2 != 0 && line != null) {
            View space = new View(getContext());
            LayoutParams params = new LayoutParams(0, 1, 1); params.leftMargin = dp(9); line.addView(space, params);
        }
    }

    private void updateEnabled() {
        boolean decision = connected && state != null && state.decisionId != null;
        for (int index = 0; index < cards.size(); index++) {
            LinearLayout card = cards.get(index);
            boolean enabled = decision && !pending && index < state.options.size() && state.options.get(index).enabled;
            card.setEnabled(enabled);
            card.setAlpha(1f);
            int accent = state != null && index < state.options.size() ? optionAccent(state.options.get(index)) : INDIGO;
            if (card.getChildCount() > 1 && card.getChildAt(1) instanceof LinearLayout) {
                LinearLayout words = (LinearLayout) card.getChildAt(1);
                if (words.getChildCount() > 0) ((TextView) words.getChildAt(0)).setTextColor(enabled ? INK : MUTED);
            }
            StateListDrawable background = new StateListDrawable();
            background.addState(new int[]{android.R.attr.state_pressed}, shape(tint(CARD, accent, 0.28f), accent, 3));
            background.addState(new int[]{}, shape(tint(CARD, accent, index == selected ? 0.19f : 0.04f), index == selected ? accent : BORDER, index == selected ? 3 : 2));
            card.setBackground(background);
        }
        cancel.setEnabled(decision && state.canCancel && !pending && actions != null);
    }

    private void showWaiting(String value) {
        choicesScroll.setVisibility(GONE);
        waiting.setText(value);
        waiting.setVisibility(VISIBLE);
    }

    private int firstEnabled() {
        if (state != null) for (int index = 0; index < state.options.size(); index++) if (state.options.get(index).enabled) return index;
        return 0;
    }

    private int cursorIndex(String token) {
        if (state != null && token != null) for (int index = 0; index < state.options.size(); index++) if (token.equals(state.options.get(index).token)) return index;
        return -1;
    }

    private int optionAccent(BattleState.Option option) {
        String label = Normalizer.normalize(option.label, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
        if ("fight".equals(state.phase) || label.contains("LUCHAR") || label.contains("FIGHT")) return RED;
        if ("item".equals(state.phase) || label.contains("BOLSA") || label.contains("MOCHILA") || label.contains("OBJETO")) return OCHRE;
        if ("switch".equals(state.phase) || "target".equals(state.phase) || label.contains("POKEMON") || label.contains("EQUIPO")) return TEAL;
        if (label.contains("HUIR") || label.contains("ESCAPAR")) return BLUE;
        return INDIGO;
    }

    private int tint(int base, int accent, float amount) {
        return Color.rgb(Math.round(Color.red(base) * (1 - amount) + Color.red(accent) * amount), Math.round(Color.green(base) * (1 - amount) + Color.green(accent) * amount), Math.round(Color.blue(base) * (1 - amount) + Color.blue(accent) * amount));
    }

    private String optionsKey(BattleState state) {
        StringBuilder key = new StringBuilder(state.battleId).append('|').append(state.decisionId).append('|').append(columns);
        for (BattleState.Option option : state.options) key.append('|').append(option.token).append(':').append(option.label).append(':').append(option.detail);
        return key.toString();
    }

    private String phaseLabel(String phase) {
        if ("fight".equals(phase)) return "Elige un movimiento";
        if ("target".equals(phase)) return "Elige un objetivo";
        if ("switch".equals(phase)) return "Elige un Pokémon";
        if ("item".equals(phase)) return "Elige un objeto";
        return "command".equals(phase) ? "¿Qué vas a hacer?" : "";
    }
    private boolean acceptKey(int key) { return key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER; }
    private boolean handledKey(int key) { return acceptKey(key) || key == KeyEvent.KEYCODE_BUTTON_B || key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE || key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT; }
    private String clean(String value) { return value == null || value.trim().isEmpty() ? null : value.trim(); }
    private TextView text(String value, int size, int color, boolean bold) { TextView view = new TextView(getContext()); view.setText(value); view.setTextSize(size); view.setTextColor(color); view.setIncludeFontPadding(false); if (bold) view.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD)); return view; }
    private LayoutParams full(int margin) { LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); params.topMargin = dp(margin); return params; }
    private GradientDrawable shape(int fill, int border, int stroke) { GradientDrawable drawable = new GradientDrawable(); drawable.setColor(fill); drawable.setStroke(dp(stroke), border); drawable.setCornerRadius(dp(6)); return drawable; }
    private void noDefaultHighlight(View view) { if (Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
