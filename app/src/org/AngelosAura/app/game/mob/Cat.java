package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;

/**
 * Follows an authored patrol or wanders between random map tiles along collision-checked routes.
 *
 * <p>Stores one route at a time and uses a tile graph to plan detours.
 *
 * <p>Time: O(1) average and worst case per steering segment, plus collision queries and route planning.<br>
 * Space: O(n + p) average and worst-case upper bound for n map tiles and p patrol checkpoints, including the search.
 */
public final class Cat extends Mob {
    public static final int DEFAULT_SPAWN_AREA_SIZE = 15;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private final List<Waypoint> patrol;
    private int nextCheckpoint = 1;
    private MobCollisions routeCollisions;
    private List<Waypoint> route;
    private int nextStep;

    /**
     * Creates a cat at the chosen spawn with the supplied footprint.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case beyond the supplied immutable patrol and footprint.
     */
    private Cat(int x, int y, int columns, int rows, GameTuning tuning, Stats stats, MobCollisions collisions, List<Waypoint> patrol) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        this.patrol = patrol;
        place(collisions, x, y);
    }

    /** Spawns a cat near the player using the default spawn area. */
    public static Cat spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, DEFAULT_SPAWN_AREA_SIZE);
    }

    /** Spawns a cat within the requested area using default stats. */
    public static Cat spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, spawnAreaSize, Stats.DEFAULT);
    }

    /** Spawns a cat with authored stats and no terrain collision restrictions. */
    public static Cat spawnNearPlayer(int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize, Stats stats) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, spawnAreaSize, stats, MobCollisions.EMPTY);
    }

    /**
     * Finds an open cat spawn near the player.
     *
     * <p>Flattens a clamped tile window into indices, starts at a random index, and scans cyclically. Skips the player's tile when alternatives exist
     * and returns null if it finds no spawn.
     *
     * <p>Time: Typically O(1) collision queries when an open tile is near the random start. Worst case O(n) queries for n tiles.<br>
     * Space: O(1) search state, plus collision scratch.
     */
    public static Cat spawnNearPlayer(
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
                return new Cat(x, y, columns, rows, tuning, stats, collisions, List.of());
            }
            spawnTile = (spawnTile + 1) % tileCount;
        }
        return null;
    }

    /**
     * Spawns a cat at the first checkpoint of an ordered, repeating patrol.
     *
     * <p>Copies the checkpoints and checks that consecutive origins, including the return to the first, are distinct and that the cat fits at each.
     *
     * <p>Time: O(p) average and worst-case work for p checkpoints, plus p collision queries.<br>
     * Space: O(p) average and worst case for the immutable patrol, plus collision scratch.
     */
    public static Cat spawnPatrolling(List<Waypoint> checkpoints, int columns, int rows, GameTuning tuning, Stats stats, MobCollisions collisions) {
        var patrol = List.copyOf(checkpoints);
        if (patrol.size() < 2) {
            throw new IllegalArgumentException("A cat patrol needs at least two checkpoints");
        }
        var previous = patrol.getLast();
        for (var point : patrol) {
            if (point.equals(previous)
                    || point.x() < 0
                    || point.x() >= columns
                    || point.y() < 0
                    || point.y() >= rows
                    || collisions.blocks(point.x(), point.y())) {
                throw new IllegalArgumentException("Invalid cat patrol checkpoint " + point);
            }
            previous = point;
        }
        var spawn = patrol.getFirst();
        return new Cat(spawn.x(), spawn.y(), columns, rows, tuning, stats, collisions, patrol);
    }

    /**
     * Returns a read-only view of the cat's unvisited waypoints in traversal order.
     *
     * <p>The view starts at the current route cursor and remains stable after the cat advances or replaces its route.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case for the view.
     */
    @Override
    public List<Waypoint> plannedRoute() {
        if (route == null || routeCollisions != movementCollisions()) {
            return List.of();
        }
        return Collections.unmodifiableList(route.subList(nextStep, route.size()));
    }

    /**
     * Advances the cat along successive segments toward its next destination.
     *
     * <p>Patrols cycle through checkpoints in order and advance only on arrival. Wanderers choose a random waypoint and allow a reachable fallback.
     * Both behaviors reuse the remaining distance after turns and arrivals. An unexpected collision discards the route and defers replanning until
     * the next step. An unreachable destination leaves the cat idle until its collision geometry changes.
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
                    route = findRoute(columns, rows, new Waypoint((int) (nextTile % columns), (int) (nextTile / columns)), true);
                } else {
                    route = findRoute(columns, rows, patrol.get(nextCheckpoint), false);
                }
                nextStep = 0;
            }
            if (route.isEmpty()) {
                return;
            }

            var waypoint = route.get(nextStep);
            float dx = waypoint.x() - x();
            float dy = waypoint.y() - y();
            float distance = (float) Math.hypot(dx, dy);
            if (remainingDistance < distance) {
                float fraction = remainingDistance / distance;
                if (!moveTo(x() + dx * fraction, y() + dy * fraction)) {
                    route = null;
                }
                return;
            }
            if (!moveTo(waypoint.x(), waypoint.y())) {
                route = null;
                return;
            }
            if (++nextStep == route.size()) {
                route = null;
                if (!patrol.isEmpty()) {
                    nextCheckpoint = (nextCheckpoint + 1) % patrol.size();
                }
            }
            remainingDistance -= distance;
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
