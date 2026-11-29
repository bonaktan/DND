package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.mob.Player;

public final class GameSession {
    private static final float SIMULATION_STEP_SECONDS = 1f / 60f;
    private static final float MAX_CATCH_UP_SECONDS = 0.25f;

    private final Player player;
    private final List<Mob> mobs = new ArrayList<>();
    private final List<Mob> mobView = Collections.unmodifiableList(mobs);
    private float simulationTime;

    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    public GameSession(int columns, int rows, GameTuning tuning) {
        player = new Player(columns / 2, rows / 2, columns, rows, tuning);
        addMob(player);
    }

    public Mob player() {
        return player;
    }

    public List<Mob> mobs() {
        return mobView;
    }

    public void addMob(Mob mob) {
        mobs.add(Objects.requireNonNull(mob));
    }

    public float interpolationFraction() {
        return simulationTime / SIMULATION_STEP_SECONDS;
    }

    public void update(int dx, int dy, float seconds) {
        player.setMovementInput(dx, dy);
        simulationTime = Math.min(simulationTime + seconds, MAX_CATCH_UP_SECONDS);
        while (simulationTime >= SIMULATION_STEP_SECONDS) {
            int mobsAtStepStart = mobs.size();
            for (int index = 0; index < mobsAtStepStart; index++) {
                mobs.get(index).simulateStep(SIMULATION_STEP_SECONDS);
            }
            simulationTime -= SIMULATION_STEP_SECONDS;
        }
    }
}
