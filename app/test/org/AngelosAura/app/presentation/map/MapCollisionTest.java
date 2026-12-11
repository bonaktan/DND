package org.AngelosAura.app.presentation.map;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.math.Rectangle;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Cat;
import org.junit.jupiter.api.Test;

/** Exercises authored map collision, depth ordering, melee visibility, and transitions without a graphics context. */
class MapCollisionTest {
    private static final Path ASSETS = Path.of(System.getProperty("dnd.assets"));
    private static final float STEP = 0.25f;

    /**
     * Checks that each shipped map starts the player on its authored tile without a collision adjustment.
     *
     * <p>Time: O(n) average and worst case for n placement assertions, plus map loading and session setup.<br>
     * Space: O(1) average and worst case for assertion state, plus asset and session data.
     */
    @Test
    void shippedMapsStartAtTheirAuthoredPlayerSpawns() {
        var assets = GameAssets.load(ASSETS);
        for (var id : assets.maps().keySet()) {
            var selected = assets.forMap(id);
            var spawn = selected.playerSpawn();
            assertNotNull(spawn, id);
            var map = new GeometryMapLoader().load(selected.map());
            var session =
                    new GameSession(
                            map.getProperties().get("width", Integer.class),
                            map.getProperties().get("height", Integer.class),
                            new GameTuning(selected.tuning()),
                            selected,
                            TileCollisions.from(map));
            assertEquals(spawn.x(), session.player().x(), id);
            assertEquals(spawn.y(), session.player().y(), id);
        }
    }

    /**
     * Checks that Village2 draws each tagged scenery layer at its authored depth, from far to near.
     *
     * <p>Tracks the authored layer indices in a hash set and converts each returned world depth back to Tiled pixels.
     *
     * <p>Time: O(n) average and O(n^2) worst-case bound for n layer checks, plus loading and renderer preparation.<br>
     * Space: O(n) average and worst case for the index set.
     */
    @Test
    void villageSceneryUsesAuthoredDepthsAndSortsFromBackToFront() {
        var assets = GameAssets.load(ASSETS, "village2");
        var map = new GeometryMapLoader().load(assets.map());
        var layers = map.getLayers();
        var tagged = new HashSet<Integer>();
        for (int index = 0; index < layers.size(); index++) {
            if (layers.get(index).getProperties().containsKey("depthY")) {
                tagged.add(index);
            }
        }
        assertTrue(tagged.size() > 1, "The map needs multiple authored depths to exercise ordering");

        int mapHeight = map.getProperties().get("height", Integer.class) * map.getProperties().get("tileheight", Integer.class);
        int tileWidth = map.getProperties().get("tilewidth", Integer.class);
        var depths = MapRenderer.findDepthLayers(map);
        float previousDepth = Float.POSITIVE_INFINITY;
        for (var depth : depths) {
            assertTrue(tagged.remove(depth.index()), "Unexpected or duplicate depth layer at index " + depth.index());
            var layer = layers.get(depth.index());
            int authoredDepth = layer.getProperties().get("depthY", Integer.class);
            float actualDepth = mapHeight - depth.y() * tileWidth - layer.getRenderOffsetY();
            assertEquals(authoredDepth, actualDepth, 0.001f, layer.getName());
            assertTrue(depth.y() <= previousDepth, "Scenery should be ordered from far to near");
            previousDepth = depth.y();
        }
        assertTrue(tagged.isEmpty(), "Missing depth layers at indices " + tagged);
    }

