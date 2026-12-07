// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Loads the pause menu's own icons from the player's prepared copy, so the
 * panel shows Añil's art without the APK carrying any of it. Only two folders
 * are readable, and names are matched without case: the game asks for
 * "PlayercardA" while the file on disk is "playercardA.png".
 */
final class MenuArt implements PauseMenuPage.ArtLoader {
    static final String MENU = "Graphics/Pictures/DP Pause Menu";
    static final String ITEMS = "Graphics/Items";
    private static final long MAX_BYTES = 512L * 1024;

    private final File gameRoot;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<>(48);
    private final Map<String, Map<String, File>> folders = new HashMap<>();
    private final ThreadPoolExecutor decoder = new ThreadPoolExecutor(0, 1, 8, TimeUnit.SECONDS,
            new LinkedBlockingDeque<>(32), new ThreadPoolExecutor.DiscardOldestPolicy());

    MenuArt(File gameRoot) {
        this.gameRoot = gameRoot;
    }

    @Override
    public void load(String folder, String name, ImageView target) {
        String key = folder + "/" + name.toLowerCase(Locale.ROOT);
        target.setTag(key);
        Bitmap cached = images.get(key);
        target.setImageBitmap(cached);
        if (cached != null || !(MENU.equals(folder) || ITEMS.equals(folder))
                || !name.matches("[A-Za-z0-9_ -]{1,48}"))
            return;
        decoder.execute(() -> {
            Bitmap bitmap = images.get(key);
            if (bitmap == null) {
                bitmap = read(folder, name);
                if (bitmap != null) images.put(key, bitmap);
            }
            Bitmap result = bitmap;
            if (result != null)
                main.post(() -> {
                    if (key.equals(target.getTag()) && target.isAttachedToWindow())
                        target.setImageBitmap(result);
                });
        });
    }

    private Bitmap read(String folder, String name) {
        File file = find(folder, name + ".png");
        if (file == null || file.length() > MAX_BYTES) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outWidth > 512 || options.outHeight <= 0 || options.outHeight > 512)
            return null;
        return BitmapFactory.decodeFile(file.getPath());
    }

    /** Case-insensitive lookup inside one allowed folder, listed once. */
    private synchronized File find(String folder, String fileName) {
        Map<String, File> names = folders.get(folder);
        if (names == null) {
            names = new HashMap<>();
            try {
                File directory = new File(gameRoot, folder).getCanonicalFile();
                String root = gameRoot.getCanonicalPath() + File.separator;
                File[] files = directory.getPath().startsWith(root) ? directory.listFiles() : null;
                if (files != null)
                    for (File file : files)
                        if (file.isFile()) names.put(file.getName().toLowerCase(Locale.ROOT), file);
            } catch (IOException ignored) {
                // Unreadable folder: the panel falls back to text only.
            }
            folders.put(folder, names);
        }
        return names.get(fileName.toLowerCase(Locale.ROOT));
    }
}
