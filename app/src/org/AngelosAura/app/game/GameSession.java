package org.AngelosAura.app.game;

import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.mob.Player;

public final class GameSession {
    private static final float SIMULATION_STEP_SECONDS = 1f / 60f;
    private static final float MAX_CATCH_UP_SECONDS = 0.25f;

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private final Player player;
    private final List<Mob> mobs;
    private float simulationTime;
    private int pendingMoveX;
    private int pendingMoveY;

    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    public GameSession(int columns, int rows, GameTuning tuning) {
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        player = new Player(columns / 2, rows / 2);
        mobs = List.of(player);
    }

    public Mob player() {
        return player;
    }

    public List<Mob> mobs() {
        return mobs;
    }

    public void update(int dx, int dy, float seconds) {
        // Keep a movement input that begins and ends between simulation updates.
        if (dx != 0 || dy != 0) {
            pendingMoveX = dx;
            pendingMoveY = dy;
        }

        simulationTime = Math.min(simulationTime + seconds, MAX_CATCH_UP_SECONDS);
        int moveX = pendingMoveX;
        int moveY = pendingMoveY;
        while (simulationTime >= SIMULATION_STEP_SECONDS) {
            movePlayer(moveX, moveY, SIMULATION_STEP_SECONDS);
            simulationTime -= SIMULATION_STEP_SECONDS;
            pendingMoveX = 0;
            pendingMoveY = 0;
            moveX = dx;
            moveY = dy;
        }
    }

    void movePlayer(int dx, int dy, float seconds) {
        player.move(dx, dy, seconds, columns, rows, tuning);
    }
}