    /** Verifies that a layer is retained when offset art extends into the camera view. */
    @Test
    void depthLayerRemainsVisibleWhenOffsetArtOverhangsItsTile() {
        int tileSize = 24;
        var map = new TiledMap();
        map.getProperties().put("height", 4);
        map.getProperties().put("tilewidth", tileSize);
        map.getProperties().put("tileheight", tileSize);
        var layer = new TiledMapTileLayer(4, 4, tileSize, tileSize);
        layer.getProperties().put("depthY", 2 * tileSize);
        layer.setOffsetX(12f);
        layer.setOffsetY(6f);
        var tile =
                new StaticTiledMapTile(
                        new TextureRegion() {
                            /** Supplies the overhanging art's width for bounds calculation. */
                            @Override
                            public int getRegionWidth() {
                                return 2 * tileSize;
                            }

                            /** Supplies the overhanging art's height for bounds calculation. */
                            @Override
                            public int getRegionHeight() {
                                return 3 * tileSize;
                            }
                        });
        tile.setOffsetX(6f);
        tile.setOffsetY(12f);
        layer.setCell(1, 1, new Cell().setTile(tile));
        map.getLayers().add(layer);

        var depth = MapRenderer.findDepthLayers(map).getFirst();
        assertTrue(depth.visibleIn(new Rectangle(3.5f, 4f, 0.125f, 0.125f)));
        assertFalse(depth.visibleIn(new Rectangle(3.5f, 0f, 0.125f, 0.125f)));

        layer.setParallaxX(0.5f);
        var parallaxDepth = MapRenderer.findDepthLayers(map).getFirst();
        assertTrue(parallaxDepth.visibleIn(new Rectangle(3.5f, 0f, 0.125f, 0.125f)));
    }

    /** Checks that solid terrain blocks attacks from either side of a wall. */
    @Test
    void terrainBlocksMeleeDamageInBothDirections() {
        var assets = GameAssets.load(ASSETS, "village");
        var map = new GeometryMapLoader().load(assets.map());
        var layer = (TiledMapTileLayer) map.getLayers().get("Terrain Base");
        var spawn = assets.skeletonSpawn().tile();
        var entry = new MapTeleport.Tile(spawn.x() - 1, spawn.y());
        var tile = new StaticTiledMapTile(layer.getCell(entry.x(), entry.y()).getTile().getTextureRegion());
        tile.getObjects().add(new RectangleMapObject(24f, 0f, 1f, 32f));
        layer.setCell(entry.x(), entry.y(), new Cell().setTile(tile));
        var session = new GameSession(100, 100, new GameTuning(), assets, TileCollisions.from(map));
        var skeleton = session.mobs().getLast();
        session.arriveAt(entry);
        session.inventory().selectItem(2);

        session.update(1, 0, true, 0.01f, null);
        for (int i = 0; i < 8; i++) {
            session.update(0, 0, STEP);
        }

        assertEquals(skeleton.maxHealth(), skeleton.health());
        assertEquals(session.player().maxHealth(), session.player().health());
    }

