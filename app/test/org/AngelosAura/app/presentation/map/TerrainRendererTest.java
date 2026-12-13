package org.AngelosAura.app.presentation.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.MapGroupLayer;
import com.badlogic.gdx.maps.MapLayers;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.utils.Array;
import org.junit.jupiter.api.Test;

/**
 * Checks tile culling and the terrain animation state used for minimap caching.
 *
 * <p>Time: O(1) average and worst case for the fixed in-memory maps.<br>
 * Space: O(1) for the fixed fixtures.
 */
class TerrainRendererTest {
    /** Checks that the view can overlap oversized artwork after its cell has passed the left and bottom edges. */
    @Test
    void keepsArtBeyondTheRightAndTopOfItsCell() {
        int size = 24;
        var layer = new TiledMapTileLayer(12, 12, size, size);
        layer.setCell(2, 3, new Cell().setTile(tile(4 * size, 5 * size, 0, 0)));
        var bounds = TerrainRenderer.measureArtwork(layer);

        assertTrue(TerrainRenderer.firstCell(5.5f * size, size, bounds.x + bounds.width, layer.getWidth()) <= 2);
        assertTrue(TerrainRenderer.firstCell(7.5f * size, size, bounds.y + bounds.height, layer.getHeight()) <= 3);
        assertEquals(3, TerrainRenderer.firstCell(6f * size, size, bounds.x + bounds.width, layer.getWidth()));
        assertEquals(4, TerrainRenderer.firstCell(8f * size, size, bounds.y + bounds.height, layer.getHeight()));
    }

    /** Checks that an offset animation frame can extend into the view from a cell beyond the right or top edge. */
    @Test
    void includesNegativeOffsetsFromEveryAnimationFrame() {
        int size = 24;
        var layer = new TiledMapTileLayer(12, 12, size, size);
        var frames = Array.with(tile(size, size, 0, 0), tile(3 * size, 4 * size, -2 * size, -3 * size));
        layer.setCell(5, 6, new Cell().setTile(new AnimatedTiledMapTile(1f, frames)));
        var bounds = TerrainRenderer.measureArtwork(layer);

        assertTrue(TerrainRenderer.endCell(3.5f * size, size, bounds.x, layer.getWidth()) > 5);
        assertTrue(TerrainRenderer.endCell(3.5f * size, size, bounds.y, layer.getHeight()) > 6);
        assertEquals(5, TerrainRenderer.endCell(3f * size, size, bounds.x, layer.getWidth()));
        assertEquals(6, TerrainRenderer.endCell(3f * size, size, bounds.y, layer.getHeight()));
    }

    /**
     * Checks that a change to a displayed animation invalidates the snapshot exactly once per distinct sampled frame.
     *
     * <p>Uses a controlled animation clock, duplicate placements, and a hidden animated layer.
     *
     * <p>Time: O(1) average and worst case for the fixed test map.<br>
     * Space: O(1) for the fixed map and the frame controls.
     */
    @Test
    void terrainRevisionTracksDisplayedAnimationsOncePerFrame() {
        var layers = new MapLayers();
        var group = new MapGroupLayer();
        var visible = new TiledMapTileLayer(2, 1, 24, 24);
        var shown = new ControlledAnimation();
        visible.setCell(0, 0, new Cell().setTile(shown));
        visible.setCell(1, 0, new Cell().setTile(shown));
        group.getLayers().add(visible);
        layers.add(group);

        var hidden = new TiledMapTileLayer(1, 1, 24, 24);
        var obscured = new ControlledAnimation();
        hidden.setVisible(false);
        hidden.setCell(0, 0, new Cell().setTile(obscured));
        layers.add(hidden);

        var state = new TerrainAnimations(layers);
        long initial = state.sample(0);
        assertEquals(1, shown.samples);
        obscured.frame = 1;
        assertEquals(initial, state.sample(0));
        assertEquals(0, obscured.samples);
        shown.frame = 1;
        assertEquals(initial + 1, state.sample(0));
        assertEquals(initial + 1, state.sample(0));
        shown.frame = 0;
        assertEquals(initial + 2, state.sample(0));
    }

    /**
     * Provides deterministic animation frames without textures or wall-clock timing.
     *
     * <p>Time: O(1) average and worst case for the fixed two-frame fixture.<br>
     * Space: O(1) for the frames and counters.
     */
    private static final class ControlledAnimation extends AnimatedTiledMapTile {
        private int frame;
        private int samples;

        /**
         * Builds two geometry-only frames for use without a graphics context.
         *
         * <p>Time: O(1) average and worst case.<br>
         * Space: O(1) for the two frames.
         */
        ControlledAnimation() {
            super(1f, Array.with(tile(24, 24, 0, 0), tile(24, 24, 0, 0)));
        }

        /**
         * Returns the controlled frame and counts how often it is sampled.
         *
         * <p>Time: O(1) average and worst case.<br>
         * Space: O(1) for the sample counter.
         */
        @Override
        public int getCurrentFrameIndex() {
            samples++;
            return frame;
        }
    }

    /** Creates a tile with geometry only for testing culling without a graphics context. */
    private static StaticTiledMapTile tile(int width, int height, int offsetX, int offsetY) {
        var tile =
                new StaticTiledMapTile(
                        new TextureRegion() {
                            /** Returns the frame width used by the culling code. */
                            @Override
                            public int getRegionWidth() {
                                return width;
                            }

                            /** Returns the frame height used by the culling code. */
                            @Override
                            public int getRegionHeight() {
                                return height;
                            }
                        });
        tile.setOffsetX(offsetX);
        tile.setOffsetY(offsetY);
        return tile;
    }
}
