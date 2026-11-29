package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;

import java.util.concurrent.ThreadLocalRandom;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;

public final class Cat extends Mob {
    public static final int DEFAULT_SPAWN_AREA_SIZE = 15;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private int waypointX;
    private int waypointY;

    private Cat(int x, int y, int columns, int rows, GameTuning tuning) {
        super(x, y);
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
        if (spawnAreaSize < 1) {
            throw new IllegalArgumentException("Spawn area size must be positive");
        }
        int spawnColumns = Math.min(columns, spawnAreaSize);
        int spawnRows = Math.min(rows, spawnAreaSize);
        int left = Math.clamp(playerX - spawnColumns / 2, 0, columns - spawnColumns);
        int bottom = Math.clamp(playerY - spawnRows / 2, 0, rows - spawnRows);
        long playerTile = (long) (playerY - bottom) * spawnColumns + playerX - left;
        long spawnTile = randomOtherTile((long) spawnColumns * spawnRows, playerTile);
        return new Cat(
                left + (int) (spawnTile % spawnColumns),
                bottom + (int) (spawnTile / spawnColumns),
                columns,
                rows,
                tuning);
    }

    @Override
    protected void onSimulationStep(float seconds) {
        if (x() == waypointX && y() == waypointY) {
            long currentTile = (long) y() * columns + (long) x();
            long nextTile = randomOtherTile((long) columns * rows, currentTile);
            waypointX = (int) (nextTile % columns);
            waypointY = (int) (nextTile / columns);
        }

        float dx = waypointX - x();
        float dy = waypointY - y();
        float distance = (float) Math.hypot(dx, dy);
        float step = tuning.get(CAT_SPEED) * seconds;
        if (step >= distance) {
            moveTo(waypointX, waypointY);
        } else {
            float fraction = step / distance;
            moveTo(x() + dx * fraction, y() + dy * fraction);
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
