package org.AngelosAura.app.presentation.map;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Cat;
import org.junit.jupiter.api.Test;

class MapCollisionTest {
    private static final Path ASSETS = Path.of(System.getProperty("dnd.assets"));
    private static final float STEP = 0.25f;

    @Test
    void animatedVillageWaterStopsThePlayerAndBlocksOverlappingItemDrops() {
        var assets = GameAssets.load(ASSETS, "village");
        var map = new GeometryMapLoader().load(assets.map());
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session =
                new GameSession(
                        map.getProperties().get("width", Integer.class),
                        map.getProperties().get("height", Integer.class),
                        tuning,
                        assets,
                        TileCollisions.from(map));

        for (int i = 0; i < 20; i++) {
            session.update(0, -1, STEP);
        }
        assertEquals(0f, session.player().y());
        float initialX = session.player().x();
        for (int i = 0; i < 20; i++) {
            session.update(-1, 0, STEP);
        }
        assertTrue(session.player().x() < initialX);
        // Tile (14, 0) is deep water and the player's footprint touches its right edge.
        assertEquals(15f, session.player().x());

        var item = new Item(assets.startingItem(), true);
        assertTrue(session.inventory().addItem(item));
        session.inventory().selectItem(2);
        session.dropSelectedItem(2f, 0.25f);
        assertSame(item, session.inventory().selectedItem());
        assertTrue(session.droppedItems().isEmpty());

        session.dropSelectedItem(0.25f, 0.25f);
        assertNull(session.inventory().selectedItem());
        var drop = session.droppedItems().getFirst();
        assertEquals(session.player().x(), drop.x());
        assertEquals(session.player().y(), drop.y());

        session.update(1, 0, STEP);
        assertTrue(session.player().x() > drop.x());
        for (int i = 0; i < 3; i++) {
            session.update(-1, 0, STEP);
        }
        assertEquals(drop.x(), session.player().x());
        assertEquals(drop.y(), session.player().y());
    }

    @Test
    void aCatCannotEnterTheAnimatedWaterEvenWhenItIsTheOnlyWaypoint() {
        var assets = GameAssets.load(ASSETS, "village");
        var tuning = new GameTuning();
        var session = new GameSession(2, 1, tuning, assets, waterAt(assets, 2, 1, 1, 0));
        var cat = Cat.spawnNearPlayer(0, 0, 2, 1, tuning, 1);
        session.addIndependentMob(cat);

        assertEquals(0f, session.player().x());
        for (int i = 0; i < 4; i++) {
            session.update(0, 0, STEP);
            assertEquals(0f, cat.x());
        }
    }

    @Test
    void aFastDiagonalMoveSlidesAlongAnIsolatedWaterTile() {
        var assets = GameAssets.load(ASSETS, "village");
        var session =
                new GameSession(10, 6, new GameTuning(), assets, waterAt(assets, 10, 6, 3, 2));
        var mob =
                new Mob(0f, 2f) {
                    @Override
                    protected void onSimulationStep(float seconds) {
                        moveTo(7f, 4f);
                    }
                };
        session.addMob(mob);

        session.update(0, 0, STEP);

        assertEquals(2f, mob.x());
        assertEquals(4f, mob.y());
    }

    private static TileCollisions waterAt(GameAssets assets, int columns, int rows, int x, int y) {
        var village = new GeometryMapLoader().load(assets.map());
        var terrain = (TiledMapTileLayer) village.getLayers().get("Terrain Base");
        var water = assertInstanceOf(AnimatedTiledMapTile.class, terrain.getCell(14, 0).getTile());
        int tileSize = village.getProperties().get("tilewidth", Integer.class);
        var layer = new TiledMapTileLayer(columns, rows, tileSize, tileSize);
        layer.setCell(x, y, new Cell().setTile(water));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(layer);
        return TileCollisions.from(map);
    }

    private static final class GeometryMapLoader extends MapRenderer.RelativeTilesetMapLoader {
        TiledMap load(Path path) {
            var file = new FileHandle(path.toFile());
            root = xml.parse(file);
            var regions = new HashMap<String, TextureRegion>();
            for (var entry : root.getChildrenByName("tileset")) {
                var tilesetFile = getRelativeFileHandle(file, entry.getAttribute("source"));
                for (var tile : xml.parse(tilesetFile).getChildrenByName("tile")) {
                    var image = tile.getChildByName("image");
                    var imageFile =
                            getRelativeFileHandle(tilesetFile, image.getAttribute("source"));
                    int width = image.getIntAttribute("width");
                    int height = image.getIntAttribute("height");
                    regions.put(
                            imageFile.path(),
                            new TextureRegion() {
                                @Override
                                public int getRegionWidth() {
                                    return width;
                                }

                                @Override
                                public int getRegionHeight() {
                                    return height;
                                }
                            });
                }
            }
            return loadTiledMap(file, new Parameters(), regions::get);
        }
    }
}
