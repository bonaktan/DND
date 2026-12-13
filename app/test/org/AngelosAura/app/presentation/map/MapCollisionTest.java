package org.AngelosAura.app.presentation.map;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.MapGroupLayer;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTile;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.AnimatedTiledMapTile;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Array;
import java.nio.file.Path;
import java.util.List;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Exercises map collision, depth ordering, melee visibility, and transitions without a graphics context. */
class MapCollisionTest {
    private static final Path UNUSED_PATH = Path.of("unused");
    private static final float STEP = 0.25f;

    /** Checks that only occupied tiles on the marked, visible puzzle layer become interactive doors. */
    @Test
    void extractsMemoizationDoorsFromTheMarkedTileLayer() {
        var map = new TiledMap();
        var marked = new TiledMapTileLayer(6, 4, 32, 32);
        marked.getProperties().put("memoizationDoors", true);
        marked.setCell(2, 3, new Cell().setTile(geometryTile(32)));
        marked.setCell(5, 3, new Cell().setTile(geometryTile(32)));
        var decorative = new TiledMapTileLayer(6, 4, 32, 32);
        decorative.setCell(0, 3, new Cell().setTile(geometryTile(32)));
        map.getLayers().add(marked);
        map.getLayers().add(decorative);

        assertEquals(List.of(new MapTeleport.Tile(2, 3), new MapTeleport.Tile(5, 3)), MapRenderer.memoizationDoors(map));
        marked.setVisible(false);
        assertTrue(MapRenderer.memoizationDoors(map).isEmpty());
    }

    /**
     * Checks that tagged scenery layers use their configured offsets and sort from far to near.
     *
     * <p>Time: O(1) average and worst case for three fixed layers.<br>
     * Space: O(1) for the map and returned depths.
     */
    @Test
    void sceneryUsesConfiguredDepthsAndSortsFromBackToFront() {
        int tileSize = 24;
        var map = new TiledMap();
        map.getProperties().put("height", 4);
        map.getProperties().put("tilewidth", tileSize);
        map.getProperties().put("tileheight", tileSize);
        var near = new TiledMapTileLayer(4, 4, tileSize, tileSize);
        near.getProperties().put("depthY", 3 * tileSize);
        near.setOffsetY(tileSize / 2f);
        var far = new TiledMapTileLayer(4, 4, tileSize, tileSize);
        far.getProperties().put("depthY", tileSize);
        map.getLayers().add(near);
        map.getLayers().add(new TiledMapTileLayer(4, 4, tileSize, tileSize));
        map.getLayers().add(far);

        var depths = MapRenderer.findDepthLayers(map);
        assertEquals(2, depths.size());
        assertEquals(2, depths.getFirst().index());
        assertEquals(3f, depths.getFirst().y());
        assertEquals(0, depths.getLast().index());
        assertEquals(0.5f, depths.getLast().y());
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

    /**
     * Checks both oversized and local rectangles through short movement queries in the same index.
     *
     * <p>Time: O(1) average and worst case for the fixed synthetic arena.<br>
     * Space: O(1) for the fixed synthetic arena.
     */
    @Test
    void oversizedColliderAndLocalCollidersBothBlockMovement() {
        int tileSize = 32;
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        var layer = new TiledMapTileLayer(12, 10, tileSize, tileSize);
        var longWall = geometryTile(tileSize);
        longWall.getObjects().add(new RectangleMapObject(0f, 0f, 320 * tileSize, tileSize));
        layer.setCell(0, 2, new Cell().setTile(longWall));
        var localWall = geometryTile(tileSize);
        localWall.getObjects().add(new RectangleMapObject(0f, 0f, tileSize, tileSize));
        for (int x = 0; x < 12; x++) {
            layer.setCell(x, 8, new Cell().setTile(localWall));
        }
        layer.setCell(5, 5, new Cell().setTile(localWall));
        map.getLayers().add(layer);
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 20, PLAYER_ACCELERATION, 100));
        var session = new GameSession(12, 10, tuning, emptyAssets(), TileCollisions.from(map), null, new MapTeleport.Tile(5, 0));

