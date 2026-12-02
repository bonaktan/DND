package org.AngelosAura.app.presentation.map;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTile;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.renderers.OrthogonalTiledMapRenderer;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.ObjectMap;
import java.util.Collections;
import java.util.IdentityHashMap;

final class TerrainRenderer extends OrthogonalTiledMapRenderer {
    private final TerrainBatch terrainBatch;
    private final IdentityHashMap<TiledMapTileLayer, Boolean> groupableLayers =
            new IdentityHashMap<>();

    TerrainRenderer(TiledMap map, float unitScale) {
        this(map, unitScale, new TerrainBatch());
    }

    private TerrainRenderer(TiledMap map, float unitScale, TerrainBatch terrainBatch) {
        super(map, unitScale, terrainBatch);
        this.terrainBatch = terrainBatch;
        ownsBatch = true;
    }

    @Override
    public SpriteBatch getBatch() {
        return terrainBatch;
    }

    @Override
    public void renderTileLayer(TiledMapTileLayer layer) {
        if (!groupableLayers.computeIfAbsent(layer, TerrainRenderer::canGroupByTexture)) {
            super.renderTileLayer(layer);
            return;
        }

        terrainBatch.collecting = true;
        try {
            super.renderTileLayer(layer);
            terrainBatch.drawCollected();
        } finally {
            terrainBatch.collecting = false;
            for (FloatArray vertices : terrainBatch.byTexture.values()) {
                vertices.clear();
            }
        }
    }

    // Group draws within a layer only when tile quads cannot overlap.
    static boolean canGroupByTexture(TiledMapTileLayer layer) {
        var checkedTiles = Collections.newSetFromMap(new IdentityHashMap<TiledMapTile, Boolean>());
        for (int y = 0; y < layer.getHeight(); y++) {
            for (int x = 0; x < layer.getWidth(); x++) {
                var cell = layer.getCell(x, y);
                var tile = cell == null ? null : cell.getTile();
                if (tile != null && checkedTiles.add(tile) && !canGroupTile(tile, layer)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean canGroupTile(TiledMapTile tile, TiledMapTileLayer layer) {
        if (tile instanceof AnimatedTiledMapTile animation) {
            for (var frame : animation.getFrameTiles()) {
                if (!fitsCell(frame, layer)) {
                    return false;
                }
            }
            return true;
        }
        return tile instanceof StaticTiledMapTile staticTile && fitsCell(staticTile, layer);
    }

    private static boolean fitsCell(StaticTiledMapTile tile, TiledMapTileLayer layer) {
        var region = tile.getTextureRegion();
        float left = tile.getOffsetX();
        float bottom = tile.getOffsetY();
        return left >= 0f
                && bottom >= 0f
                && left + region.getRegionWidth() <= layer.getTileWidth()
                && bottom + region.getRegionHeight() <= layer.getTileHeight();
    }

    private static final class TerrainBatch extends SpriteBatch {
        private final ObjectMap<Texture, FloatArray> byTexture = new ObjectMap<>();
        private boolean collecting;

        @Override
        public void draw(Texture texture, float[] vertices, int offset, int count) {
            if (!collecting) {
                super.draw(texture, vertices, offset, count);
                return;
            }
            FloatArray collected = byTexture.get(texture);
            if (collected == null) {
                collected = new FloatArray();
                byTexture.put(texture, collected);
            }
            collected.addAll(vertices, offset, count);
        }

        void drawCollected() {
            for (var entry : byTexture) {
                FloatArray vertices = entry.value;
                if (vertices.notEmpty()) {
                    super.draw(entry.key, vertices.items, 0, vertices.size);
                }
            }
        }
    }
}
