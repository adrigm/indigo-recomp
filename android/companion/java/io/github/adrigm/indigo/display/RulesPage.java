// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The Nuzlocke challenge's rules over Inicio: the rules in force with the
 * game's own descriptions, in the rulebook's order, and what the challenge
 * counts (lives, resurrections, party size). It only reads; the cross or
 * the buttons scroll a long list.
 */
final class RulesPage extends PixelView {
    interface Listener {
        void close();
    }

    private static final int MARGIN = 6, PAD = 14, LINE = 28, STRIP = 54;

    private final Listener listener;
    private final int[][] stripBoxes = new int[3][];
    private MenuSounds sounds;
    private ChallengeState state;
    private boolean connected = true;
    private int first;
    /** The lines laid out at the last draw, and how many fit. */
    private int lineCount, visible = 1;

    RulesPage(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription(Lang.t("Reglas del desafío", "Challenge rules"));
    }

    void setSounds(MenuSounds value) {
        sounds = value;
    }

    void open() {
        state = null;
        first = 0;
        redraw();
    }

    void render(ChallengeState next, boolean connected) {
        state = next;
        this.connected = connected;
        describe();
        redraw();
    }

    boolean back() {
        play(MenuSounds.CANCEL);
        listener.close();
        return true;
    }

    boolean handlePanelKey(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            scroll(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            scroll(key == KeyEvent.KEYCODE_DPAD_LEFT ? -visible : visible);
            return true;
        }
        if (key == KeyEvent.KEYCODE_BUTTON_A || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            // As in the rulebook, A closes the rules too.
            if (event.getRepeatCount() == 0) back();
            return true;
        }
        return false;
    }

    private void scroll(int step) {
        int next = Math.max(0, Math.min(first + step, Math.max(0, lineCount - visible)));
        if (next == first) return;
        first = next;
        play(MenuSounds.CURSOR);
        redraw();
    }

    @Override protected boolean tap(int x, int y) {
        if (ScreenStrip.inside(stripBoxes[0], x, y)) { scroll(-visible); return true; }
        if (ScreenStrip.inside(stripBoxes[1], x, y)) { scroll(visible); return true; }
        if (ScreenStrip.inside(stripBoxes[2], x, y)) return back();
        return false;
    }

    private void play(int sound) {
        if (sounds != null) sounds.play(sound);
    }

    private void describe() {
        if (state == null) setContentDescription(Lang.t("Reglas del desafío. Cargando…", "Challenge rules. Loading…"));
        else setContentDescription(Lang.f("Reglas del desafío: %d reglas", "Challenge rules: %d rules",
                state.rules.size()) + (state.lives == null ? "" : Lang.f(", %d vidas", ", %d lives", state.lives)));
    }

    /**
     * What the window lists: each rule with a description, in the rulebook's
     * order, the lives left right after the lives rule and the resurrections
     * after the assisted rule, as the rulebook places them; then the party's
     * size limit when the challenge has lowered it.
     */
    private List<String> paragraphs(ChallengeState s) {
        List<String> result = new ArrayList<>();
        if (!s.active) return result;
        if (!s.started) result.add(Lang.t("El desafío empieza al conseguir las primeras Poké Balls.",
                "The challenge starts when you get your first Poké Balls."));
        for (ChallengeState.Rule rule : s.rules) {
            if (rule.text != null) result.add("- " + rule.text);
            if ("MODOVIDAS".equals(rule.id) && s.lives != null)
                result.add(s.lives == 1
                        ? Lang.t("- Te queda 1 vida; si la pierdes, pierdes el desafío.",
                                "- You have 1 life left; if you lose it, you lose the challenge.")
                        : Lang.f("- Te quedan %d vidas; si las pierdes todas, pierdes el desafío.",
                                "- You have %d lives left; if you lose them all, you lose the challenge.", s.lives));
            if ("MODOASISTIDO".equals(rule.id) && s.revives > 0)
                result.add(s.revives == 1
                        ? Lang.t("- Cada Líder de Gimnasio vencido te da 1 resurrección.",
                                "- Each Gym Leader you beat gives you 1 revival.")
                        : Lang.f("- Cada Líder de Gimnasio vencido te da %d resurrecciones.",
                                "- Each Gym Leader you beat gives you %d revivals.", s.revives));
        }
        if (s.maxParty > 0 && s.maxParty < 6)
            result.add(Lang.f("- Tamaño máximo del equipo: %d.", "- Largest team allowed: %d.", s.maxParty));
        return result;
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        pixels.clear(PanelStyle.BACKGROUND);
        Pixels.Font font = PanelStyle.font(art), small = PanelStyle.smallFont(art);
        int windowHeight = height - 2 - STRIP - ScreenStrip.GAP;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, 2, width - 2 * MARGIN, windowHeight);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int inner = width - 2 * MARGIN - 2 * PAD;
        pixels.text(font, Lang.t("Reglas del desafío", "Challenge rules"), MARGIN + PAD, 8, inner, 36, Pixels.LEFT,
                base, shadow);
        int top = 8 + 40;
        visible = Math.max(1, (windowHeight - top - 8) / LINE);
        ChallengeState s = connected ? state : null;
        lineCount = 0;
        if (s == null) {
            pixels.text(small, connected ? Lang.t("Cargando…", "Loading…") : Lang.t("En pausa", "Paused"), MARGIN + PAD,
                    top, inner, LINE, Pixels.LEFT, base, shadow);
        } else {
            List<String> lines = new ArrayList<>();
            for (String paragraph : paragraphs(s)) lines.addAll(pixels.wrap(small, paragraph, inner, 12));
            if (!s.active) lines.add(Lang.t("No hay ningún desafío Nuzlocke en marcha.",
                    "No Nuzlocke challenge is running."));
            else if (lines.isEmpty()) lines.add(Lang.t("No hay reglas activas.", "No rules are active."));
            lineCount = lines.size();
            first = Math.max(0, Math.min(first, lineCount - visible));
            for (int i = 0; i < visible && first + i < lineCount; i++)
                pixels.text(small, lines.get(first + i), MARGIN + PAD, top + LINE * i, inner, LINE, Pixels.LEFT,
                        base, shadow);
        }
        boolean more = lineCount > visible;
        ScreenStrip.draw(pixels, art, small, width, height, height - STRIP, null,
                new String[]{more ? Lang.t("▲ Subir", "▲ Up") : null, more ? Lang.t("▼ Bajar", "▼ Down") : null,
                        Lang.t("B: Volver", "B: Back")},
                new boolean[]{first > 0, first + visible < lineCount, true}, stripBoxes);
    }
}
