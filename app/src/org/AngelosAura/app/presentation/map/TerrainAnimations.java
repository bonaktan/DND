package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.MapGroupLayer;
import com.badlogic.gdx.maps.MapLayers;
import com.badlogic.gdx.maps.tiled.TiledMapImageLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.AngelosAura.app.presentation.assets.TextureAssets;

/**
 * Records the animation frames used to render a map's terrain snapshot.
 *
 * <p>Deduplicates animated tile definitions by identity at load time and stores their last sampled frame indices in a primitive array. Animated image
 * regions retain the exact texture sampled for the snapshot. A revision changes only when a sampled frame changes.
 *
 * <p>Time: O(a) average and worst case to sample a indexed animations, plus their frame selection work.<br>
 * Space: O(a) for indexed animations and their sampled frames.
 */
final class TerrainAnimations {
    private final AnimatedTiledMapTile[] tiles;
    private final int[] frames;
    private final List<ImageRegion> images = new ArrayList<>();
    private long revision;

    /**
     * Builds the index from the visible terrain layers after the map layout is finalized.
     *
     * <p>Time: O(n) average and O(n²) worst case for n layer and cell visits with identity hashing.<br>
     * Space: O(a + d) for a indexed animations and a layer nesting depth of d.
     */
    TerrainAnimations(MapLayers layers) {
        Set<AnimatedTiledMapTile> uniqueTiles = Collections.newSetFromMap(new IdentityHashMap<>());
        collect(layers, uniqueTiles);
        tiles = uniqueTiles.toArray(AnimatedTiledMapTile[]::new);
        frames = new int[tiles.length];
        Arrays.fill(frames, -1);
    }

    /**
     * Visits displayed layers and indexes only the animated tiles that are actually placed.
     *
     * <p>Time: O(n) average and O(n²) worst case for n layer and cell visits with identity hashing.<br>
     * Space: O(a + d) for a indexed animations and a layer nesting depth of d.
     */
    private void collect(MapLayers layers, Set<AnimatedTiledMapTile> uniqueTiles) {
        for (var layer : layers) {
            if (!layer.isVisible()) {
                continue;
            }
            if (layer instanceof MapGroupLayer group) {
                collect(group.getLayers(), uniqueTiles);
            } else if (layer instanceof TiledMapTileLayer tiles) {
                for (int y = 0; y < tiles.getHeight(); y++) {
                    for (int x = 0; x < tiles.getWidth(); x++) {
                        var cell = tiles.getCell(x, y);
                        if (cell != null && cell.getTile() instanceof AnimatedTiledMapTile tile) {
                            uniqueTiles.add(tile);
                        }
                    }
                }
            } else if (layer instanceof TiledMapImageLayer image && image.getTextureRegion() instanceof ImageRegion region) {
                images.add(region);
            }
        }
    }

    /**
     * Samples the current tiled-map clock and the supplied image clock and returns the terrain revision.
     *
     * <p>Time: O(a) average and worst case for a indexed animations, plus frame selection work.<br>
     * Space: O(1) extra state apart from frame references stored in the index.
     */
    long sample(long nowNanos) {
        boolean changed = false;
        for (int i = 0; i < tiles.length; i++) {
            int frame = tiles[i].getCurrentFrameIndex();
            if (frames[i] != frame) {
                frames[i] = frame;
                changed = true;
            }
        }
        for (var image : images) {
            changed |= image.sample(nowNanos);
        }
        if (changed) {
            revision++;
        }
        return revision;
    }

    /**
     * Supplies live or sampled textures for one embedded image animation.
     *
     * <p>Time: O(1) average and worst case for a sampled texture, plus frame selection for a live texture.<br>
     * Space: O(1) for the artwork reference and sampled texture.
     */
    static final class ImageRegion extends TextureRegion {
        private final TextureAssets artwork;
        private Texture sampled;
        private boolean useSampled;

        /**
         * Copies the authored region and keeps a reference to its animation.
         *
         * <p>Time: O(1) average and worst case.<br>
         * Space: O(1) for region metadata.
         */
        ImageRegion(TextureRegion still, TextureAssets artwork) {
            super(still);
            this.artwork = artwork;
        }

        /**
         * Stores the texture at the snapshot timestamp and reports a frame change.
         *
         * <p>Time: O(f) average and worst-case upper bound for f animation frames.<br>
         * Space: O(1) for the selected texture reference.
         */
        boolean sample(long nowNanos) {
            Texture next = artwork.current(nowNanos);
            boolean changed = sampled != next;
            sampled = next;
            return changed;
        }

        /**
         * Selects whether the renderer uses the sampled texture.
         *
         * <p>Time: O(1) average and worst case.<br>
         * Space: O(1) for the mode flag.
         */
        void useSampled(boolean useSampled) {
            this.useSampled = useSampled;
        }

        /**
         * Supplies the sampled texture for terrain snapshots and the current texture for ordinary rendering.
         *
         * <p>Time: O(1) average and worst case for sampled frames and up to O(f) for f live frames.<br>
         * Space: O(1) for the returned reference.
         */
        @Override
        public Texture getTexture() {
            return useSampled ? sampled : artwork.current();
        }
    }
}
