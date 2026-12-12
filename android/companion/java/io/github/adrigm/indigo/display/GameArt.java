// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Pictures and fonts of the imported copy, decoded off the UI thread.
 *
 * <p>{@link #image} answers from memory at once: a picture that is not ready
 * yet returns null and every listener hears when it arrives, so a view draws
 * its own fallback meanwhile and simply draws again. Only the main thread
 * calls in.
 */
final class GameArt {
    interface Listener {
        void artChanged();
    }

    private static final long FILE_LIMIT = 2L * 1024 * 1024;
    private static final int SIDE_LIMIT = 2048;

    private final GameFiles files;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getAllocationByteCount();
        }
    };
    private final Set<String> missing = new HashSet<>();
    private final Set<String> pending = new HashSet<>();
    private final Map<String, Typeface> fonts = new HashMap<>();
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final ThreadPoolExecutor decoder = new ThreadPoolExecutor(0, 1, 8, TimeUnit.SECONDS,
            new LinkedBlockingDeque<>(), r -> new Thread(r, "indigo-art"));
    private boolean notifyQueued;
    private String menuSkin = PanelStyle.DEFAULT_SKIN;

    GameArt(File gameRoot) {
        files = new GameFiles(gameRoot);
    }

    GameFiles files() {
        return files;
    }

    /** The window frame the player chose in the game's options (a name in Graphics/Windowskins). */
    String menuSkin() {
        return menuSkin;
    }

    void setMenuSkin(String name) {
        String value = name == null || name.isEmpty() ? PanelStyle.DEFAULT_SKIN : name;
        if (value.equals(menuSkin)) return;
        menuSkin = value;
        changed();
    }

    void addListener(Listener listener) {
        listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * The picture {@code folder/name.png}, or null until it is ready (or if the
     * copy lacks it). With the app in English, the English edition's version
     * of an interface picture, where it has one.
     */
    Bitmap image(String folder, String name) {
        if (folder == null || name == null) return null;
        boolean english = Lang.english();
        String key = (english ? "en:" : "") + folder + "/" + name.toLowerCase(Locale.ROOT);
        Bitmap cached = images.get(key);
        if (cached != null || missing.contains(key) || !pending.add(key)) return cached;
        decoder.execute(() -> {
            Bitmap decoded = decode(files.find(folder, name, english, ".png"));
            main.post(() -> {
                pending.remove(key);
                if (decoded == null) missing.add(key);
                else images.put(key, decoded);
                if (decoded != null) changed();
            });
        });
        return null;
    }

    /** True once {@code folder/name.png} is known to be missing from the copy. */
    boolean lacks(String folder, String name) {
        return name == null || missing.contains((Lang.english() ? "en:" : "") + folder + "/"
                + name.toLowerCase(Locale.ROOT));
    }

    /**
     * A font of the copy's Fonts folder by file name ("power_green"), or null.
     * Fonts are small and needed for the first frame, so this reads them at once.
     */
    Typeface font(String name) {
        if (fonts.containsKey(name)) return fonts.get(name);
        Typeface typeface = null;
        File file = files.find(GameFiles.FONTS, name, ".ttf", ".otf");
        if (file != null && file.length() <= FILE_LIMIT) {
            try {
                typeface = Typeface.createFromFile(file);
            } catch (RuntimeException ignored) {
                // A damaged font leaves the view with its fallback font.
            }
        }
        fonts.put(name, typeface);
        return typeface;
    }

    private void changed() {
        if (notifyQueued) return;
        notifyQueued = true;
        // Several pictures usually arrive together; draw once for all of them.
        main.post(() -> {
            notifyQueued = false;
            for (Listener listener : listeners) listener.artChanged();
        });
    }

    private static Bitmap firstFrame(File file, int side) {
        try {
            android.graphics.BitmapRegionDecoder region =
                    android.graphics.BitmapRegionDecoder.newInstance(file.getPath(), false);
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                return region.decodeRegion(new android.graphics.Rect(0, 0, side, side), options);
            } finally {
                region.recycle();
            }
        } catch (java.io.IOException | RuntimeException | OutOfMemoryError ignored) {
            return null;
        }
    }

    private static Bitmap decode(File file) {
        // A sprite strip may be larger: only its first frame is decoded.
        if (file == null || file.length() > 4 * FILE_LIMIT) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0 || options.outHeight > SIDE_LIMIT
                || !"image/png".equals(options.outMimeType))
            return null;
        if (options.outWidth > SIDE_LIMIT || file.length() > FILE_LIMIT) {
            // An animated strip (frames side by side, as Pokémon sprites are): only its first frame.
            if (options.outWidth % options.outHeight != 0 || options.outWidth == options.outHeight) return null;
            return firstFrame(file, options.outHeight);
        }
        options.inJustDecodeBounds = false;
        options.inScaled = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try {
            return BitmapFactory.decodeFile(file.getPath(), options);
        } catch (OutOfMemoryError ignored) {
            return null;
        }
    }
}
