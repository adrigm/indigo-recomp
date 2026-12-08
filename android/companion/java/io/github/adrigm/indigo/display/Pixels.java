// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws on a companion page in the game's own pixels: pictures at their
 * size, text in the game's fonts with its drop shadow, and window frames cut
 * from its windowskins. The page is then scaled up whole, without smoothing.
 *
 * <p>A smooth page ({@link #Pixels(Canvas, boolean)}) is laid out in the same
 * game pixels but drawn at the screen's resolution: pictures stay sharp and
 * unsmoothed, while text in a clean font ({@link Font#clean}) and the shapes
 * are drawn with smooth edges.
 */
final class Pixels {
    static final int LEFT = 0, CENTER = 1, RIGHT = 2;

    /**
     * A font of the game, or a stand-in, as the game sets it: its size in the
     * scripts and how far Essentials lifts its text ({@code text_offset_y}).
     */
    static final class Font {
        final Typeface typeface;
        final int size;
        final int yOffset;
        /** The game font whose place this clean font takes, or null for a game font. */
        final Font reference;

        Font(Typeface typeface, int size, int yOffset) {
            this(typeface, size, yOffset, null);
        }

        private Font(Typeface typeface, int size, int yOffset, Font reference) {
            this.typeface = typeface != null ? typeface : Typeface.MONOSPACE;
            this.size = size;
            this.yOffset = yOffset;
            this.reference = reference;
        }

        /**
         * A clean font in place of a game font: its capitals as tall as the
         * game font's and its lines on the same baselines, so the layouts
         * made for the game font still fit.
         */
        static Font clean(Typeface typeface, Font game) {
            return new Font(typeface, game.size, game.yOffset, game);
        }

        boolean smooth() {
            return reference != null;
        }

        /** The same font {@code factor} times as large. */
        Font times(int factor) {
            Font game = reference != null ? reference : this;
            Font larger = new Font(game.typeface, game.size * factor, game.yOffset * factor);
            return reference != null ? clean(typeface, larger) : larger;
        }

        /** mkxp-z opens a font at 90% of the size the scripts ask for, cut to whole pixels. */
        int pixelSize() {
            return Math.max(1, (int) (size * 0.90f));
        }
    }

    /** Sizes of clean fonts, by the game font they stand for. */
    private static final Map<String, Float> CLEAN_SIZES = new HashMap<>();
    /** Capital height of a clean font at a size of 100. */
    private static final Map<Typeface, Float> CLEAN_CAPITALS = new HashMap<>();

    private final Canvas canvas;
    private final boolean smooth;
    private final Paint image = new Paint();
    private final Paint text = new Paint();
    private final Paint fill = new Paint();
    /** The game font a clean font stands for, measured for baselines. */
    private final Paint reference = new Paint();
    private Font current;
    private final Rect source = new Rect();
    private final Rect target = new Rect();
    private final Rect bounds = new Rect();
    private final RectF round = new RectF();

    Pixels(Canvas canvas) {
        this(canvas, false);
    }

    /** {@code smooth}: the canvas is at the screen's resolution and already scaled to game pixels. */
    Pixels(Canvas canvas, boolean smooth) {
        this.canvas = canvas;
        this.smooth = smooth;
        image.setFilterBitmap(false);
        image.setAntiAlias(false);
        // The game's fonts are pixel fonts: at their own size they need no smoothing.
        text.setAntiAlias(false);
        text.setSubpixelText(false);
        fill.setAntiAlias(smooth);
    }

    boolean smooth() {
        return smooth;
    }

    Canvas canvas() {
        return canvas;
    }

    void clear(int color) {
        canvas.drawColor(color);
    }

    void rect(int x, int y, int width, int height, int color) {
        fill.setColor(color);
        canvas.drawRect(x, y, x + width, y + height, fill);
    }

    /** A filled box with rounded corners, stepped as pixel art draws them (smooth on a smooth page). */
    void roundRect(int x, int y, int width, int height, int radius, int color) {
        if (width <= 0 || height <= 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        fill.setColor(color);
        round.set(x, y, x + width, y + height);
        canvas.drawRoundRect(round, r, r, fill);
    }

    /** A ring of the given thickness whose outer edge is {@code radius} from (cx, cy), stepped (no smoothing). */
    void ring(int cx, int cy, int radius, int thickness, int color) {
        if (radius <= 0 || thickness <= 0) return;
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(thickness);
        canvas.drawCircle(cx, cy, radius - thickness / 2f, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    /** A rounded outline of the given thickness inside the box. */
    void roundOutline(int x, int y, int width, int height, int radius, int thickness, int color) {
        if (width <= 0 || height <= 0 || thickness <= 0) return;
        float half = thickness / 2f;
        float r = Math.max(0, Math.min(radius, Math.min(width, height) / 2f) - half);
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(thickness);
        round.set(x + half, y + half, x + width - half, y + height - half);
        canvas.drawRoundRect(round, r, r, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    /** A box filled from {@code top} at its top edge to {@code bottom} at its bottom edge. */
    void gradient(int x, int y, int width, int height, int top, int bottom) {
        if (width <= 0 || height <= 0) return;
        fill.setShader(new LinearGradient(0, y, 0, y + height, top, bottom, Shader.TileMode.CLAMP));
        fill.setColor(0xff000000);
        canvas.drawRect(x, y, x + width, y + height, fill);
        fill.setShader(null);
    }

    /** A filled circle (smooth on a smooth page). */
    void circle(float cx, float cy, float radius, int color) {
        fill.setColor(color);
        canvas.drawCircle(cx, cy, radius, fill);
    }

    /** Another page's layer, made by {@link PixelView#layer}, drawn over the whole page. */
    void layer(Bitmap layer, int width, int height) {
        if (layer == null) return;
        source.set(0, 0, layer.getWidth(), layer.getHeight());
        target.set(0, 0, width, height);
        canvas.drawBitmap(layer, source, target, image);
    }

    /** A one-pixel outline inside the given box. */
    void outline(int x, int y, int width, int height, int color) {
        rect(x, y, width, 1, color);
        rect(x, y + height - 1, width, 1, color);
        rect(x, y + 1, 1, height - 2, color);
        rect(x + width - 1, y + 1, 1, height - 2, color);
    }

    void image(Bitmap bitmap, int x, int y) {
        if (bitmap != null) canvas.drawBitmap(bitmap, x, y, image);
    }

    void image(Bitmap bitmap, int sx, int sy, int width, int height, int x, int y) {
        if (bitmap == null) return;
        source.set(sx, sy, sx + width, sy + height);
        target.set(x, y, x + width, y + height);
        canvas.drawBitmap(bitmap, source, target, image);
    }

    /** Draws a picture scaled by a whole factor, still without smoothing. */
    void imageScaled(Bitmap bitmap, int sx, int sy, int width, int height, int x, int y, int factor) {
        if (bitmap == null) return;
        source.set(sx, sy, sx + width, sy + height);
        target.set(x, y, x + width * factor, y + height * factor);
        canvas.drawBitmap(bitmap, source, target, image);
    }

    /** Stretches part of a picture over a box, without smoothing: used to carry a background's edge outwards. */
    void stretch(Bitmap bitmap, int sx, int sy, int sw, int sh, int x, int y, int width, int height) {
        if (bitmap == null || width <= 0 || height <= 0) return;
        source.set(sx, sy, sx + sw, sy + sh);
        target.set(x, y, x + width, y + height);
        canvas.drawBitmap(bitmap, source, target, image);
    }

    /**
     * A screen-sized background picture drawn at (x, y) on a page that is
     * larger than it: its outer rows and columns are carried out to the
     * page's edges, so it fills the page without being scaled.
     */
    void backdrop(Bitmap picture, int x, int y, int pageWidth, int pageHeight, int fallback) {
        clear(fallback);
        extend(picture, x, y, pageWidth, pageHeight, true);
    }

    /**
     * Draws a screen-sized picture at (x, y) with its edge rows and columns
     * carried out to the page's edges; {@code down} also carries its last row
     * to the bottom.
     */
    void extend(Bitmap picture, int x, int y, int pageWidth, int pageHeight, boolean down) {
        if (picture == null) return;
        int w = picture.getWidth(), h = picture.getHeight();
        int right = pageWidth - x - w, below = down ? pageHeight - y - h : 0;
        stretch(picture, 0, 0, w, 1, x, 0, w, y);
        stretch(picture, 0, 0, 1, 1, 0, 0, x, y);
        stretch(picture, w - 1, 0, 1, 1, x + w, 0, right, y);
        stretch(picture, 0, 0, 1, h, 0, y, x, h);
        stretch(picture, w - 1, 0, 1, h, x + w, y, right, h);
        stretch(picture, 0, h - 1, w, 1, x, y + h, w, below);
        stretch(picture, 0, h - 1, 1, 1, 0, y + h, x, below);
        stretch(picture, w - 1, h - 1, 1, 1, x + w, y + h, right, below);
        image(picture, x, y);
    }

    /**
     * Pictures drawn after this take {@code color} as RGSS's Sprite#color
     * does: blended over each pixel by the colour's alpha, the picture's own
     * alpha kept. 0 draws them as they are again.
     */
    void tint(int color) {
        image.setColorFilter(color == 0 ? null : new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP));
    }

    void alpha(int alpha) {
        image.setAlpha(alpha);
    }

    /** Width of {@code value} in pixels. */
    int measure(Font font, String value) {
        apply(font);
        return advance(value == null ? "" : value, 0, value == null ? 0 : value.length());
    }

    /**
     * Writes one line inside a box, its capitals centred in the box's height,
     * with the game's shadow: the shadow colour one step right, down and
     * diagonally (2 game pixels), then the base colour on top.
     */
    void text(Font font, String value, int x, int y, int width, int height, int align, int base, int shadow) {
        if (value == null || value.isEmpty()) return;
        apply(font);
        String line = fit(value, width);
        int drawn = advance(line, 0, line.length());
        int left = align == CENTER ? x + (width - drawn) / 2 : align == RIGHT ? x + width - drawn : x;
        // Pixel fonts keep a tall empty band over their letters, so the line's
        // own height would sit them low: centre the capitals instead.
        text.getTextBounds("H", 0, 1, bounds);
        int capital = Math.max(1, -bounds.top);
        draw(line, left, y + (height + capital) / 2, base, shadow);
    }

    /**
     * Writes text where the game's scripts would with pbDrawTextPositions:
     * {@code x} is the left, centre or right edge, and the line's top is
     * {@code y} lifted by the font's offset, as Essentials' draw_text does.
     */
    void textAt(Font font, String value, int x, int y, int align, int base, int shadow) {
        if (value == null || value.isEmpty()) return;
        apply(font);
        int drawn = advance(value, 0, value.length());
        int left = align == CENTER ? x - drawn / 2 : align == RIGHT ? x - drawn : x;
        draw(value, left, y - font.yOffset - ascent(), base, shadow);
    }

    /**
     * Like {@link #textAt}, with Essentials' outline (pbDrawOutlineText): the
     * outline colour two pixels away in all eight directions.
     */
    void outlinedAt(Font font, String value, int x, int y, int align, int base, int outline) {
        if (value == null || value.isEmpty()) return;
        apply(font);
        int drawn = advance(value, 0, value.length());
        int left = align == CENTER ? x - drawn / 2 : align == RIGHT ? x - drawn : x;
        drawOutlined(value, left, y - font.yOffset - ascent(), base, outline);
    }

    /**
     * Like {@link #text}, one line centred in a box's height, with the
     * outline of {@link #outlinedAt} in place of the shadow.
     */
    void outlined(Font font, String value, int x, int y, int width, int height, int align, int base, int outline) {
        if (value == null || value.isEmpty()) return;
        apply(font);
        // The outline reaches two pixels past the letters on each side.
        String line = fit(value, width - 4);
        int drawn = advance(line, 0, line.length());
        int left = align == CENTER ? x + (width - drawn) / 2 : align == RIGHT ? x + width - 2 - drawn : x + 2;
        text.getTextBounds("H", 0, 1, bounds);
        int capital = Math.max(1, -bounds.top);
        drawOutlined(line, left, y + (height + capital) / 2, base, outline);
    }

    private void drawOutlined(String line, int left, int baseline, int base, int outline) {
        if (current != null && current.smooth()) {
            // A clean font takes a smooth stroke around its letters instead.
            text.setColor(outline);
            text.setStyle(Paint.Style.STROKE);
            text.setStrokeJoin(Paint.Join.ROUND);
            text.setStrokeWidth(3);
            glyphs(line, left, baseline);
            text.setStyle(Paint.Style.FILL);
            text.setColor(base);
            glyphs(line, left, baseline);
            return;
        }
        text.setColor(outline);
        for (int dy = -2; dy <= 2; dy += 2)
            for (int dx = -2; dx <= 2; dx += 2)
                if (dx != 0 || dy != 0) glyphs(line, left + dx, baseline + dy);
        text.setColor(base);
        glyphs(line, left, baseline);
    }

    private void draw(String line, int left, int baseline, int base, int shadow) {
        if (shadow != 0 && current != null && current.smooth()) {
            // One soft step for a clean font.
            text.setColor(shadow);
            glyphs(line, left + 1, baseline + 1);
        } else if (shadow != 0) {
            text.setColor(shadow);
            glyphs(line, left + 2, baseline);
            glyphs(line, left, baseline + 2);
            glyphs(line, left + 2, baseline + 2);
        }
        text.setColor(base);
        glyphs(line, left, baseline);
    }

    /**
     * Writes a line one character at a time, each advanced by a whole number
     * of pixels as FreeType's hinted advances are in mkxp-z. Android would
     * otherwise place pixel-font letters at fractional positions and round
     * them unevenly ("Nive l").
     */
    private void glyphs(String line, int left, int baseline) {
        if (current != null && current.smooth()) {
            canvas.drawText(line, left, baseline, text);
            return;
        }
        int x = left;
        for (int i = 0; i < line.length(); ) {
            int next = line.offsetByCodePoints(i, 1);
            canvas.drawText(line, i, next, x, baseline, text);
            x += Math.round(text.measureText(line, i, next));
            i = next;
        }
    }

    /** Width of part of a line with whole-pixel advances, as {@link #glyphs} lays it out. */
    private int advance(String value, int start, int end) {
        if (current != null && current.smooth()) return (int) Math.ceil(text.measureText(value, start, end));
        int width = 0;
        for (int i = start; i < end; ) {
            int next = value.offsetByCodePoints(i, 1);
            width += Math.round(text.measureText(value, i, next));
            i = next;
        }
        return width;
    }

    /**
     * Breaks text into lines no wider than {@code width}, at spaces and line
     * breaks; a word wider than a line is cut with "…". At most {@code max} lines,
     * the last one ending in "…" when text is left over.
     */
    java.util.List<String> wrap(Font font, String value, int width, int max) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (value == null || max <= 0) return lines;
        apply(font);
        java.util.List<String> all = new java.util.ArrayList<>();
        for (String paragraph : value.replace("\r", "").split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.trim().split(" +")) {
                if (word.isEmpty()) continue;
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (line.length() == 0 || advance(candidate, 0, candidate.length()) <= width) {
                    line.setLength(0);
                    line.append(candidate);
                } else {
                    all.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                }
            }
            all.add(line.toString());
        }
        for (int i = 0; i < all.size() && i < max; i++) lines.add(fit(all.get(i), width));
        if (all.size() > max) {
            String last = all.get(max - 1);
            lines.set(max - 1, fit(last + " …", width));
        }
        return lines;
    }

    /** Cuts a line to the width with "…" when it does not fit. */
    private String fit(String value, int width) {
        if (width <= 0 || advance(value, 0, value.length()) <= width) return value;
        String ellipsis = "…";
        int room = width - advance(ellipsis, 0, 1);
        int end = value.length();
        while (end > 0 && advance(value, 0, end) > room) end = value.offsetByCodePoints(end, -1);
        return value.substring(0, end) + ellipsis;
    }

    private void apply(Font font) {
        current = font;
        text.setTypeface(font.typeface);
        if (font.smooth()) {
            reference.setTypeface(font.reference.typeface);
            reference.setTextSize(font.reference.pixelSize());
            text.setTextSize(cleanSize(font));
            text.setAntiAlias(true);
            text.setSubpixelText(true);
        } else {
            text.setTextSize(font.pixelSize());
            text.setAntiAlias(false);
            text.setSubpixelText(false);
        }
    }

    /** How far above its line's top a line's baseline lies: the game font's, also for a clean font in its place. */
    private int ascent() {
        return (current != null && current.smooth() ? reference : text).getFontMetricsInt().ascent;
    }

    /** The size at which a clean font's capitals are as tall as its game font's. */
    private float cleanSize(Font font) {
        String key = System.identityHashCode(font.typeface) + "/" + System.identityHashCode(font.reference.typeface)
                + "/" + font.reference.pixelSize();
        Float size = CLEAN_SIZES.get(key);
        if (size != null) return size;
        reference.getTextBounds("H", 0, 1, bounds);
        int capital = Math.max(1, -bounds.top);
        Float at100 = CLEAN_CAPITALS.get(font.typeface);
        if (at100 == null) {
            Paint probe = new Paint();
            probe.setTypeface(font.typeface);
            probe.setTextSize(100);
            probe.getTextBounds("H", 0, 1, bounds);
            at100 = (float) Math.max(1, -bounds.top);
            CLEAN_CAPITALS.put(font.typeface, at100);
        }
        size = 100f * capital / at100;
        CLEAN_SIZES.put(key, size);
        return size;
    }

    /**
     * A window frame from a windowskin, stretched by its middle. A 192x128
     * skin is laid out as RPG Maker XP's (background on the left, frame at
     * x 128) and a 128x128 one as VX's (background in the top left quarter,
     * frame at x 64); any other skin, like Essentials' 48x48 menu frames, is
     * cut in three equal parts each way.
     */
    void window(Bitmap skin, int x, int y, int width, int height, int fallbackFill, int fallbackBorder) {
        if (skin == null) {
            rect(x, y, width, height, fallbackFill);
            outline(x, y, width, height, fallbackBorder);
            outline(x + 1, y + 1, width - 2, height - 2, fallbackBorder);
            return;
        }
        int frameX = rpgMakerFrame(skin);
        if (frameX > 0) {
            int background = frameX == 128 ? 128 : 64;
            source.set(0, 0, background, background);
            target.set(x + 2, y + 2, x + width - 2, y + height - 2);
            canvas.drawBitmap(skin, source, target, image);
            nine(skin, frameX, 0, 64, 64, 16, x, y, width, height, false);
            return;
        }
        int corner = Math.min(skin.getWidth(), skin.getHeight()) / 3;
        nine(skin, 0, 0, skin.getWidth(), skin.getHeight(), corner, x, y, width, height, true);
    }

    /** Where an RPG Maker skin keeps its frame (128 for XP, 64 for VX), or 0 for other skins. */
    static int rpgMakerFrame(Bitmap skin) {
        if (skin.getHeight() != 128) return 0;
        return skin.getWidth() == 192 ? 128 : skin.getWidth() == 128 ? 64 : 0;
    }

    private void nine(Bitmap skin, int sx, int sy, int sw, int sh, int corner, int x, int y, int width, int height,
            boolean middle) {
        int c = Math.min(corner, Math.min(width, height) / 2);
        int[] srcX = {sx, sx + corner, sx + sw - corner, sx + sw};
        int[] srcY = {sy, sy + corner, sy + sh - corner, sy + sh};
        int[] dstX = {x, x + c, x + width - c, x + width};
        int[] dstY = {y, y + c, y + height - c, y + height};
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                if (!middle && row == 1 && column == 1) continue;
                if (dstX[column + 1] <= dstX[column] || dstY[row + 1] <= dstY[row]) continue;
                source.set(srcX[column], srcY[row], srcX[column + 1], srcY[row + 1]);
                target.set(dstX[column], dstY[row], dstX[column + 1], dstY[row + 1]);
                canvas.drawBitmap(skin, source, target, image);
            }
        }
    }
}
