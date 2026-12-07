// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Displays only an imported bitmap; the position marker is native UI. */
final class RegionalMapView extends View {
    private final Paint imagePaint = new Paint();
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF imageBounds = new RectF();
    private Bitmap bitmap;
    private int sourceWidth;
    private int sourceHeight;
    private Integer pinX;
    private Integer pinY;

    RegionalMapView(Context context) {
        super(context);
        setMinimumHeight(dp(150));
        setBackgroundColor(Color.rgb(21, 28, 40));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setImage(Bitmap bitmap, int sourceWidth, int sourceHeight) {
        this.bitmap = bitmap;
        this.sourceWidth = sourceWidth;
        this.sourceHeight = sourceHeight;
        invalidate();
    }

    void setPin(Integer x, Integer y) {
        pinX = x;
        pinY = y;
        invalidate();
    }

    boolean hasImage() { return bitmap != null && !bitmap.isRecycled(); }

    boolean hasPosition() {
        return hasImage() && sourceWidth > 0 && sourceHeight > 0
                && pinX != null && pinY != null && pinX >= 0 && pinY >= 0
                && pinX < sourceWidth && pinY < sourceHeight;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasImage() || getWidth() <= 0 || getHeight() <= 0) return;
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        float height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(width / bitmap.getWidth(), height / bitmap.getHeight());
        float drawWidth = bitmap.getWidth() * scale;
        float drawHeight = bitmap.getHeight() * scale;
        float left = getPaddingLeft() + (width - drawWidth) / 2f;
        float top = getPaddingTop() + (height - drawHeight) / 2f;
        imageBounds.set(left, top, left + drawWidth, top + drawHeight);
        canvas.drawBitmap(bitmap, null, imageBounds, imagePaint);
        if (!hasPosition()) return;
        float x = imageBounds.left + pinX / (float) sourceWidth * imageBounds.width();
        float y = imageBounds.top + pinY / (float) sourceHeight * imageBounds.height();
        float radius = dp(6);
        markerPaint.setColor(Color.rgb(12, 18, 30));
        canvas.drawCircle(x, y, radius + dp(3), markerPaint);
        markerPaint.setColor(Color.rgb(240, 243, 250));
        canvas.drawCircle(x, y, radius + dp(1), markerPaint);
        markerPaint.setColor(Color.rgb(242, 103, 113));
        canvas.drawCircle(x, y, radius, markerPaint);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
