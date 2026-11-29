package org.AngelosAura.app.presentation.map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.utils.Array;
import org.junit.jupiter.api.Test;

class TerrainRendererTest {
    @Test
    void groupsOnlyTilesThatStayWithinTheirCells() {
        int size = 32;
        var tile = new StaticTiledMapTile(region(size, size - 4));
        var layer = new TiledMapTileLayer(2, 2, size, size);
        layer.setCell(1, 1, new TiledMapTileLayer.Cell().setTile(tile));
        tile.setOffsetY(4);
        assertTrue(TerrainRenderer.canGroupByTexture(layer));

        tile.setOffsetY(5);
        assertFalse(TerrainRenderer.canGroupByTexture(layer));

        tile.setOffsetY(-1);
        assertFalse(TerrainRenderer.canGroupByTexture(layer));
    }

    @Test
    void groupsAnimatedTilesOnlyWhenEveryFrameFits() {
        int size = 32;
        var first = new StaticTiledMapTile(region(size, size));
        var second = new StaticTiledMapTile(region(size, size));
        var animation = new AnimatedTiledMapTile(0.1f, Array.with(first, second));
        var layer = new TiledMapTileLayer(2, 2, size, size);
        var stationary = new StaticTiledMapTile(region(size, size));
        layer.setCell(0, 0, new TiledMapTileLayer.Cell().setTile(stationary));
        layer.setCell(1, 1, new TiledMapTileLayer.Cell().setTile(animation));
        assertTrue(TerrainRenderer.canGroupByTexture(layer));

        var inactive = animation.getCurrentFrame() == first ? second : first;
        inactive.setOffsetX(1f);
        assertFalse(TerrainRenderer.canGroupByTexture(layer));
    }

    private static TextureRegion region(int width, int height) {
        return new TextureRegion() {
            @Override
            public int getRegionWidth() {
                return width;
            }

            @Override
            public int getRegionHeight() {
                return height;
            }
        };
    }
}
