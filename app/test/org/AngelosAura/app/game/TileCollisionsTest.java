package org.AngelosAura.app.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import java.util.List;
import org.junit.jupiter.api.Test;

final class TileCollisionsTest {
    private static final int TILE_SIZE = 24;

    @Test
    void findsTheFirstContactInEitherDirectionAndStillSlides() {
        var layer = new TiledMapTileLayer(12, 12, TILE_SIZE, TILE_SIZE);
        var wall = solidTile(TILE_SIZE);
        layer.setCell(0, 0, new Cell().setTile(wall));
        layer.setCell(4, 3, new Cell().setTile(wall));
        layer.setCell(7, 3, new Cell().setTile(wall));
        layer.setCell(10, 9, new Cell().setTile(wall));
        var collisions = collisionsFor(layer);
        var point = collisions.forMob(List.of(new TileCollisions.Hitbox(0f, 0f, 0f, 0f)));

        assertEquals(
                new TileCollisions.Position(4f, 3.25f), point.move(-1f, 3.25f, 10f, 3.25f, null));
        assertEquals(
                new TileCollisions.Position(8f, 3.25f), point.move(10f, 3.25f, -1f, 3.25f, null));
        assertEquals(new TileCollisions.Position(4f, 4.5f), point.move(1f, 2f, 7f, 4.5f, null));
        assertTrue(collisions.overlaps(3.75f, 3.25f, 0.5f, 0.5f));
        assertFalse(collisions.overlaps(3.5f, 3.25f, 0.5f, 0.5f));
        assertTrue(collisions.forMob(List.of()).blocks(-0.25f, 0.25f));
    }

    @Test
    void stillChecksAnOversizedRectangleAndAQuerySpanningManyBuckets() {
        var layer = new TiledMapTileLayer(12, 12, TILE_SIZE, TILE_SIZE);
        layer.setCell(4, 3, new Cell().setTile(solidTile(TILE_SIZE)));
        var collisions = collisionsFor(layer);
        assertFalse(collisions.clearPath(-1_000f, 3.5f, 1_000f, 3.5f));
        assertTrue(collisions.clearPath(-1_000f, 4.5f, 1_000f, 4.5f));

        layer.setCell(0, 0, new Cell().setTile(solidTile(1_000 * TILE_SIZE)));
        var withWideWall = collisionsFor(layer);
        assertTrue(withWideWall.overlaps(900.5f, 0.5f, 0.25f, 0.25f));
        assertFalse(withWideWall.clearPath(900.5f, -1f, 900.5f, 2f));
    }

    private static TileCollisions collisionsFor(TiledMapTileLayer layer) {
        var map = new TiledMap();
        map.getProperties().put("tilewidth", TILE_SIZE);
        map.getLayers().add(layer);
        return TileCollisions.from(map);
    }

    private static StaticTiledMapTile solidTile(int width) {
        var tile =
                new StaticTiledMapTile(
                        new TextureRegion() {
                            @Override
                            public int getRegionWidth() {
                                return TILE_SIZE;
                            }

                            @Override
                            public int getRegionHeight() {
                                return TILE_SIZE;
                            }
                        });
        tile.getObjects().add(new RectangleMapObject(0f, 0f, width, TILE_SIZE));
        return tile;
    }
}
