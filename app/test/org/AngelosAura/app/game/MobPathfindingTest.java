package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.mob.Chicken;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Verifies shared mob routing and the chicken's use of reachable alternatives. */
final class MobPathfindingTest {
    /** Checks that the shortest detour uses diagonals where the footprint clears the wall. */
    @Test
    void takesTheShortestDetourWithoutCuttingThroughTheWall() {
        var session = sessionWithWall(3, 56, new GameTuning());
        var skeleton = new Skeleton(0, 0);
        session.addMob(skeleton);

        var goal = new Waypoint(4, 0);
        var path = skeleton.findRoute(goal, false);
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

    /** Checks that an unreachable destination produces an empty route or a reachable alternative according to the caller's choice. */
    @Test
    void wandersWhenTheRequestedWaypointIsAcrossAnImpassableWall() {
        var tuning = new GameTuning();
        var session = sessionWithWall(1, 32, tuning);
        var chicken = Chicken.spawnNearPlayer(0, 0, 5, 1, tuning, 1);
        session.addMob(chicken);

        var goal = new Waypoint(4, 0);
        assertTrue(chicken.findRoute(goal, false).isEmpty());
        assertEquals(List.of(new Waypoint(1, 0)), chicken.findRoute(goal, true));
        assertTrue(chicken.plannedRoute().isEmpty());
        chicken.simulateStep(0.5f / tuning.get(CAT_SPEED));
        assertEquals(0.5f, chicken.x(), 1e-6f);
        assertEquals(0f, chicken.y());

        var remaining = chicken.plannedRoute();
        assertEquals(List.of(new Waypoint(1, 0)), remaining);
        assertThrows(UnsupportedOperationException.class, remaining::clear);
        chicken.simulateStep(0.5f / tuning.get(CAT_SPEED));
        assertTrue(chicken.plannedRoute().isEmpty());
    }

    /** Verifies that skeleton pursuit takes a detour and resumes direct steering within melee distance. */
    @Test
    void skeletonFollowsADetourAroundTheWall() {
        var tuning = new GameTuning();
        var session = sessionWithWall(3, 56, tuning);
        var skeleton = new Skeleton(0, 0);
        session.addMob(skeleton);
        var target = new Player(4, 0, 5, 3, tuning);
        float stopDistance = 0.7f;

        skeleton.chase(target, 0.1f, stopDistance);
        assertTrue(skeleton.plannedRoute().contains(new Waypoint(2, 2)));
        for (int step = 0; step < 40; step++) {
            skeleton.chase(target, 0.1f, stopDistance);
        }

        assertEquals(stopDistance, Math.hypot(skeleton.x() - target.x(), skeleton.y() - target.y()), 1e-5);
        assertTrue(skeleton.plannedRoute().isEmpty());
    }

    /** Checks that all four pursuit algorithms produce valid detours and handle disconnected targets. */
    @Test
    void everyPursuitSearchFindsACollisionFreeDetour() {
        var open = sessionWithWall(3, 56, new GameTuning());
        var blocked = sessionWithWall(1, 32, new GameTuning());
        Mob skeleton = new Skeleton(0, 0);
        Mob confined = new Skeleton(0, 0);
        open.addMob(skeleton);
        blocked.addMob(confined);
        var target = new Waypoint(4, 0);
        for (var search : Navigation.Search.values()) {
            var path = skeleton.findRoute(target, search);
            assertEquals(target, path.getLast());
            var previous = new Waypoint(0, 0);
            for (var point : path) {
                assertTrue(skeleton.movementCollisions().clearPath(previous.x(), previous.y(), point.x(), point.y()));
                previous = point;
            }
            assertTrue(confined.findRoute(target, search).isEmpty());
        }
    }

    /** Verifies that identical directed patrol legs reuse their immutable waypoint list. */
    @Test
    void patrolLegsAreSharedForTheSameFootprint() {
        var session = sessionWithWall(3, 56, new GameTuning());
        Mob skeleton = new Skeleton(0, 0);
        session.addMob(skeleton);
        var navigation = new Navigation(5, 3);
        var footprint = skeleton.movementCollisions();
        var start = new Waypoint(0, 0);
        var goal = new Waypoint(4, 0);

        var path = navigation.patrolLeg(footprint, start, goal);
        assertSame(path, navigation.patrolLeg(footprint, start, goal));
        assertEquals(goal, path.getLast());
        assertThrows(UnsupportedOperationException.class, path::clear);
        assertEquals(start, navigation.patrolLeg(footprint, goal, start).getLast());
        assertEquals(List.of(goal), navigation.patrolLeg(TileCollisions.MobCollisions.EMPTY, start, goal));
    }

    /** Checks that the patrol traverses each selected tree edge in both directions, including branch returns. */
    @Test
    void spanningPatrolWalksAndBacktracksAcrossTheCheapestConnections() {
        var navigation = new Navigation(12, 12);
        var home = new Waypoint(0, 0);
        var center = new Waypoint(2, 0);
        var upper = new Waypoint(2, 1);
        var right = new Waypoint(3, 0);
        var patrol = navigation.minimumSpanningPatrol(TileCollisions.MobCollisions.EMPTY, List.of(home, upper, right, center, home));

        assertEquals(List.of(home, center, upper, center, right, center), patrol);
    }

    /** Checks that a wall changes edge weights and an impassable wall confines the tree to its home component. */
    @Test
    void spanningPatrolWeighsWalkableDetoursAndSkipsDisconnectedCheckpoints() {
        var home = new Waypoint(1, 0);
        var across = new Waypoint(3, 0);
        var above = new Waypoint(0, 2);
        var nearby = new Waypoint(0, 0);
        var skeleton = new Skeleton(1, 0);
        sessionWithWall(3, 56, new GameTuning()).addMob(skeleton);
        var open = new Navigation(5, 3).minimumSpanningPatrol(skeleton.movementCollisions(), List.of(home, across, above));
        assertEquals(List.of(home, above, across, above), open);

        var confined = new Skeleton(1, 0);
        sessionWithWall(1, 32, new GameTuning()).addMob(confined);
        var closed = new Navigation(5, 1).minimumSpanningPatrol(confined.movementCollisions(), List.of(home, across, nearby));
        assertEquals(List.of(home, nearby), closed);
    }

    /**
     * Creates a session on a five-column test map with a narrow vertical wall.
     *
     * <p>Uses a geometry-only tile and the session's default mob footprint. The wall occupies x = 2.25 to 2.75.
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
