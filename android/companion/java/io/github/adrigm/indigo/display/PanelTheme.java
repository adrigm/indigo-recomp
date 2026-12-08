// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Color;

/**
 * One look for the panel's own parts: its fonts, window frames, colours,
 * cursor and background. The player picks it in Ajustes › Tema del panel.
 *
 * <p>Añil draws with the imported game's fonts and frames. Nítido keeps them
 * but writes with a clean font at the screen's resolution. Moderno is flat
 * and light, with rounded cards and the clean font. Retro is pastel, with
 * thick rounded frames and the game's pixel font. Every look is drawn by the
 * panel itself; none copies another game's pictures.
 *
 * <p>The screens that copy the game's own scenes (Datos, Pokédex, Tarjeta)
 * always keep Añil's look.
 */
final class PanelTheme {
    static final String ANIL = "anil", NITIDO = "nitido", MODERNO = "moderno", RETRO = "retro";

    /** How windows are drawn: the game's menu frame, a flat card or a thick rounded frame. */
    enum Frame { SKIN, FLAT, RETRO }

    /** How the page behind the windows is filled. */
    enum Backdrop { PLAIN, GRADIENT, STRIPES }

    final String id;
    final String name;
    final String description;
    /** Text in a clean font, drawn at the screen's resolution instead of in game pixels. */
    final boolean smooth;
    final Frame frame;
    final Backdrop backdrop;

    final int background, backgroundDark, backgroundAlt;
    final int surface, surfaceBorder, surfaceInner;
    final int highlight, cursor;
    /** Whether {@link #highlight} is dark, so a chosen row's text takes the light colours. */
    final boolean darkHighlight;
    /** Whether the page background is dark, so text written on it takes the light colours. */
    final boolean darkBackground;
    /** Whether {@link Frame#FLAT} and {@link Frame#RETRO} windows are dark. */
    final boolean darkSurface;
    final int lightBase, lightShadow, lightDisabled, lightDisabledShadow;
    final int darkBase, darkShadow, darkDisabled, darkDisabledShadow;

    private PanelTheme(Builder b) {
        id = b.id;
        name = b.name;
        description = b.description;
        smooth = b.smooth;
        frame = b.frame;
        backdrop = b.backdrop;
        background = b.background;
        backgroundDark = b.backgroundDark;
        backgroundAlt = b.backgroundAlt;
        surface = b.surface;
        surfaceBorder = b.surfaceBorder;
        surfaceInner = b.surfaceInner;
        highlight = b.highlight;
        cursor = b.cursor;
        darkHighlight = b.darkHighlight;
        darkBackground = b.darkBackground;
        darkSurface = b.darkSurface;
        lightBase = b.lightBase;
        lightShadow = b.lightShadow;
        lightDisabled = b.lightDisabled;
        lightDisabledShadow = b.lightDisabledShadow;
        darkBase = b.darkBase;
        darkShadow = b.darkShadow;
        darkDisabled = b.darkDisabled;
        darkDisabledShadow = b.darkDisabledShadow;
    }

    /** The game's look, and every colour as Añil's MessageConfig and pictures have it. */
    static final PanelTheme GAME = new Builder(ANIL, "Añil",
            "Las fuentes y los marcos de tu copia del juego.").build();

    static final PanelTheme CLEAN = new Builder(NITIDO, "Nítido",
            "El aspecto de Añil con una letra limpia, sin píxeles.")
            .smooth().build();

    static final PanelTheme MODERN = new Builder(MODERNO, "Moderno",
            "Plano y claro, con tarjetas redondeadas y letra limpia.")
            .smooth()
            .frame(Frame.FLAT, false)
            .backdrop(Backdrop.GRADIENT, false,
                    Color.rgb(0xee, 0xf1, 0xf7), Color.rgb(0xdd, 0xe3, 0xee), Color.rgb(0xe6, 0xea, 0xf3))
            .surface(Color.WHITE, Color.rgb(0xc9, 0xd2, 0xe1), Color.rgb(0xf3, 0xf5, 0xfa))
            .accent(Color.rgb(0xdc, 0xe2, 0xfb), false, Color.rgb(0x4f, 0x5b, 0xd5))
            .light(Color.WHITE, 0, Color.rgb(0xe4, 0xe8, 0xf2), 0)
            .dark(Color.rgb(0x1e, 0x24, 0x30), 0, Color.rgb(0x8a, 0x94, 0xa6), 0)
            .build();

