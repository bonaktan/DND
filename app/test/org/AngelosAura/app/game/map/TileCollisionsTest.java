package org.AngelosAura.app.game.map;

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
import org.AngelosAura.app.game.GroundItem;
import org.junit.jupiter.api.Test;

/** Verifies collision contact, sliding, overlap, and spatial-grid fallbacks using small in-memory maps. */
final class TileCollisionsTest {
    private static final int TILE_SIZE = 24;

    /** Prevents a nearby pickup across a wall from being collected through it. */
    @Test
    void pickupRequiresClearPath() {
        var layer = new TiledMapTileLayer(12, 12, TILE_SIZE, TILE_SIZE);
        layer.setCell(4, 3, new Cell().setTile(solidTile(2)));
        assertFalse(GroundItem.touches(3.7f, 3f, 0.5, 3.3f, 3f, 3.3f, 3f, collisionsFor(layer)));
    }

    /** Checks that the first obstacle wins in either travel direction and that a diagonal movement preserves its free axis. */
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

        assertEquals(new TileCollisions.Position(4f, 3.25f), point.move(-1f, 3.25f, 10f, 3.25f, null));
        assertEquals(new TileCollisions.Position(8f, 3.25f), point.move(10f, 3.25f, -1f, 3.25f, null));
        assertEquals(new TileCollisions.Position(4f, 4.5f), point.move(1f, 2f, 7f, 4.5f, null));
        assertTrue(collisions.overlaps(3.75f, 3.25f, 0.5f, 0.5f));
        assertFalse(collisions.overlaps(3.5f, 3.25f, 0.5f, 0.5f));
        assertTrue(collisions.forMob(List.of()).blocks(-0.25f, 0.25f));
    }

    /** Verifies collision queries that fall back to the full rectangle list because the shape or query spans too many buckets. */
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

    /** Creates collision geometry for a single tile layer with the test tile size. */
    private static TileCollisions collisionsFor(TiledMapTileLayer layer) {
        var map = new TiledMap();
        map.getProperties().put("tilewidth", TILE_SIZE);
        map.getLayers().add(layer);
        return TileCollisions.from(map);
    }

    /** Creates a tile with an authored rectangle and fixed image dimensions for geometry-only tests. */
    private static StaticTiledMapTile solidTile(int width) {
        var tile =
                new StaticTiledMapTile(
                        new TextureRegion() {
                            /** Supplies the tile image width to the collision extractor. */
                            @Override
                            public int getRegionWidth() {
                                return TILE_SIZE;
                            }

                            /** Supplies the tile image height to the collision extractor. */
                            @Override
                            public int getRegionHeight() {
                                return TILE_SIZE;
                            }
                        });
        tile.getObjects().add(new RectangleMapObject(0f, 0f, width, TILE_SIZE));
        return tile;
    }
}
