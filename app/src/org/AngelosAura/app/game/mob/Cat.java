package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;

import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions;

public final class Cat extends Mob {
    public static final int DEFAULT_SPAWN_AREA_SIZE = 15;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private int waypointX;
    private int waypointY;
    private boolean needsWaypoint;

    private Cat(int x, int y, int columns, int rows, GameTuning tuning, Stats stats) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        waypointX = x;
        waypointY = y;
    }

    public static Cat spawnNearPlayer(
            int playerX, int playerY, int columns, int rows, GameTuning tuning) {
        return spawnNearPlayer(playerX, playerY, columns, rows, tuning, DEFAULT_SPAWN_AREA_SIZE);
    }

    public static Cat spawnNearPlayer(
            int playerX, int playerY, int columns, int rows, GameTuning tuning, int spawnAreaSize) {
        return spawnNearPlayer(
                playerX, playerY, columns, rows, tuning, spawnAreaSize, Stats.DEFAULT);
    }

    public static Cat spawnNearPlayer(
            int playerX,
            int playerY,
            int columns,
            int rows,
            GameTuning tuning,
            int spawnAreaSize,
            Stats stats) {
        return spawnNearPlayer(
                playerX,
                playerY,
                columns,
                rows,
                tuning,
                spawnAreaSize,
                stats,
                TileCollisions.EMPTY);
    }

    public static Cat spawnNearPlayer(
            int playerX,
            int playerY,
            int columns,
            int rows,
            GameTuning tuning,
            int spawnAreaSize,
            Stats stats,
            TileCollisions collisions) {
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
            if ((tileCount == 1 || spawnTile != playerTile) && !collisions.blocksMob(x, y)) {
                return new Cat(x, y, columns, rows, tuning, stats);
            }
            spawnTile = (spawnTile + 1) % tileCount;
        }
        return null;
    }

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

    private static long randomOtherTile(long tileCount, long excludedTile) {
        if (tileCount == 1) {
            return 0;
        }
        long tile = ThreadLocalRandom.current().nextLong(tileCount - 1);
        return tile < excludedTile ? tile : tile + 1;
    }
}
