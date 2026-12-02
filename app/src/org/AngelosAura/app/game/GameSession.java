package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.mob.Player;

public final class GameSession {
    private static final float SIMULATION_STEP_SECONDS = 1f / 60f;
    private static final float MAX_CATCH_UP_SECONDS = 0.25f;

    private final Player player;
    private final Inventory inventory = new Inventory();
    private final List<Mob> mobs = new ArrayList<>();
    private final List<Mob> mobView = Collections.unmodifiableList(mobs);
    private final List<DroppedItem> droppedItems = new ArrayList<>();
    private final List<DroppedItem> droppedItemView = Collections.unmodifiableList(droppedItems);
    private float simulationTime;
    private boolean independentMobsOnly = true;

    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    public GameSession(int columns, int rows, GameTuning tuning) {
        player = new Player(columns / 2, rows / 2, columns, rows, tuning);
        addIndependentMob(player);
    }

    public Mob player() {
        return player;
    }

    public Inventory inventory() {
        return inventory;
    }

    public record DroppedItem(Item item, float x, float y) {}

    public List<DroppedItem> droppedItems() {
        return droppedItemView;
    }

    public void dropSelectedItem() {
        Item item = inventory.removeSelectedItem();
        if (item != null) {
            droppedItems.add(new DroppedItem(item, player.x(), player.y()));
        }
    }

    public List<Mob> mobs() {
        return mobView;
    }

    public void addMob(Mob mob) {
        mobs.add(Objects.requireNonNull(mob));
        independentMobsOnly = false;
    }

    /** Registers a mob whose update touches only its own state and reads stable settings. */
    public void addIndependentMob(Mob mob) {
        Objects.requireNonNull(mob);
        independentMobsOnly = independentMobsOnly && !mobs.contains(mob);
        mobs.add(mob);
    }

    public float interpolationFraction() {
        return simulationTime / SIMULATION_STEP_SECONDS;
    }

    public void update(int dx, int dy, float seconds) {
        update(dx, dy, seconds, null);
    }

    public void update(int dx, int dy, float seconds, ForkJoinPool workers) {
        player.setMovementInput(dx, dy);
        simulationTime = Math.min(simulationTime + seconds, MAX_CATCH_UP_SECONDS);
        if (simulationTime < SIMULATION_STEP_SECONDS) {
            return;
        }
        if (workers == null) {
            advanceSteps(false);
        } else {
            workers.submit(() -> advanceSteps(true)).join();
        }
    }

    private void advanceSteps(boolean useWorkers) {
        while (simulationTime >= SIMULATION_STEP_SECONDS) {
            int mobsAtStepStart = mobs.size();
            if (useWorkers && independentMobsOnly && mobsAtStepStart > 1) {
                int middle = mobsAtStepStart - mobsAtStepStart / 2;
                var secondHalf = ForkJoinTask.adapt(() -> simulateMobs(middle, mobsAtStepStart));
                secondHalf.fork();
                try {
                    simulateMobs(0, middle);
                } finally {
                    secondHalf.join();
                }
            } else {
                simulateMobs(0, mobsAtStepStart);
            }
            simulationTime -= SIMULATION_STEP_SECONDS;
        }
    }

    private void simulateMobs(int start, int end) {
        for (int index = start; index < end; index++) {
            mobs.get(index).simulateStep(SIMULATION_STEP_SECONDS);
        }
    }
}
