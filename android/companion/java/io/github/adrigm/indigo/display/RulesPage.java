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
        setContentDescription("Reglas del desafío");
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
        if (state == null) setContentDescription("Reglas del desafío. Cargando…");
        else setContentDescription("Reglas del desafío: " + state.rules.size() + " reglas"
                + (state.lives == null ? "" : ", " + state.lives + " vidas"));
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
        if (!s.started) result.add("El desafío empieza al conseguir las primeras Poké Balls.");
        for (ChallengeState.Rule rule : s.rules) {
            if (rule.text != null) result.add("- " + rule.text);
            if ("MODOVIDAS".equals(rule.id) && s.lives != null)
                result.add("- Te quedan " + s.lives + (s.lives == 1 ? " vida" : " vidas")
                        + "; si las pierdes todas, pierdes el desafío.");
            if ("MODOASISTIDO".equals(rule.id) && s.revives > 0)
                result.add("- Cada Líder de Gimnasio vencido te da " + s.revives
                        + (s.revives == 1 ? " resurrección." : " resurrecciones."));
        }
        if (s.maxParty > 0 && s.maxParty < 6) result.add("- Tamaño máximo del equipo: " + s.maxParty + ".");
        return result;
    }

    @Override protected void paint(Pixels pixels) {
        int width = pixelWidth(), height = pixelHeight();
        PanelStyle.paintBackground(pixels, width, height);
        Pixels.Font font = PanelStyle.font(art), small = PanelStyle.smallFont(art);
        int windowHeight = height - 2 - STRIP - ScreenStrip.GAP;
        boolean dark = PanelStyle.window(pixels, art, MARGIN, 2, width - 2 * MARGIN, windowHeight);
        int base = PanelStyle.base(dark, true), shadow = PanelStyle.shadow(dark, true);
        int inner = width - 2 * MARGIN - 2 * PAD;
        pixels.text(font, "Reglas del desafío", MARGIN + PAD, 8, inner, 36, Pixels.LEFT, base, shadow);
        int top = 8 + 40;
        visible = Math.max(1, (windowHeight - top - 8) / LINE);
        ChallengeState s = connected ? state : null;
        lineCount = 0;
        if (s == null) {
            pixels.text(small, connected ? "Cargando…" : "En pausa", MARGIN + PAD, top, inner, LINE, Pixels.LEFT,
                    base, shadow);
        } else {
            List<String> lines = new ArrayList<>();
            for (String paragraph : paragraphs(s)) lines.addAll(pixels.wrap(small, paragraph, inner, 12));
            if (!s.active) lines.add("No hay ningún desafío Nuzlocke en marcha.");
            else if (lines.isEmpty()) lines.add("No hay reglas activas.");
            lineCount = lines.size();
            first = Math.max(0, Math.min(first, lineCount - visible));
            for (int i = 0; i < visible && first + i < lineCount; i++)
                pixels.text(small, lines.get(first + i), MARGIN + PAD, top + LINE * i, inner, LINE, Pixels.LEFT,
                        base, shadow);
        }
        boolean more = lineCount > visible;
        ScreenStrip.draw(pixels, art, small, width, height, height - STRIP, null,
                new String[]{more ? "▲ Subir" : null, more ? "▼ Bajar" : null, "B: Volver"},
                new boolean[]{first > 0, first + visible < lineCount, true}, stripBoxes);
    }
}
