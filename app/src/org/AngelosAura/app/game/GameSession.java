package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;

public final class GameSession {
    private static final float MAX_SIMULATION_SECONDS = 0.25f;

    private final Player player;
    private final Inventory inventory = new Inventory();
    private final List<Mob> mobs = new ArrayList<>();
    private final List<Mob> mobView = Collections.unmodifiableList(mobs);
    private final List<DroppedItem> droppedItems = new ArrayList<>();
    private final List<DroppedItem> droppedItemView = Collections.unmodifiableList(droppedItems);
    private boolean independentMobsOnly = true;

    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    public GameSession(int columns, int rows, GameTuning tuning) {
        this(columns, rows, tuning, Mob.Stats.DEFAULT);
    }

    private GameSession(int columns, int rows, GameTuning tuning, Mob.Stats playerStats) {
        player = new Player(columns / 2, rows / 2, columns, rows, tuning, playerStats);
        addIndependentMob(player);
    }

    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets) {
        this(columns, rows, tuning, assets.playerStats());
        String startingItem = assets.startingItem();
        if (startingItem != null) {
            inventory.addItem(new Item(startingItem, assets.items().get(startingItem).droppable()));
        }
        if (assets.spawnCat()) {
            addIndependentMob(
                    Cat.spawnNearPlayer(
                            (int) player.x(),
                            (int) player.y(),
                            columns,
                            rows,
                            tuning,
                            assets.catSpawnAreaSize(),
                            assets.catStats()));
        }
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
        Item item = inventory.selectedItem();
        if (item != null && item.droppable()) {
            inventory.removeSelectedItem();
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

    public void update(int dx, int dy, float seconds) {
        update(dx, dy, seconds, null);
    }

    public void update(int dx, int dy, float seconds, ForkJoinPool workers) {
        player.setMovementInput(dx, dy);
        if (seconds <= 0f || !Float.isFinite(seconds)) {
            return;
        }
        float elapsed = Math.min(seconds, MAX_SIMULATION_SECONDS);
        if (workers == null) {
            simulateFrame(elapsed, false);
        } else {
            workers.submit(() -> simulateFrame(elapsed, true)).join();
        }
    }

    private void simulateFrame(float seconds, boolean useWorkers) {
        int mobsAtStepStart = mobs.size();
        if (useWorkers && independentMobsOnly && mobsAtStepStart > 1) {
            int middle = mobsAtStepStart - mobsAtStepStart / 2;
            var secondHalf =
                    ForkJoinTask.adapt(() -> simulateMobs(middle, mobsAtStepStart, seconds));
            secondHalf.fork();
            try {
                simulateMobs(0, middle, seconds);
            } finally {
                secondHalf.join();
            }
        } else {
            simulateMobs(0, mobsAtStepStart, seconds);
        }
    }

    private void simulateMobs(int start, int end, float seconds) {
        for (int index = start; index < end; index++) {
            mobs.get(index).simulateStep(seconds);
        }
    }
}
