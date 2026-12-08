package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;

import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;

/** Wanders between randomly chosen map tiles and picks a new destination after hitting terrain. */
public final class Cat extends Mob {
    public static final int DEFAULT_SPAWN_AREA_SIZE = 15;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private int waypointX;
    private int waypointY;
    private boolean needsWaypoint;

    /** Creates a cat at the chosen spawn with the supplied map bounds, tuning, and stats. */
    private Cat(int x, int y, int columns, int rows, GameTuning tuning, Stats stats) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        waypointX = x;
        waypointY = y;
    }

    /** Spawns a cat near the player using the default spawn area. */
    public static Cat spawnNearPlayer(
            int playerX, int playerY, int columns, int rows, GameTuning tuning) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, DEFAULT_SPAWN_AREA_SIZE);
    }

    /** Spawns a cat within the requested area using default stats. */
    public static Cat spawnNearPlayer(
            int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize) {
        return spawnNearPlayer(
                playerX, playerY, columns, rows, tuning, spawnAreaSize, Stats.DEFAULT);
    }

    /** Spawns a cat with authored stats and no terrain collision restrictions. */
    public static Cat spawnNearPlayer(
            int playerX,
            int playerY,
            int columns,
            int rows,
            GameTuning tuning,
            int spawnAreaSize,
            Stats stats) {
        return spawnNearPlayer(
                playerX, playerY, columns, rows, tuning, spawnAreaSize, stats, MobCollisions.EMPTY);
    }

    /**
     * Finds an open cat spawn near the player.
     *
     * <p>Flattens a clamped tile window into indices, starts at a random index, and scans
     * cyclically. Skips the player's tile when alternatives exist and returns null if it finds no
     * spawn.
     *
     * <p>Time: Typically O(1) collision queries when an open tile is near the random start. Worst
     * case O(n) queries for n tiles.<br>
     * Space: O(1) search state, plus collision scratch.
     */
    public static Cat spawnNearPlayer(
            int playerX,
            int playerY,
            int columns,
            int rows,
            GameTuning tuning,
            int spawnAreaSize,
            Stats stats,
            MobCollisions collisions) {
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
                return new Cat(x, y, columns, rows, tuning, stats);
            }
            spawnTile = (spawnTile + 1) % tileCount;
        }
        return null;
    }

    /**
     * Advances the cat along its randomly chosen waypoints.
     *
     * <p>Uses a scalar distance budget and one waypoint. On arrival it chooses another tile and
     * spends the remaining budget. A blocked move defers the next choice until the following step.
     *
     * <p>Time: O(n) average and worst-case steering work for n attempted segments, plus collision
     * queries.<br>
     * Space: O(1) steering state, plus collision scratch.
     */
    @Override
    protected void onSimulationStep(float seconds) {
        long tileCount = (long) columns * rows;
        if (tileCount == 1) {
            return;
        }
        float remainingDistance = tuning.get(CAT_SPEED) * seconds;
        while (remainingDistance > 0f) {
            if (needsWaypoint || (x() == waypointX && y() == waypointY)) {
                long currentTile = (long) (int) y() * columns + (int) x();
                long nextTile = randomOtherTile(tileCount, currentTile);
                waypointX = (int) (nextTile % columns);
                waypointY = (int) (nextTile / columns);
                needsWaypoint = false;
            }

            float dx = waypointX - x();
            float dy = waypointY - y();
            float distance = (float) Math.hypot(dx, dy);
            if (remainingDistance < distance) {
                float fraction = remainingDistance / distance;
                needsWaypoint = !moveTo(x() + dx * fraction, y() + dy * fraction);
                return;
            }
            if (!moveTo(waypointX, waypointY)) {
                needsWaypoint = true;
                return;
            }
            remainingDistance -= distance;
        }
    }

    /**
     * Draws a uniformly random tile other than the excluded tile when possible.
     *
     * <p>Draws from a range one shorter and increments indices at or above the excluded tile to
     * skip the gap.
     *
     * <p>Time: Expected O(1) for the draw and worst-case O(1) for the index mapping. The generator
     * itself can retry.<br>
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
