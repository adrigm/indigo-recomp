// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.display;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.List;

/**
 * The wild Pokémon of the map the player is on, as the game's own encounter
 * list (the Radar) shows them: by how they are met, each species by its icon.
 * A species not seen yet is its black silhouette, one seen but not caught is
 * grey, and one caught keeps its colours and the Pokédex's caught mark.
 */
final class WildList {
    private static final int LABEL = 20, SPACE = 2;

    private WildList() {}

    static boolean any(ExplorationState.MapPosition position) {
        return position != null && !position.encounters.isEmpty();
    }

    /** How many of the species shown are caught, and how many there are, each counted once. */
    static int[] caught(ExplorationState.MapPosition position) {
        java.util.Set<String> all = new java.util.HashSet<>(), owned = new java.util.HashSet<>();
        if (position != null)
            for (ExplorationState.EncounterGroup group : position.encounters)
                for (ExplorationState.WildSpecies species : group.species) {
                    String key = species.icon == null ? species.name : species.icon;
                    all.add(key);
                    if (species.owned) owned.add(key);
                }
        return new int[]{owned.size(), all.size()};
    }

    /**
     * Draws the groups from the top of the box, each under its name, with the
     * icons at {@code size} pixels (the game's are 64, its own icons 32 drawn
     * twice as large). What does not fit is left out.
     */
    static void draw(Pixels pixels, GameArt art, Pixels.Font small, List<ExplorationState.EncounterGroup> groups,
            int x, int y, int width, int height, int size) {
        int step = size + SPACE;
        int perRow = Math.max(1, (width + SPACE) / step);
        int bottom = y + height;
        int top = y;
        Bitmap mark = art == null ? null : art.image(DexPage.DEX, "icon_own");
        for (ExplorationState.EncounterGroup group : groups) {
            if (top + LABEL + size > bottom) break;
            DaisyStyle.text(pixels, small, group.method, x, top, width, LABEL, Pixels.LEFT, DaisyStyle.YELLOW);
            top += LABEL;
            int rows = 0;
            for (int i = 0; i < group.species.size(); i++) {
                int row = i / perRow, column = i % perRow;
                int cy = top + row * step;
                if (cy + size > bottom) break;
                rows = row + 1;
                icon(pixels, art, mark, group.species.get(i), x + column * step, cy, size);
            }
            top += rows * step + 4;
        }
    }

    private static void icon(Pixels pixels, GameArt art, Bitmap mark, ExplorationState.WildSpecies species, int x,
            int y, int size) {
        String[] where = GameFiles.picture(species.icon);
        Bitmap sheet = where == null || art == null ? null : art.image(where[0], where[1]);
        if (sheet == null || sheet.getHeight() <= 0) {
            pixels.outline(x + 4, y + 4, size - 8, size - 8, DaisyStyle.DIM);
            return;
        }
        int frame = Math.min(sheet.getHeight(), sheet.getWidth());
        if (!species.seen) pixels.tint(Color.BLACK);
        else if (!species.owned) pixels.grey(true);
        pixels.stretch(sheet, 0, 0, frame, frame, x, y, size, size);
        pixels.tint(0);
        if (species.owned && mark != null) {
            int markSize = Math.min(mark.getWidth(), mark.getHeight());
            int shown = Math.min(markSize, Math.max(10, size / 3));
            pixels.stretch(mark, 0, 0, markSize, markSize, x + size - shown, y + size - shown, shown, shown);
        }
    }
}
