// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.content.Context;
import android.content.Intent;

import com.hatkid.mkxpz.AppPaths;
import com.hatkid.mkxpz.MainActivity;
import com.hatkid.mkxpz.launcher.GameInfo;

import io.github.adrigm.indigo.display.GameSettings;
import io.github.adrigm.indigo.display.Lang;
import io.github.adrigm.indigo.setup.AnilBundles;
import io.github.adrigm.indigo.setup.AnilPreparation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Where the app keeps its single prepared copy of Añil, and how it starts it.
 * The copy is either edition the bundle lock supports, the Spanish download
 * or the English translation; each keeps its saves in a folder of its own.
 */
public final class AnilGame {
    private static final String FOLDER = "anil";
    private static final String KEY_PATH = "prepared_path";

    /**
     * The name the engine gets, the same for both editions and languages.
     * mkxp-z guesses its encoding to convert it and, for "Pokémon Indigo",
     * opens a conversion it cannot do and crashes reading Game.ini; this one
     * it reads as UTF-8. The app's own screens use {@link #title()}.
     */
    private static final String ENGINE_TITLE = "Pokémon Añil";

    private AnilGame() {}

    /** The game's name in the app's language: Añil is Indigo in English. */
    static String title() {
        return Lang.t("Pokémon Añil", "Pokémon Indigo");
    }

    /**
     * Tells the language setting which edition the prepared copy holds, and
     * applies the language. Returns true when the language changed.
     */
    static boolean rememberEdition(Context context) {
        String language = find(context) != null ? edition(context).language : "";
        return GameSettings.setLanguage(context, GameSettings.EDITION_LANGUAGE, language);
    }

    /** The folder the wizard prepares into. */
    static File preparedFolder(Context context) {
        return new File(AppPaths.games(context), FOLDER);
    }

    /** The prepared copy to launch, or null when the player has not imported one yet. */
    static File find(Context context) {
        File own = preparedFolder(context);
        return launchable(own) ? own : null;
    }

    /** The hidden folder that holds the current copy for a moment while a re-import swaps it. */
    static File previousFolder(Context context) {
        return new File(AppPaths.games(context), "." + FOLDER + "-old");
    }

    /**
     * Puts the current copy back if a re-import was cut off right after moving
     * it aside. Call only while no preparation is running.
     */
    static void restoreInterruptedSwap(Context context) {
        File own = preparedFolder(context);
        File previous = previousFolder(context);
        if (!own.exists() && launchable(previous) && !previous.renameTo(own))
            android.util.Log.w("IndigoHome", "Could not restore the previous copy");
    }

    /** What the prepared copy holds; the Spanish edition when there is none yet. */
    public static AnilPreparation.Prepared edition(Context context) {
        return AnilPreparation.Prepared.read(preparedFolder(context));
    }

    /** The folder under files/saves of the prepared copy's edition. */
    public static String saveFolder(Context context) {
        return edition(context).saveFolder;
    }

    /** A prepared copy: the Android profile, both bundles and a preparation record. */
    static boolean launchable(File folder) {
        return folder.isDirectory()
                && new File(folder, "indigo-android.rb").isFile()
                && new File(folder, "mkxp.json").isFile()
                && new File(folder, AnilBundles.BASE).isFile()
                && new File(folder, AnilBundles.PLUGINS).isFile()
                && new File(folder, AnilPreparation.MARKER).isFile();
    }

    /**
     * Rewrites the prepared copy's Android profile where this version of the
     * app ships a different one. A failure leaves the old profile and the game
     * still starts. Call off the main thread and only while the game is closed.
     */
    static void refreshProfile(Context context, File folder) {
        try {
            int changed = AnilPreparation.refreshProfile(folder, profile(context));
            if (changed > 0)
                android.util.Log.i("IndigoHome", "Updated " + changed + " profile files of the prepared copy");
        } catch (IOException failure) {
            android.util.Log.w("IndigoHome", "Could not update the prepared copy's profile", failure);
        }
    }

    static Intent launchIntent(Context context, File folder) {
        GameInfo info = GameInfo.detect(folder, GameInfo.Source.INTERNAL);
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_GAME_PATH, folder.getAbsolutePath());
        intent.putExtra(MainActivity.EXTRA_GAME_TITLE, ENGINE_TITLE);
        intent.putExtra(MainActivity.EXTRA_GAME_ID, info != null ? info.id() : folder.getName());
        intent.putExtra(MainActivity.EXTRA_RGSS, 1);
        intent.putExtra(MainActivity.EXTRA_ONESHOT, false);
        return intent;
    }

    // ------------------------------------------------------------- assets

    /** The editions the wizard accepts, from tools/anil/bundle-lock.json. */
    static List<AnilBundles.Lock> editions(Context context) throws IOException {
        try {
            JSONObject json = new JSONObject(new String(asset(context, "indigo-setup/bundle-lock.json"),
                    StandardCharsets.UTF_8));
            if (json.getInt("schemaVersion") != 2) throw new IOException("Unsupported bundle lock.");
            JSONArray editions = json.getJSONArray("editions");
            List<AnilBundles.Lock> locks = new ArrayList<>();
            for (int i = 0; i < editions.length(); i++) locks.add(lock(editions.getJSONObject(i)));
            if (locks.isEmpty()) throw new IOException("The bundle lock lists no edition.");
            return locks;
        } catch (JSONException error) {
            throw new IOException("Bundle lock is not valid JSON.", error);
        }
    }

    private static AnilBundles.Lock lock(JSONObject edition) throws JSONException, IOException {
        JSONObject bundles = edition.getJSONObject("bundles");
        JSONObject canonical = edition.getJSONObject("outputCanonicalSha256");
        AnilBundles.Lock lock = new AnilBundles.Lock();
        lock.id = edition.getString("id");
        lock.label = edition.getString("label");
        lock.language = edition.getString("language");
        lock.saveFolder = edition.getString("saveFolder");
        // These go into the preparation record and name the save folder.
        if (!lock.id.matches("[a-z0-9.-]{1,32}") || !lock.language.matches("[a-z]{2}")
                || !lock.saveFolder.matches("[a-z0-9-]{1,40}"))
            throw new IOException("Unexpected edition in the bundle lock.");
        lock.baseSha256 = bundles.getJSONObject(AnilBundles.BASE).getString("sha256");
        lock.baseEntries = bundles.getJSONObject(AnilBundles.BASE).getInt("entries");
        lock.pluginsSha256 = bundles.getJSONObject(AnilBundles.PLUGINS).getString("sha256");
        lock.pluginEntries = bundles.getJSONObject(AnilBundles.PLUGINS).getInt("entries");
        JSONArray excluded = edition.getJSONArray("excludedPlugins");
        for (int i = 0; i < excluded.length(); i++) lock.excludedPlugins.add(excluded.getString(i));
        lock.baseOutputCanonicalSha256 = canonical.getString(AnilBundles.BASE);
        lock.pluginsOutputCanonicalSha256 = canonical.getString(AnilBundles.PLUGINS);
        return lock;
    }

    static AnilPreparation.Profile profile(Context context) throws IOException {
        AnilPreparation.Profile profile = new AnilPreparation.Profile();
        profile.mkxpJson = asset(context, "indigo-setup/mkxp.json");
        profile.androidRb = asset(context, "indigo-setup/android.rb");
        profile.socketRb = asset(context, "indigo-setup/socket.rb");
        profile.ipaddrRb = asset(context, "indigo-setup/ipaddr.rb");
        try {
            profile.appVersion = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            profile.appVersion = "";
        }
        return profile;
    }

    private static byte[] asset(Context context, String name) throws IOException {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }
}
