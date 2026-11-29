package org.AngelosAura.app.presentation.map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import org.junit.jupiter.api.Test;

class TerrainRendererTest {
    @Test
    void groupsOnlyTilesThatStayWithinTheirCells() {
        int size = 32;
        var region =
                new TextureRegion() {
                    @Override
                    public int getRegionWidth() {
                        return size;
                    }

                    @Override
                    public int getRegionHeight() {
                        return size - 4;
                    }
                };
        var tile = new StaticTiledMapTile(region);
        var layer = new TiledMapTileLayer(2, 2, size, size);
        layer.setCell(1, 1, new TiledMapTileLayer.Cell().setTile(tile));
        tile.setOffsetY(4);
        assertTrue(TerrainRenderer.canGroupByTexture(layer));

        tile.setOffsetY(5);
        assertFalse(TerrainRenderer.canGroupByTexture(layer));

        tile.setOffsetY(-1);
        assertFalse(TerrainRenderer.canGroupByTexture(layer));
    }
}
