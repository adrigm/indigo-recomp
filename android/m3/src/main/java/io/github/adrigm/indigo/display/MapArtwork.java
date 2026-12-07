// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Draws the unlocked layers over the imported regional map at their native coordinates. */
final class MapArtwork implements ExplorationPanel.MapLoader {
    private static final String DIRECTORY = "Graphics/UI/Town Map/";
    private static final Pattern NAME = Pattern.compile("[^/\\\\]+\\.png", Pattern.CASE_INSENSITIVE);
    private static final long FILE_LIMIT = 8L * 1024 * 1024;
    private static final int PIXEL_LIMIT = 2_500_000;

    private final File gameRoot;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getAllocationByteCount();
        }
    };
    private final ThreadPoolExecutor decoder = new ThreadPoolExecutor(0, 1, 8, TimeUnit.SECONDS,
            new LinkedBlockingDeque<>(2), new ThreadPoolExecutor.DiscardOldestPolicy());

    MapArtwork(File gameRoot) {
        this.gameRoot = gameRoot;
    }

    @Override public void load(ExplorationState.MapPosition position, Callback callback) {
        if (position == null || !isMapPath(position.imagePath)) {
            callback.unavailable();
            return;
        }
        StringBuilder builder = new StringBuilder(position.imagePath);
        for (ExplorationState.Overlay layer : position.overlays) {
            builder.append('|').append(layer.imagePath).append('@').append(layer.x).append(',').append(layer.y);
        }
        String key = builder.toString();
        Bitmap cached = images.get(key);
        if (cached != null) {
            callback.loaded(cached, cached.getWidth(), cached.getHeight());
            return;
        }
        decoder.execute(() -> {
            Bitmap bitmap = images.get(key);
            if (bitmap == null) {
                bitmap = read(position);
                if (bitmap != null) images.put(key, bitmap);
            }
            Bitmap result = bitmap;
            ui.post(() -> {
                if (result == null) callback.unavailable();
                else callback.loaded(result, result.getWidth(), result.getHeight());
            });
        });
    }

    private Bitmap read(ExplorationState.MapPosition position) {
        Bitmap map = readPng(position.imagePath, !position.overlays.isEmpty());
        if (map == null || position.overlays.isEmpty()) return map;
        Canvas canvas = new Canvas(map);
        for (ExplorationState.Overlay layer : position.overlays) {
            Bitmap overlay = readPng(layer.imagePath, false);
            if (overlay != null) {
                canvas.drawBitmap(overlay, layer.x, layer.y, null);
                overlay.recycle();
            }
        }
        return map;
    }

    private static boolean isMapPath(String path) {
        return path != null && path.startsWith(DIRECTORY)
                && NAME.matcher(path.substring(DIRECTORY.length())).matches()
                && !path.contains("|") && !path.contains("@");
    }

    private Bitmap readPng(String path, boolean mutable) {
        if (!isMapPath(path)) return null;
        try {
            String root = gameRoot.getCanonicalPath() + File.separator;
            File source = new File(gameRoot, path).getCanonicalFile();
            if (!source.getPath().startsWith(root) || !isMapPath(source.getPath().substring(root.length()))
                    || !source.isFile() || source.length() > FILE_LIMIT) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(source.getPath(), options);
            if (options.outWidth <= 0 || options.outHeight <= 0
                    || options.outWidth > 4096 || options.outHeight > 4096
                    || (long) options.outWidth * options.outHeight > PIXEL_LIMIT
                    || !"image/png".equals(options.outMimeType)) return null;
            options.inJustDecodeBounds = false;
            options.inMutable = mutable;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(source.getPath(), options);
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        }
    }
}