    static final PanelTheme RETRO_THEME = new Builder(RETRO, "Retro",
            "Colores pastel y marcos gruesos, con la letra de píxeles del juego.")
            .frame(Frame.RETRO, false)
            .backdrop(Backdrop.STRIPES, false,
                    Color.rgb(0xb8, 0xe0, 0xf4), Color.rgb(0x70, 0xa8, 0xd8), Color.rgb(0xa8, 0xd4, 0xee))
            .surface(Color.rgb(0xf8, 0xf8, 0xf8), Color.rgb(0x48, 0x58, 0x70), Color.rgb(0x98, 0xc8, 0xe8))
            .accent(Color.rgb(0x58, 0x90, 0xc0), true, Color.rgb(0xf0, 0x50, 0x38))
            .light(Color.rgb(0xf8, 0xf8, 0xf8), Color.rgb(0x48, 0x58, 0x70),
                    Color.rgb(0xd8, 0xe8, 0xf0), Color.rgb(0x60, 0x80, 0x98))
            .dark(Color.rgb(0x38, 0x38, 0x38), Color.rgb(0xd0, 0xd0, 0xc8),
                    Color.rgb(0x88, 0x98, 0xa8), Color.rgb(0xd8, 0xe0, 0xe8))
            .build();

    static final PanelTheme[] ALL = {GAME, CLEAN, MODERN, RETRO_THEME};

    /** The theme with this id, or Añil's for an unknown one. */
    static PanelTheme byId(String id) {
        for (PanelTheme theme : ALL)
            if (theme.id.equals(id)) return theme;
        return GAME;
    }

    /** The themes' ids, in the order Ajustes shows them. */
    static String[] ids() {
        String[] ids = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) ids[i] = ALL[i].id;
        return ids;
    }

    private static final class Builder {
        final String id, name, description;
        boolean smooth;
        Frame frame = Frame.SKIN;
        Backdrop backdrop = Backdrop.PLAIN;
        // Añil's colours (see PanelStyle): indigo pages, the "black" frame's fill.
        int background = Color.rgb(0x2d, 0x2f, 0x66), backgroundDark = Color.rgb(0x1d, 0x1e, 0x45);
        int backgroundAlt = Color.rgb(0x2d, 0x2f, 0x66);
        int surface = Color.rgb(0x32, 0x3c, 0x46), surfaceBorder = Color.rgb(0xc6, 0xc6, 0xc6);
        int surfaceInner = Color.rgb(0x32, 0x3c, 0x46);
        int highlight = Color.rgb(0x4e, 0x53, 0x64), cursor = Color.rgb(0xff, 0x6b, 0x10);
        boolean darkHighlight = true;
        boolean darkBackground = true, darkSurface = true;
        int lightBase = Color.rgb(248, 248, 248), lightShadow = Color.rgb(72, 80, 88);
        int lightDisabled = Color.rgb(140, 148, 156), lightDisabledShadow = Color.rgb(52, 58, 66);
        int darkBase = Color.rgb(80, 80, 88), darkShadow = Color.rgb(160, 160, 168);
        int darkDisabled = Color.rgb(168, 168, 176), darkDisabledShadow = Color.rgb(216, 216, 224);

        Builder(String id, String name, String description) {
            this.id = id;
            this.name = name;
            this.description = description;
        }

        Builder smooth() {
            smooth = true;
            return this;
        }

        Builder frame(Frame frame, boolean dark) {
            this.frame = frame;
            darkSurface = dark;
            return this;
        }

        Builder backdrop(Backdrop backdrop, boolean dark, int background, int backgroundDark, int alt) {
            this.backdrop = backdrop;
            darkBackground = dark;
            this.background = background;
            this.backgroundDark = backgroundDark;
            backgroundAlt = alt;
            return this;
        }

        Builder surface(int fill, int border, int inner) {
            surface = fill;
            surfaceBorder = border;
            surfaceInner = inner;
            return this;
        }

        Builder accent(int highlight, boolean darkHighlight, int cursor) {
            this.highlight = highlight;
            this.darkHighlight = darkHighlight;
            this.cursor = cursor;
            return this;
        }

        Builder light(int base, int shadow, int disabled, int disabledShadow) {
            lightBase = base;
            lightShadow = shadow;
            lightDisabled = disabled;
            lightDisabledShadow = disabledShadow;
            return this;
        }

        Builder dark(int base, int shadow, int disabled, int disabledShadow) {
            darkBase = base;
            darkShadow = shadow;
            darkDisabled = disabled;
            darkDisabledShadow = disabledShadow;
            return this;
        }

        PanelTheme build() {
            return new PanelTheme(this);
        }
    }
}
