// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;

/**
 * A companion view drawn in game pixels on a small bitmap and shown scaled by
 * a whole factor without smoothing, like the game on the screen above.
 *
 * <p>Subclasses lay out in {@link #pixelWidth()} by {@link #pixelHeight()}
 * pixels and draw in {@link #paint}; {@link #redraw} asks for a new frame.
 * A tap arrives in the same pixels through {@link #tap}.
 *
 * <p>The page is drawn in the panel's theme ({@link PanelStyle#chosen}), or in
 * Añil's when it copies one of the game's screens ({@link #keepsGameLook}). A
 * smooth theme draws the page at the screen's resolution, still laid out in
 * game pixels, so that its clean font is sharp.
 */
abstract class PixelView extends View implements GameArt.Listener {
    /**
     * Smallest panel the layouts are made for, in game pixels: the game's
     * 512-wide party grid with room around it. The Thor's bottom screen
     * (1240x1080) and the panel over the game on one screen both get x2.
     */
    static final int MIN_WIDTH = 560, MIN_HEIGHT = 480;

    private final Paint blit = new Paint();
    private Bitmap frame;
    private Canvas frameCanvas;
    private boolean dirty = true;
    private int fixedScale;
    private int scale = 1;
    /** Screen pixels per game pixel in {@link #frame}: 1, or {@link #scale} for a smooth theme. */
    private int frameScale = 1;
    private int pixelsWide, pixelsHigh;
    private int offsetX, offsetY;
    /** How far a finger moves, in game pixels, before it drags instead of tapping. */
    private static final int DRAG_SLOP = 10;
    private int downX, downY;
    private boolean moved, dragging;
    protected GameArt art;