    /** Verifies that shore collision stops movement and rejects a drop with an overlapping footprint. */
    @Test
    void villageShoreStopsThePlayerAndBlocksOverlappingItemDrops() {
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
        float left =
                assets.playerHitboxes().stream()
                        .filter(hitbox -> hitbox.bottom() < 1f && hitbox.top() > 0f)
                        .map(TileCollisions.Hitbox::left)
                        .min(Float::compare)
                        .orElseThrow();
        assertEquals(22f - left, session.player().x(), 0.00001f);

        var item = new Item(assets.startingItem(), true);
        assertTrue(session.inventory().addItem(item));
        session.inventory().selectItem(3);
        session.dropSelectedItem(2f, 0.25f);
        assertSame(item, session.inventory().selectedItem());
        assertTrue(session.droppedItems().isEmpty());

        session.dropSelectedItem(0.0625f, 0.25f);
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

    /** Checks the authored maze walls and verifies that the center room can be exited. */
    @Test
    void pacmanWallsStopThePlayerButTheCenterRoomHasAnExit() {
        var assets = GameAssets.load(ASSETS, "pacman");
        var map = new GeometryMapLoader().load(assets.map());
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session =
                new GameSession(
                        map.getProperties().get("width", Integer.class),
                        map.getProperties().get("height", Integer.class),
                        tuning,
                        assets,
                        TileCollisions.from(map));

        for (int i = 0; i < 4; i++) {
            session.update(0, 1, STEP);
        }
        assertTrue(session.player().y() < 15f);

        for (int i = 0; i < 4; i++) {
            session.update(0, -1, STEP);
        }
        assertTrue(session.player().y() < 12f);
    }

    /**
     * Checks that Pacman spawns multiple cats and each completes its authored loop through the real maze.
     *
     * <p>Steps each cat at a fixed frame interval and tracks checkpoint changes through the debug route.
     *
     * <p>Time: O(c * f) average and worst-case frame checks for c cats and up to f frames each, plus simulation and map setup.<br>
     * Space: O(c) average and worst case for the cat list, plus simulation and map state.
     */
    @Test
    void pacmanCatsPatrolInOrderAndReturnToTheirSpawns() {
        var assets = GameAssets.load(ASSETS, "pacman");
        var map = new GeometryMapLoader().load(assets.map());
        var session =
                new GameSession(
                        map.getProperties().get("width", Integer.class),
                        map.getProperties().get("height", Integer.class),
                        new GameTuning(assets.tuning()),
                        assets,
                        TileCollisions.from(map));
        var cats = session.mobs().stream().filter(Cat.class::isInstance).toList();
        assertTrue(cats.size() > 1);
        assertEquals(assets.catPatrols().size(), cats.size());
        boolean tookDetour = false;
        for (int index = 0; index < cats.size(); index++) {
            var cat = cats.get(index);
            var patrol = assets.catPatrols().get(index);
            assertEquals((float) patrol.getFirst().x(), cat.x());
            assertEquals((float) patrol.getFirst().y(), cat.y());

            Mob.Waypoint previousGoal = null;
            int legsStarted = 0;
            for (int frame = 0; frame < 120 * 60 && legsStarted <= patrol.size(); frame++) {
                cat.simulateStep(1f / 60);
                var route = cat.plannedRoute();
                if (!route.isEmpty() && !route.getLast().equals(previousGoal)) {
                    var goal = route.getLast();
                    assertEquals(patrol.get((legsStarted + 1) % patrol.size()), goal);
                    tookDetour |= route.size() > 1;
                    previousGoal = goal;
                    legsStarted++;
                }
            }
            assertEquals(patrol.size() + 1, legsStarted, "Cat at " + cat.x() + ", " + cat.y() + " on patrol " + patrol);
        }
        assertTrue(tookDetour);
    }

    /** Verifies that entering the village door yields the intended destination and carries inventory across the transition. */
    @Test
    void villageDoorTriggersOnEntryAndCarriesInventoryToPacman() {
        var village = GameAssets.load(ASSETS, "village");
        var villageMap = new GeometryMapLoader().load(village.map());
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(100, 100, tuning, village, TileCollisions.from(villageMap));
        var door = village.teleports().getFirst();
        session.arriveAt(door.tile());
        session.update(0, 0, STEP);
        assertNull(session.takeTeleport());

        var inventory = session.inventory();
        inventory.selectItem(3);
        var loot = new Item(village.startingItem(), true);
        assertTrue(inventory.addItem(loot));
        session.arriveAt(new MapTeleport.Tile(door.tile().x(), door.tile().y() - 2));
        session.update(0, 1, STEP);
        assertTrue(session.player().y() >= door.tile().y() + 1);
        var teleport = session.takeTeleport();
        assertEquals(door, teleport);
        assertNull(session.takeTeleport());

        var pacman = village.forMap(teleport.targetMap());
        var pacmanMap = new GeometryMapLoader().load(pacman.map());
        var destination =
                new GameSession(
                        pacmanMap.getProperties().get("width", Integer.class),
                        pacmanMap.getProperties().get("height", Integer.class),
                        tuning,
                        pacman,
                        TileCollisions.from(pacmanMap),
                        inventory,
                        teleport.arrival());
        assertEquals(teleport.arrival().x(), destination.player().x());
        assertEquals(teleport.arrival().y(), destination.player().y());
        assertSame(inventory, destination.inventory());
        assertSame(loot, destination.inventory().selectedItem());
        assertNull(destination.inventory().itemAt(4));
    }

    /**
     * Checks that the player stops at the water's edge using Raven's authored hitbox at the rendered scale.
     *
     * <p>Time: O(1) average and worst case for the fixed number of simulation steps, plus asset loading and collision work.<br>
     * Space: O(1) average and worst case for assertion state, plus game and asset data.
     */
    @Test
    void ravenIdleHitboxCollidesAtTheRenderedScale() {
        var assets = GameAssets.load(ASSETS, "village");
        assertEquals(1, assets.playerHitboxes().size());
        var hitbox = assets.playerHitboxes().getFirst();
        int tileSize = 16;
        float spriteWidth = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(14, 6, tuning, assets, waterAt(assets, 14, 6, 3, 0, tileSize), null, new MapTeleport.Tile(7, 3));
        for (int i = 0; i < 4; i++) {
            session.update(0, -1, STEP);
        }
        assertEquals(0f, session.player().y());
        for (int i = 0; i < 4; i++) {
            session.update(-1, 0, STEP);
        }

        // The 32-pixel water tile spans two cells here.
        assertEquals(5f - hitbox.left() * spriteWidth, session.player().x(), 0.00001f);
    }

    /** Verifies that the cat's waypoint movement cannot cross animated water collision. */
    @Test
    void aCatCannotEnterTheAnimatedWaterEvenWhenItIsTheOnlyWaypoint() {
        var assets = GameAssets.load(ASSETS, "village");
        var tuning = new GameTuning();
        var session = new GameSession(2, 1, tuning, assets, waterAt(assets, 2, 1, 1, 0, 32), null, new MapTeleport.Tile(1, 0));
        var cat = Cat.spawnNearPlayer(0, 0, 2, 1, tuning, 1);
        session.addIndependentMob(cat);

        assertEquals(0f, session.player().x());
        for (int i = 0; i < 4; i++) {
            session.update(0, 0, STEP);
            assertEquals(0f, cat.x());
        }
    }

    /** Checks that a fast diagonal move stops at the water tile and slides along its edge. */
    @Test
    void aFastDiagonalMoveSlidesAlongAnIsolatedWaterTile() {
        var assets = GameAssets.load(ASSETS, "village");
        var session = new GameSession(10, 6, new GameTuning(), assets, waterAt(assets, 10, 6, 3, 2, 32), null, new MapTeleport.Tile(5, 3));
        var mob =
                new Mob(0f, 2f) {
                    /** Attempts a single large diagonal move across the test obstacle. */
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

    /** Extracts the authored animated water tile and uses it as the only obstacle in a test map. */
    private static TileCollisions waterAt(GameAssets assets, int columns, int rows, int x, int y, int tileSize) {
        var village = new GeometryMapLoader().load(assets.map());
        var terrain = (TiledMapTileLayer) village.getLayers().get("Terrain Base");
        var water = assertInstanceOf(AnimatedTiledMapTile.class, terrain.getCell(14, 0).getTile());
        var layer = new TiledMapTileLayer(columns, rows, tileSize, tileSize);
        layer.setCell(x, y, new Cell().setTile(water));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(layer);
        return TileCollisions.from(map);
    }

    /** Loads authored map geometry with size-only texture regions so tests can run without GPU textures. */
    private static final class GeometryMapLoader extends MapRenderer.RelativeTilesetMapLoader {
        /**
         * Loads authored map geometry without GPU textures.
         *
         * <p>Parses TMX and TSX definitions and uses a path-keyed hash map of size-only regions to resolve tile images.
         *
         * <p>Time: O(n) average and O(n^2) worst-case hash bound for n image entries, plus parsing and map construction.<br>
         * Space: O(n) for the region index, plus the parsed definitions and map.
         */
        TiledMap load(Path path) {
            var file = new FileHandle(path.toFile());
            root = xml.parse(file);
            var regions = new HashMap<String, TextureRegion>();
            for (var entry : root.getChildrenByName("tileset")) {
                var tilesetFile = getRelativeFileHandle(file, entry.getAttribute("source"));
                for (var tile : xml.parse(tilesetFile).getChildrenByName("tile")) {
                    var image = tile.getChildByName("image");
                    var imageFile = getRelativeFileHandle(tilesetFile, image.getAttribute("source"));
                    int width = image.getIntAttribute("width");
                    int height = image.getIntAttribute("height");
                    regions.put(
                            imageFile.path(),
                            new TextureRegion() {
                                /** Returns the image width authored in the TSX. */
                                @Override
                                public int getRegionWidth() {
                                    return width;
                                }

                                /** Returns the image height authored in the TSX. */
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
