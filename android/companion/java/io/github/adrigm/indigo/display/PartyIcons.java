// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Reads the first frame from a private icon sheet off the UI thread. */
final class PartyIcons implements PartyPanel.IconLoader {
    private static final String POKEMON = "Graphics/Pokemon/";
    private static final long MAX_BYTES = 2L * 1024 * 1024;
    private final File gameRoot;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<>(32);
    private final ThreadPoolExecutor decoder = new ThreadPoolExecutor(0, 1, 8, TimeUnit.SECONDS,
            new LinkedBlockingDeque<>(16), new ThreadPoolExecutor.DiscardOldestPolicy());

    PartyIcons(File gameRoot) {
        this.gameRoot = gameRoot;
    }

    @Override public void load(String path, ImageView target) {
        target.setTag(path);
        Bitmap cached = path == null ? null : images.get(path);
        target.setImageBitmap(cached);
        if (cached != null || !isIconPath(path))
            return;
        decoder.execute(() -> {
            Bitmap bitmap = images.get(path);
            if (bitmap == null) {
                bitmap = readIcon(path);
                if (bitmap != null)
                    images.put(path, bitmap);
            }
            Bitmap result = bitmap;
            if (result != null)
                main.post(() -> {
                    if (path.equals(target.getTag()) && target.isAttachedToWindow())
                        target.setImageBitmap(result);
                });
        });
    }

    private static boolean isIconPath(String path) {
        return path != null && path.endsWith(".png")
                && (path.startsWith(POKEMON + "Icons/") || path.startsWith(POKEMON + "Icons shiny/")
                        || path.startsWith(POKEMON + "Eggs/"));
    }

    @SuppressWarnings("deprecation")  // File-based region decoder is available on API 19.
    private Bitmap readIcon(String path) {
        try {
            File image = new File(gameRoot, path).getCanonicalFile();
            String root = gameRoot.getCanonicalPath() + File.separator;
            if (!image.getPath().startsWith(root) || !isIconPath(image.getPath().substring(root.length()))
                    || !image.isFile() || image.length() > MAX_BYTES)
                return null;
            BitmapRegionDecoder reader = BitmapRegionDecoder.newInstance(image.getPath(), false);
            if (reader == null)
                return null;
            try {
                int height = reader.getHeight();
                int width = reader.getWidth();
                if (height <= 0 || height > 256 || width <= 0 || width > 512)
                    return null;
                int firstFrame = Math.min(width, height);
                return reader.decodeRegion(new Rect(0, 0, firstFrame, height), new BitmapFactory.Options());
            } finally {
                reader.recycle();
            }
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        }
    }
}