    PixelView(Context context) {
        super(context);
        blit.setFilterBitmap(false);
        blit.setAntiAlias(false);
        if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false);
    }

    /** The whole factor the panel chose for all its parts, so they match; 0 picks one from this view's size. */
    void setPixelScale(int value) {
        if (fixedScale == value) return;
        fixedScale = value;
        resize(getWidth(), getHeight());
    }

    /** The factor that fits a page of at least {@code MIN_WIDTH} by {@code MIN_HEIGHT} game pixels. */
    static int scaleFor(int width, int height) {
        return Math.max(1, Math.min(width / MIN_WIDTH, height / MIN_HEIGHT));
    }

    void setArt(GameArt value) {
        if (art == value) return;
        if (art != null && isAttachedToWindow()) art.removeListener(this);
        art = value;
        if (art != null && isAttachedToWindow()) art.addListener(this);
        redraw();
    }

    @Override public void artChanged() {
        redraw();
    }

    /**
     * A Pokémon's front picture, its first frame, centred on (cx, cy):
     * doubled when the game keeps it at half size (104 pixels or less), and
     * cut to its middle when it is larger than the box the game gives it.
     */
    void frontSprite(Pixels pixels, String path, int cx, int cy, int box) {
        Bitmap sheet = frontSheet(path);
        if (sheet == null) return;
        int size = Math.min(sheet.getHeight(), sheet.getWidth());
        if (size <= 104) {
            pixels.imageScaled(sheet, 0, 0, size, size, cx - size, cy - size, 2);
        } else if (size > box) {
            int cut = (size - box) / 2;
            pixels.image(sheet, cut, cut, box, box, cx - box / 2, cy - box / 2);
        } else {
            pixels.image(sheet, 0, 0, size, size, cx - size / 2, cy - size / 2);
        }
    }

    /**
     * A front picture as the Pokédex places it: its first frame at the same
     * size as {@link #frontSprite}, moved so that its visible part is
     * centred on (cx, cy), and cut to the box only when it is larger.
     */
    void centredFrontSprite(Pixels pixels, String path, int cx, int cy, int boxWidth, int boxHeight) {
        Bitmap sheet = frontSheet(path);
        if (sheet == null) return;
        int size = Math.min(sheet.getHeight(), sheet.getWidth());
        int zoom = size <= 104 ? 2 : 1, drawn = size * zoom;
        int[] solid = solidBounds(sheet, size);
        int dx = 0, dy = 0;
        if (solid != null) {
            dx = Math.floorDiv(zoom * (size - 1 - solid[2] - solid[0]), 2);
            dy = Math.floorDiv(zoom * (size - 1 - solid[3] - solid[1]), 2);
        }
        int left = cx + dx - drawn / 2, top = cy + dy - drawn / 2;
        boolean cut = drawn > boxWidth || drawn > boxHeight;
        if (cut) {
            pixels.canvas().save();
            pixels.canvas().clipRect(cx - boxWidth / 2, cy - boxHeight / 2, cx - boxWidth / 2 + boxWidth,
                    cy - boxHeight / 2 + boxHeight);
        }
        pixels.imageScaled(sheet, 0, 0, size, size, left, top, zoom);
        if (cut) pixels.canvas().restore();
    }

    private Bitmap frontSheet(String path) {
        String[] where = GameFiles.picture(path);
        return where == null || art == null ? null : art.image(where[0], where[1]);
    }

    private final java.util.WeakHashMap<Bitmap, int[]> solid = new java.util.WeakHashMap<>();

    /** The first frame's visible pixels: {left, top, right, bottom}, or null when it is all clear. */
    private int[] solidBounds(Bitmap sheet, int size) {
        if (solid.containsKey(sheet)) return solid.get(sheet);
        int[] row = new int[size];
        int left = size, top = size, right = -1, bottom = -1;
        for (int y = 0; y < size; y++) {
            sheet.getPixels(row, 0, size, 0, y, size, 1);
            for (int x = 0; x < size; x++) {
                if ((row[x] >>> 24) == 0) continue;
                if (x < left) left = x;
                if (x > right) right = x;
                if (y < top) top = y;
                bottom = y;
            }
        }
        int[] bounds = right < 0 ? null : new int[]{left, top, right, bottom};
        solid.put(sheet, bounds);
        return bounds;
    }

    int pixelWidth() {
        return frame == null ? 0 : pixelsWide;
    }

    int pixelHeight() {
        return frame == null ? 0 : pixelsHigh;
    }

    /** Whether this page copies one of the game's screens and keeps its look whatever the theme. */
    protected boolean keepsGameLook() {
        return false;
    }

    /** The look this page is drawn in. */
    PanelTheme theme() {
        return keepsGameLook() ? PanelTheme.GAME : PanelStyle.chosen();
    }

    /** The player chose another theme: draw the page again in it. */
    void themeChanged() {
        resize(getWidth(), getHeight());
        redraw();
    }

    /**
     * A bitmap for a layer of the page, as large as the page's frame; {@code old}
     * is kept when it already fits. Draw on it with {@link #pixelsOn} and put it
     * on the page with {@link Pixels#layer}.
     */
    Bitmap layer(Bitmap old) {
        int w = Math.max(1, pixelsWide * frameScale), h = Math.max(1, pixelsHigh * frameScale);
        if (old != null && old.getWidth() == w && old.getHeight() == h) return old;
        if (old != null) old.recycle();
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    }

    /** Draws on a layer from {@link #layer} in game pixels. */
    Pixels pixelsOn(Bitmap layer) {
        Canvas canvas = new Canvas(layer);
        canvas.scale(layer.getWidth() / (float) Math.max(1, pixelsWide), layer.getHeight() / (float) Math.max(1, pixelsHigh));
        return new Pixels(canvas, layer.getWidth() > pixelsWide);
    }

    int pixelScale() {
        return scale;
    }

    final void redraw() {
        dirty = true;
        invalidate();
    }

    /** Draws the page; the bitmap starts cleared to transparent. */
    protected abstract void paint(Pixels pixels);

    /** A tap at game pixel (x, y). Returns true when it did something. */
    protected boolean tap(int x, int y) {
        return false;
    }

    /**
     * A finger that went down at (x, y) has moved away: returns true to drag
     * from there, and then gets {@link #dragMove} and {@link #dragEnd} instead
     * of a tap.
     */
    protected boolean dragStart(int x, int y) {
        return false;
    }

    protected void dragMove(int x, int y) {}

    /** The finger lifted at (x, y), or the drag was cancelled when {@code cancelled}. */
    protected void dragEnd(int x, int y, boolean cancelled) {}

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (art != null) art.addListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        if (art != null) art.removeListener(this);
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        resize(width, height);
    }

    private void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        scale = fixedScale > 0 ? fixedScale : scaleFor(width, height);
        frameScale = theme().smooth ? scale : 1;
        pixelsWide = Math.max(1, width / scale);
        pixelsHigh = Math.max(1, height / scale);
        offsetX = (width - pixelsWide * scale) / 2;
        offsetY = (height - pixelsHigh * scale) / 2;
        int frameWidth = pixelsWide * frameScale, frameHeight = pixelsHigh * frameScale;
        if (frame == null || frame.getWidth() != frameWidth || frame.getHeight() != frameHeight) {
            if (frame != null) frame.recycle();
            frame = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888);
            frameCanvas = new Canvas(frame);
        }
        redraw();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (frame == null) return;
        PanelTheme theme = theme();
        if ((theme.smooth ? scale : 1) != frameScale) resize(getWidth(), getHeight());
        if (dirty) {
            dirty = false;
            frame.eraseColor(0);
            PanelTheme previous = PanelStyle.begin(theme);
            frameCanvas.save();
            frameCanvas.scale(frameScale, frameScale);
            try {
                paint(new Pixels(frameCanvas, frameScale > 1));
            } finally {
                frameCanvas.restore();
                PanelStyle.end(previous);
            }
        }
        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale / frameScale, scale / frameScale);
        canvas.drawBitmap(frame, 0, 0, blit);
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int x = frame == null ? 0 : (int) ((event.getX() - offsetX) / scale);
        int y = frame == null ? 0 : (int) ((event.getY() - offsetY) / scale);
        if (action == MotionEvent.ACTION_DOWN) {
            downX = x;
            downY = y;
            dragging = false;
            moved = false;
            return isEnabled();
        }
        if (frame == null) return super.onTouchEvent(event);
        if (action == MotionEvent.ACTION_MOVE) {
            if (!moved && Math.abs(x - downX) + Math.abs(y - downY) >= DRAG_SLOP) {
                moved = true;
                dragging = dragStart(downX, downY);
            }
            if (dragging) dragMove(x, y);
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            if (dragging) dragEnd(x, y, true);
            dragging = false;
            return true;
        }
        if (action != MotionEvent.ACTION_UP) return super.onTouchEvent(event);
        if (dragging) {
            dragging = false;
            dragEnd(x, y, false);
            return true;
        }
        if (x < 0 || y < 0 || x >= pixelsWide || y >= pixelsHigh) return false;
        boolean handled = tap(x, y);
        if (handled) performClick();
        return handled;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