        session.update(0, 1, STEP);
        assertEquals(1f, session.player().y());
        session.arriveAt(new MapTeleport.Tile(2, 5));
        session.update(1, 0, STEP);
        assertEquals(4f, session.player().x());
    }

    /**
     * Checks that a wall blocks attacks in both directions and that the same attacks land in open terrain.
     *
     * <p>Time: O(1) average and worst case for the fixed number of updates, plus collision work.<br>
     * Space: O(1) for the fixed arena.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void terrainBlocksMeleeDamageInBothDirections(boolean blocked) {
        var spawn = new MapTeleport.Tile(8, 8);
        var entry = new MapTeleport.Tile(7, 8);
        var skeletonSpawn = new GameAssets.SkeletonSpawn(spawn, UNUSED_PATH);
        var level = new GameAssets.MapDefinition(UNUSED_PATH, false, 1, Map.of(), List.of(), skeletonSpawn, List.of(), null);
        var sword = new GameAssets.ItemArtwork(UNUSED_PATH, UNUSED_PATH, false);
        // The player's footprint ends before the wall, which sits between the two attack centers.
        var footprint = new TileCollisions.Hitbox(0f, 0f, 0.5f, 0.5f);
        var assets = assets(Map.of("test", level), List.of(footprint), Map.of("guard-sword", sword));
        var wall = geometryTile(32);
        wall.getObjects().add(new RectangleMapObject(24f, 0f, 1f, 32f));
        var collisions = blocked ? obstacleAt(16, 16, entry.x(), entry.y(), 32, wall) : TileCollisions.EMPTY;
        var session = new GameSession(16, 16, new GameTuning(), assets, collisions, null, entry);
        var skeleton = session.mobs().getLast();
        assertEquals(entry.x(), session.player().x());

        session.update(0, 0, true, 0.01f, null);
        for (int i = 0; i < 8; i++) {
            session.update(0, 0, STEP);
        }

        assertEquals(blocked, skeleton.health() == skeleton.maxHealth());
        assertEquals(blocked, session.player().health() == session.player().maxHealth());
    }

    /**
     * Checks that a wall stops the player where it exists and permits passage beside it.
     *
     * <p>Time: O(1) average and worst case for the fixed number of steps, plus collision work.<br>
     * Space: O(1) for the fixed map.
     */
    @Test
    void wallsBlockMovementButLeaveOpenCellsPassable() {
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 60));
        var wall = geometryTile(32);
        wall.getObjects().add(new RectangleMapObject(0f, 0f, 32f, 32f));
        var collisions = obstacleAt(10, 8, 3, 2, 32, wall);
        var blocked = new GameSession(10, 8, tuning, emptyAssets(), collisions, null, new MapTeleport.Tile(1, 2));
        var open = new GameSession(10, 8, tuning, emptyAssets(), collisions, null, new MapTeleport.Tile(1, 3));

        for (int step = 0; step < 3; step++) {
            blocked.update(1, 0, STEP);
            open.update(1, 0, STEP);
        }

        assertEquals(2f, blocked.player().x());
        assertTrue(open.player().x() > 4f);
    }

    /**
     * Verifies that hidden tile layers and groups leave the spawn open while visible terrain still blocks it.
     *
     * <p>Time: O(1) average and worst case for the fixed map, plus collision construction and placement.<br>
     * Space: O(1) average and worst case for the fixed map, plus collision and session state.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hiddenTerrainDoesNotBlockPlayerSpawn(boolean hideGroup) {
        int tileSize = 32;
        var wall = geometryTile(tileSize);
        wall.getObjects().add(new RectangleMapObject(0f, 0f, tileSize, tileSize));
        var hidden = new TiledMapTileLayer(2, 1, tileSize, tileSize);
        hidden.setCell(0, 0, new Cell().setTile(wall));
        hidden.setVisible(hideGroup);
        var group = new MapGroupLayer();
        group.setVisible(!hideGroup);
        group.getLayers().add(hidden);
        var visible = new TiledMapTileLayer(2, 1, tileSize, tileSize);
        visible.setCell(1, 0, new Cell().setTile(wall));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(group);
        map.getLayers().add(visible);

        var session = new GameSession(2, 1, new GameTuning(), emptyAssets(), TileCollisions.from(map), null, new MapTeleport.Tile(1, 0));

        assertEquals(0f, session.player().x());
        assertEquals(0f, session.player().y());
    }

    /**
     * Checks that a visible decorative layer leaves room to spawn and move while foreground walls still block movement.
     *
     * <p>Time: O(1) average and worst case for the fixed map and movement steps, plus collision work.<br>
     * Space: O(1) average and worst case for the fixed map and session.
     */
    @Test
    void decorativeLayerAllowsSpawnAndMovement() {
        int tileSize = 32;
        var tile = geometryTile(tileSize);
        tile.getObjects().add(new RectangleMapObject(0f, 0f, tileSize, tileSize));
        var background = new TiledMapTileLayer(5, 1, tileSize, tileSize);
        background.getProperties().put("collision", false);
        for (int column = 0; column < background.getWidth(); column++) {
            background.setCell(column, 0, new Cell().setTile(tile));
        }
        var foreground = new TiledMapTileLayer(5, 1, tileSize, tileSize);
        foreground.setCell(3, 0, new Cell().setTile(tile));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(background);
        map.getLayers().add(foreground);
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 60));
        var session = new GameSession(5, 1, tuning, emptyAssets(), TileCollisions.from(map), null, new MapTeleport.Tile(1, 0));

        assertEquals(1f, session.player().x());
        session.update(1, 0, STEP);
        assertEquals(2f, session.player().x());
    }

    /** Checks that a blocked item drop preserves inventory and a smaller footprint fits. */
    @Test
    void rejectsAnOverlappingDropAndAcceptsOneThatFits() {
        var session = new GameSession(10, 6, new GameTuning(), emptyAssets(), waterAt(10, 6, 3, 2, 32), null, new MapTeleport.Tile(4, 2));
        var item = new Item("sample", true);
        assertTrue(session.inventory().addItem(item));

        session.dropSelectedItem(2f, 0.25f);
        assertSame(item, session.inventory().selectedItem());
        assertTrue(session.droppedItems().isEmpty());

        session.dropSelectedItem(0.5f, 0.25f);
        assertNull(session.inventory().selectedItem());
        assertEquals(List.of(new GameSession.DroppedItem(item, 4f, 2f)), session.droppedItems());
    }

    /**
     * Checks that the session spawns each configured cat and follows its patrol checkpoints in order.
     *
     * <p>Steps each cat at a fixed frame interval and tracks checkpoint changes through the debug route.
     *
     * <p>Time: O(c * f) average and worst-case frame checks for c cats and up to f frames each, plus simulation and map setup.<br>
     * Space: O(c) average and worst case for the cat list, plus simulation and map state.
     */
    @Test
    void catsPatrolInOrderAndLoopBackToTheirSpawns() {
        var patrols =
                List.of(
                        List.of(new Mob.Waypoint(1, 1), new Mob.Waypoint(4, 1), new Mob.Waypoint(4, 4)),
                        List.of(new Mob.Waypoint(1, 6), new Mob.Waypoint(4, 6)));
        var level = new GameAssets.MapDefinition(UNUSED_PATH, true, 1, Map.of(), List.of(), null, patrols, null);
        var assets = assets(Map.of("test", level), List.of(), Map.of());
        var tuning = new GameTuning(Map.of(CAT_SPEED, 6));
        var session = new GameSession(10, 10, tuning, assets);
        var cats = session.mobs().stream().filter(Cat.class::isInstance).toList();
        assertEquals(assets.catPatrols().size(), cats.size());
        for (int index = 0; index < cats.size(); index++) {
            var cat = cats.get(index);
            var patrol = assets.catPatrols().get(index);
            assertEquals((float) patrol.getFirst().x(), cat.x());
            assertEquals((float) patrol.getFirst().y(), cat.y());

            Mob.Waypoint previousGoal = null;
            int legsStarted = 0;
            for (int frame = 0; frame < 600 && legsStarted <= patrol.size(); frame++) {
                cat.simulateStep(1f / 60);
                var route = cat.plannedRoute();
                if (!route.isEmpty() && !route.getLast().equals(previousGoal)) {
                    var goal = route.getLast();
                    assertEquals(patrol.get((legsStarted + 1) % patrol.size()), goal);
                    previousGoal = goal;
                    legsStarted++;
                }
            }
            assertEquals(patrol.size() + 1, legsStarted, "Cat at " + cat.x() + ", " + cat.y() + " on patrol " + patrol);
        }
    }

    /** Verifies that crossing a trigger requests one transition and carries inventory to the configured arrival. */
    @Test
    void teleportTriggersOnEntryAndCarriesInventoryToTheDestination() {
        var door = new MapTeleport(new MapTeleport.Tile(5, 5), "next", new MapTeleport.Tile(2, 3));
        var source = new GameAssets.MapDefinition(UNUSED_PATH, false, 1, Map.of(), List.of(door), null, List.of(), null);
        var target = new GameAssets.MapDefinition(UNUSED_PATH, false, 1, Map.of(), List.of(), null, List.of(), null);
        var assets = assets(Map.of("test", source, "next", target), List.of(), Map.of());
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(12, 12, tuning, assets);
        session.arriveAt(door.tile());
        session.update(0, 0, STEP);
        assertNull(session.takeTeleport());

        var inventory = session.inventory();
        var loot = new Item("sample", true);
        assertTrue(inventory.addItem(loot));
        session.arriveAt(new MapTeleport.Tile(door.tile().x(), door.tile().y() - 2));
        session.update(0, 1, STEP);
        assertTrue(session.player().y() >= door.tile().y() + 1);
        var teleport = session.takeTeleport();
        assertEquals(door, teleport);
        assertNull(session.takeTeleport());

        var destination = new GameSession(12, 12, tuning, assets.forMap(teleport.targetMap()), TileCollisions.EMPTY, inventory, teleport.arrival());
        assertEquals(teleport.arrival().x(), destination.player().x());
        assertEquals(teleport.arrival().y(), destination.player().y());
        assertSame(inventory, destination.inventory());
        assertSame(loot, destination.inventory().selectedItem());
        assertNull(destination.inventory().itemAt(2));
    }

    /**
     * Checks that the player stops at the obstacle's edge using the configured hitbox at the rendered scale.
     *
     * <p>Time: O(1) average and worst case for the fixed number of simulation steps, plus collision work.<br>
     * Space: O(1) average and worst case for assertion state, plus game state.
     */
    @Test
    void configuredHitboxCollidesAtTheRenderedScale() {
        var hitbox = new TileCollisions.Hitbox(0.25f, 0f, 0.75f, 0.5f);
        var level = new GameAssets.MapDefinition(UNUSED_PATH, false, 1, Map.of(), List.of(), null, List.of(), null);
        var assets = assets(Map.of("test", level), List.of(hitbox), Map.of());
        int tileSize = 16;
        float spriteWidth = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(14, 6, tuning, assets, waterAt(14, 6, 3, 0, tileSize), null, new MapTeleport.Tile(7, 3));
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
        var assets = emptyAssets();
        var tuning = new GameTuning();
        var session = new GameSession(2, 1, tuning, assets, waterAt(2, 1, 1, 0, 32), null, new MapTeleport.Tile(1, 0));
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
        var assets = emptyAssets();
        var session = new GameSession(10, 6, new GameTuning(), assets, waterAt(10, 6, 3, 2, 32), null, new MapTeleport.Tile(5, 3));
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

    /** Builds an animated geometry-only obstacle that occupies 32 pixels on each axis. */
    private static TileCollisions waterAt(int columns, int rows, int x, int y, int tileSize) {
        var frame = geometryTile(32);
        var obstacle = new AnimatedTiledMapTile(0.25f, Array.with(frame));
        obstacle.getObjects().add(new RectangleMapObject(0f, 0f, 32f, 32f));
        return obstacleAt(columns, rows, x, y, tileSize, obstacle);
    }

    /**
     * Builds collisions from a single occupied cell.
     *
     * <p>Time: O(c * r) average and worst case for c columns and r rows.<br>
     * Space: O(c * r) for the tile layer.
     */
    private static TileCollisions obstacleAt(int columns, int rows, int x, int y, int tileSize, TiledMapTile obstacle) {
        var layer = new TiledMapTileLayer(columns, rows, tileSize, tileSize);
        layer.setCell(x, y, new Cell().setTile(obstacle));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(layer);
        return TileCollisions.from(map);
    }

    /** Supplies tile dimensions for collision conversion without a texture. */
    private static StaticTiledMapTile geometryTile(int size) {
        return new StaticTiledMapTile(
                new TextureRegion() {
                    /** Returns the tile's width in pixels. */
                    @Override
                    public int getRegionWidth() {
                        return size;
                    }

                    /** Returns the tile's height in pixels. */
                    @Override
                    public int getRegionHeight() {
                        return size;
                    }
                });
    }

    /** Supplies a map with no configured actors, items, or transitions. */
    private static GameAssets emptyAssets() {
        return new GameAssets(UNUSED_PATH, UNUSED_PATH, UNUSED_PATH, false, 1, Map.of(), null, Map.of());
    }

    /**
     * Supplies the selected test map and its explicit gameplay configuration.
     *
     * <p>Time: O(n) average and O(n^2) worst-case copying bound for n registry entries and hitboxes.<br>
     * Space: O(n) for the snapshots.
     */
    private static GameAssets assets(
            Map<String, GameAssets.MapDefinition> maps, List<TileCollisions.Hitbox> hitboxes, Map<String, GameAssets.ItemArtwork> items) {
        return new GameAssets(
                "test",
                maps,
                UNUSED_PATH,
                UNUSED_PATH,
                items,
                null,
                Map.of(),
                Mob.Stats.DEFAULT,
                Mob.Stats.DEFAULT,
                hitboxes,
                List.of(),
                Map.of(),
                Map.of());
    }
}
