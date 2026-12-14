package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.Navigation;
import org.AngelosAura.app.game.map.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.map.TileCollisions.Movement;

/**
 * Follows an authored patrol or wanders between random map tiles along collision-checked routes.
 *
 * <p>Stores one route at a time and uses a tile graph to plan detours.
 *
 * <p>Time: O(s) average and worst case to follow s route segments, plus route planning and collision queries.<br>
 * Space: O(1) steering state, plus navigation and route storage.
 */
public final class Chicken extends Mob {
    public static final int DEFAULT_SPAWN_AREA_SIZE = 15;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private final List<Waypoint> patrol;
    private int nextCheckpoint = 1;
    private MobCollisions routeCollisions;
    private Route route;
    private boolean facingLeft;
    private final Movement facingMovement =
            (fromX, fromY, toX, toY) -> {
                if (toX != fromX) facingLeft = toX < fromX;
            };

    /** Creates a chicken at the chosen spawn with the supplied footprint. */
    private Chicken(int x, int y, int columns, int rows, GameTuning tuning, Stats stats, MobCollisions collisions, List<Waypoint> patrol) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        this.patrol = patrol;
        useNavigation(new Navigation(columns, rows));
        place(collisions, x, y);
    }

    /** Spawns a chicken near the player using the default spawn area. */
    public static Chicken spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, DEFAULT_SPAWN_AREA_SIZE);
    }

    /** Spawns a chicken within the requested area using default stats. */
    public static Chicken spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, spawnAreaSize, Stats.DEFAULT);
    }

    /** Spawns a chicken with authored stats and no terrain collision restrictions. */
    public static Chicken spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize, Stats stats) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, spawnAreaSize, stats, MobCollisions.EMPTY);
    }

    /**
     * Finds an open chicken spawn near the player.
     *
     * <p>Flattens a clamped tile window into indices, starts at a random index, and scans cyclically. Skips the player's tile when alternatives exist
     * and returns null if it finds no spawn.
     *
     * <p>Time: Typically O(1) collision queries when an open tile is near the random start. Worst case O(n) queries for n tiles.<br>
     * Space: O(1) search state, plus collision scratch.
     */
    public static Chicken spawnNearPlayer(
            int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize, Stats stats, MobCollisions collisions) {
        if (spawnAreaSize < 1) {
            throw new IllegalArgumentException("Spawn area size must be positive");
        }
        int spawnColumns = Math.min(columns, spawnAreaSize);
        int spawnRows = Math.min(rows, spawnAreaSize);
        int left = Math.clamp(playerX - spawnColumns / 2, 0, columns - spawnColumns);
        int bottom = Math.clamp(playerY - spawnRows / 2, 0, rows - spawnRows);
        long playerTile = (long) (playerY - bottom) * spawnColumns + playerX - left;
        long tileCount = (long) spawnColumns * spawnRows;
        long spawnTile = randomOtherTile(tileCount, playerTile);
        for (long checked = 0; checked < tileCount; checked++) {
            int x = left + (int) (spawnTile % spawnColumns);
            int y = bottom + (int) (spawnTile / spawnColumns);
            if ((tileCount == 1 || spawnTile != playerTile) && !collisions.blocks(x, y)) {
                return new Chicken(x, y, columns, rows, tuning, stats, collisions, List.of());
            }
            spawnTile = (spawnTile + 1) % tileCount;
        }
        return null;
    }

    /**
     * Spawns a chicken at the first checkpoint of an ordered, repeating patrol.
     *
     * <p>Copies the checkpoints and checks that consecutive origins, including the return to the first, are distinct and that the chicken fits at
     * each.
     *
     * <p>Time: O(p) average and worst-case work for p checkpoints, plus p collision queries.<br>
     * Space: O(p) average and worst case for the immutable patrol, plus collision scratch.
     */
    public static Chicken spawnPatrolling(
            List<Waypoint> checkpoints, int columns, int rows, GameTuning tuning, Stats stats, MobCollisions collisions) {
        var patrol = List.copyOf(checkpoints);
        if (patrol.size() < 2) {
            throw new IllegalArgumentException("A chicken patrol needs at least two checkpoints");
        }
        var previous = patrol.getLast();
        for (var point : patrol) {
            if (point.equals(previous)
                    || point.x() < 0
                    || point.x() >= columns
                    || point.y() < 0
                    || point.y() >= rows
                    || collisions.blocks(point.x(), point.y())) {
                throw new IllegalArgumentException("Invalid chicken patrol checkpoint " + point);
            }
            previous = point;
        }
        var spawn = patrol.getFirst();
        return new Chicken(spawn.x(), spawn.y(), columns, rows, tuning, stats, collisions, patrol);
    }

    /** Reports the last horizontal movement direction in constant time and space. */
    public boolean facingLeft() {
        return facingLeft;
    }

    /**
     * Returns a read-only view of the chicken's unvisited waypoints in traversal order.
     *
     * <p>The view starts at the current route cursor and remains stable after the chicken advances or replaces its route.
     */
    @Override
    public List<Waypoint> plannedRoute() {
        if (route == null || routeCollisions != movementCollisions()) {
            return List.of();
        }
        return route.remaining();
    }

    /**
     * Advances the chicken along successive segments toward its next destination.
     *
     * <p>Patrols cycle through checkpoints in order and advance only on arrival. Wanderers choose a random waypoint and allow a reachable fallback.
     * Patrols reuse immutable routes for authored legs. Both behaviors reuse the remaining distance after turns and arrivals. An unexpected collision
     * discards the route and defers replanning until the next step. An unreachable destination leaves the chicken idle until its collision geometry
     * changes.
     *
     * <p>Time: O(s) average and worst-case steering work for s attempted segments, plus collision queries and planning.<br>
     * Space: O(1) average and worst-case steering state, plus the route and collision scratch.
     */
    @Override
    protected void onSimulationStep(float seconds) {
        long tileCount = (long) columns * rows;
        if (tileCount == 1) {
            return;
        }
        if (routeCollisions != movementCollisions()) {
            routeCollisions = movementCollisions();
            route = null;
        }
        float remainingDistance = tuning.get(CAT_SPEED) * seconds;
        while (remainingDistance > 0f) {
            if (route == null) {
                if (patrol.isEmpty()) {
                    long currentTile = (long) (int) y() * columns + (int) x();
                    long nextTile = randomOtherTile(tileCount, currentTile);
                    route = new Route(findRoute(new Waypoint((int) (nextTile % columns), (int) (nextTile / columns)), true));
                } else {
                    var start = patrol.get(Math.floorMod(nextCheckpoint - 1, patrol.size()));
                    route = new Route(findPatrolLeg(start, patrol.get(nextCheckpoint)));
                }
            }
            if (!route.hasNext()) {
                return;
            }
            remainingDistance = route.advance(remainingDistance, facingMovement);
            if (remainingDistance < 0f) {
                route = null;
            } else if (!route.hasNext()) {
                route = null;
                if (!patrol.isEmpty()) {
                    nextCheckpoint = (nextCheckpoint + 1) % patrol.size();
                }
            }
        }
    }

    /**
     * Draws a uniformly random tile other than the excluded tile when possible.
     *
     * <p>Draws from a range one shorter and increments indices at or above the excluded tile to skip the gap.
     *
     * <p>Time: Expected O(1) for the draw and worst-case O(1) for the index mapping. The generator itself can retry.<br>
     * Space: O(1) for the sampled index.
     */
    private static long randomOtherTile(long tileCount, long excludedTile) {
        if (tileCount == 1) {
            return 0;
        }
        long tile = ThreadLocalRandom.current().nextLong(tileCount - 1);
        return tile < excludedTile ? tile : tile + 1;
    }
}
