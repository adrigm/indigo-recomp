// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;

/**
 * The game's own menu sounds for the companion: moving the cursor, choosing,
 * going back and refusing. Read from the imported copy; silent when the copy lacks
 * them or the player turned them off in Ajustes.
 */
final class MenuSounds {
    static final int CURSOR = 0, DECISION = 1, CANCEL = 2, BUZZER = 3;
    /** Essentials 21 names, in the order above. */
    private static final String[] NAMES = {"GUI sel cursor", "GUI sel decision", "GUI sel cancel", "GUI sel buzzer"};
    private static final long FILE_LIMIT = 1024L * 1024;

    private final Context context;
    private final SoundPool pool;
    private final int[] sounds = new int[NAMES.length];
    private float volume = 0.8f;

    MenuSounds(Context context, GameFiles files) {
        this.context = context.getApplicationContext();
        pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        for (int index = 0; index < NAMES.length; index++) {
            File file = files.find(GameFiles.SE, NAMES[index], ".ogg", ".wav", ".mp3");
            sounds[index] = file != null && file.length() <= FILE_LIMIT ? pool.load(file.getPath(), 1) : 0;
        }
    }

    /** The game's sound effect volume, 0 to 100; menu sounds play at 80 of it, as in the game. */
    void setGameVolume(int percent) {
        volume = 0.8f * Math.max(0, Math.min(100, percent)) / 100f;
    }

    void play(int sound) {
        if (sound < 0 || sound >= sounds.length || sounds[sound] == 0 || volume <= 0
                || !GameSettings.panelSounds(context))
            return;
        pool.play(sounds[sound], volume, volume, 1, 0, 1f);
    }

    void release() {
        pool.release();
    }
}
