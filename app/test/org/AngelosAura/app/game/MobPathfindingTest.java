package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.objects.RectangleMapObject;
import com.badlogic.gdx.maps.tiled.TiledMap;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer;
import com.badlogic.gdx.maps.tiled.TiledMapTileLayer.Cell;
import com.badlogic.gdx.maps.tiled.tiles.StaticTiledMapTile;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Verifies shared mob routing and the cat's use of reachable alternatives. */
final class MobPathfindingTest {
    /**
     * Checks that the shortest detour uses diagonals where the footprint clears the wall.
     *
     * <p>Time: O(s) average and worst case for s route steps checked, plus setup and planning.<br>
     * Space: O(1) average and worst case for the distance check.
     */
    @Test
    void takesTheShortestDetourWithoutCuttingThroughTheWall() {
        var session = sessionWithWall(3, 56, new GameTuning());
        var skeleton = new Skeleton(0, 0);
        session.addMob(skeleton);

        var goal = new Waypoint(4, 0);
        var path = skeleton.findRoute(5, 3, goal, false);
        assertEquals(goal, path.getLast());
        assertTrue(path.contains(new Waypoint(2, 2)));
        var previous = new Waypoint(0, 0);
        double distance = 0;
        for (var waypoint : path) {
            distance += Math.hypot(waypoint.x() - previous.x(), waypoint.y() - previous.y());
            previous = waypoint;
        }
        assertEquals(4 + 2 * Math.sqrt(2), distance, 1e-9);
    }

    /**
     * Checks that an unreachable destination produces an empty route or a reachable alternative according to the caller's choice.
     *
     * <p>Time: O(1) average and worst case for assertions, plus setup, planning, and simulation.<br>
     * Space: O(1) average and worst case for assertion state.
     */
    @Test
    void wandersWhenTheRequestedWaypointIsAcrossAnImpassableWall() {
        var tuning = new GameTuning();
        var session = sessionWithWall(1, 32, tuning);
        var cat = Cat.spawnNearPlayer(0, 0, 5, 1, tuning, 1);
        session.addMob(cat);

        var goal = new Waypoint(4, 0);
        assertTrue(cat.findRoute(5, 1, goal, false).isEmpty());
        assertEquals(List.of(new Waypoint(1, 0)), cat.findRoute(5, 1, goal, true));
        assertTrue(cat.plannedRoute().isEmpty());
        cat.simulateStep(0.5f / tuning.get(CAT_SPEED));
        assertEquals(0.5f, cat.x(), 1e-6f);
        assertEquals(0f, cat.y());

        var remaining = cat.plannedRoute();
        assertEquals(List.of(new Waypoint(1, 0)), remaining);
        assertThrows(UnsupportedOperationException.class, remaining::clear);
        cat.simulateStep(0.5f / tuning.get(CAT_SPEED));
        assertTrue(cat.plannedRoute().isEmpty());
    }

    /**
     * Creates a session on a five-column test map with a narrow vertical wall.
     *
     * <p>Uses a geometry-only tile and the session's default mob footprint. The wall occupies x = 2.25 to 2.75.
     *
     * <p>Time: O(r) average and worst case for the tile layer with r rows, plus session setup.<br>
     * Space: O(r) average and worst case for the tile layer, plus session state.
     */
    private static GameSession sessionWithWall(int rows, int wallHeight, GameTuning tuning) {
        int tileSize = 32;
        var tile =
                new StaticTiledMapTile(
                        new TextureRegion() {
                            /** Returns the image width in constant time and space. */
                            @Override
                            public int getRegionWidth() {
                                return tileSize;
                            }

                            /** Returns the image height in constant time and space. */
                            @Override
                            public int getRegionHeight() {
                                return tileSize;
                            }
                        });
        tile.getObjects().add(new RectangleMapObject(8, 0, 16, wallHeight));
        var layer = new TiledMapTileLayer(5, rows, tileSize, tileSize);
        layer.setCell(2, 0, new Cell().setTile(tile));
        var map = new TiledMap();
        map.getProperties().put("tilewidth", tileSize);
        map.getLayers().add(layer);
        var unused = Path.of("unused");
        var assets = new GameAssets(unused, unused, unused, false, 1, Map.of(), null, Map.of());
        return new GameSession(5, rows, tuning, assets, TileCollisions.from(map));
    }
}
