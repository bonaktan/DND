package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.TileCollisions.Hitbox;
import org.AngelosAura.app.game.TileCollisions.MobCollisions;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;

public final class GameSession {
    private static final float MAX_SIMULATION_SECONDS = 0.25f;

    private final int columns;
    private final int rows;
    private final TileCollisions collisions;
    private final Player player;
    private final Inventory inventory;
    private final MobCollisions playerCollisions;
    private final List<Mob> mobs = new ArrayList<>();
    private final List<Mob> mobView = Collections.unmodifiableList(mobs);
    private final List<DroppedItem> droppedItems = new ArrayList<>();
    private final List<DroppedItem> droppedItemView = Collections.unmodifiableList(droppedItems);
    private boolean independentMobsOnly = true;

    public GameSession(int columns, int rows) {
        this(columns, rows, new GameTuning());
    }

    public GameSession(int columns, int rows, GameTuning tuning) {
        this(
                columns,
                rows,
                tuning,
                Mob.Stats.DEFAULT,
                TileCollisions.EMPTY,
                List.of(),
                List.of(),
                new Inventory(),
                new MapTeleport.Tile(columns / 2, rows / 2));
    }

    private GameSession(
            int columns,
            int rows,
            GameTuning tuning,
            Mob.Stats playerStats,
            TileCollisions collisions,
            List<Hitbox> playerHitboxes,
            List<MapTeleport> teleports,
            Inventory inventory,
            MapTeleport.Tile arrival) {
        this.columns = columns;
        this.rows = rows;
        this.collisions = collisions;
        this.inventory = inventory;
        playerCollisions = collisions.forMob(playerHitboxes);
        player =
                new Player(arrival.x(), arrival.y(), columns, rows, tuning, playerStats, teleports);
        addIndependentMob(player, playerCollisions);
    }

    public GameSession(int columns, int rows, GameTuning tuning, GameAssets assets) {
        this(columns, rows, tuning, assets, TileCollisions.EMPTY);
    }

    public GameSession(
            int columns,
            int rows,
            GameTuning tuning,
            GameAssets assets,
            TileCollisions collisions) {
        this(
                columns,
                rows,
                tuning,
                assets,
                collisions,
                null,
                new MapTeleport.Tile(columns / 2, rows / 2));
    }

    public GameSession(
            int columns,
            int rows,
            GameTuning tuning,
            GameAssets assets,
            TileCollisions collisions,
            Inventory carriedInventory,
            MapTeleport.Tile arrival) {
        this(
                columns,
                rows,
                tuning,
                assets.playerStats(),
                collisions,
                assets.playerHitboxes(),
                assets.teleports(),
                carriedInventory == null ? new Inventory() : carriedInventory,
                arrival);
        String startingItem = assets.startingItem();
        if (carriedInventory == null && startingItem != null) {
            inventory.addItem(new Item(startingItem, assets.items().get(startingItem).droppable()));
        }
        if (assets.spawnCat()) {
            var catCollisions = collisions.forMob(assets.catHitboxes());
            var cat =
                    Cat.spawnNearPlayer(
                            (int) player.x(),
                            (int) player.y(),
                            columns,
                            rows,
                            tuning,
                            assets.catSpawnAreaSize(),
                            assets.catStats(),
                            catCollisions);
            if (cat != null) {
                addIndependentMob(cat, catCollisions);
            }
        }
    }

    public Mob player() {
        return player;
    }

    public MapTeleport takeTeleport() {
        return player.takeTeleport();
    }

    public void arriveAt(MapTeleport.Tile tile) {
        placeMob(player, playerCollisions, tile.x(), tile.y());
        player.resetMovement();
    }

    public Inventory inventory() {
        return inventory;
    }

    public record DroppedItem(Item item, float x, float y) {}

    public List<DroppedItem> droppedItems() {
        return droppedItemView;
    }

    public void dropSelectedItem() {
        dropSelectedItem(1f, 1f);
    }

    public void dropSelectedItem(float width, float height) {
        Item item = inventory.selectedItem();
        if (item != null && item.droppable()) {
            float x = player.x() + (1f - width) / 2f;
            float y = player.y() + (1f - height) / 2f;
            if (collisions.overlaps(x, y, width, height)) {
                return;
            }
            inventory.removeSelectedItem();
            droppedItems.add(new DroppedItem(item, player.x(), player.y()));
        }
    }

    public List<Mob> mobs() {
        return mobView;
    }

    public void addMob(Mob mob) {
        placeMob(mob, collisions.forMob(List.of()));
        mobs.add(mob);
        independentMobsOnly = false;
    }

    /** Registers a mob whose update touches only its own state and reads stable settings. */
    public void addIndependentMob(Mob mob) {
        addIndependentMob(mob, collisions.forMob(List.of()));
    }

    private void addIndependentMob(Mob mob, MobCollisions mobCollisions) {
        placeMob(mob, mobCollisions);
        independentMobsOnly = independentMobsOnly && !mobs.contains(mob);
        mobs.add(mob);
    }

    private void placeMob(Mob mob, MobCollisions mobCollisions) {
        Objects.requireNonNull(mob);
        placeMob(mob, mobCollisions, mob.x(), mob.y());
    }

    private void placeMob(Mob mob, MobCollisions mobCollisions, float x, float y) {
        if (!mobCollisions.blocks(x, y)) {
            mob.place(mobCollisions, x, y);
            return;
        }
        double nearest = Double.POSITIVE_INFINITY;
        int spawnX = 0;
        int spawnY = 0;
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                double dx = column - (double) x;
                double dy = row - (double) y;
                double distance = dx * dx + dy * dy;
                if (distance < nearest && !mobCollisions.blocks(column, row)) {
                    nearest = distance;
                    spawnX = column;
                    spawnY = row;
                }
            }
        }
        if (nearest == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("Map has no open tile for a mob");
        }
        mob.place(mobCollisions, spawnX, spawnY);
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
        int mobsAtStepStart = mobs.size();
        if (workers == null || mobsAtStepStart <= 2 || !independentMobsOnly) {
            simulateMobs(0, mobsAtStepStart, elapsed);
        } else {
            workers.submit(() -> simulateParallel(elapsed, mobsAtStepStart)).join();
        }
    }

    private void simulateParallel(float seconds, int mobsAtStepStart) {
        int middle = mobsAtStepStart - mobsAtStepStart / 2;
        var secondHalf = ForkJoinTask.adapt(() -> simulateMobs(middle, mobsAtStepStart, seconds));
        secondHalf.fork();
        try {
            simulateMobs(0, middle, seconds);
        } finally {
            secondHalf.join();
        }
    }

    private void simulateMobs(int start, int end, float seconds) {
        for (int index = start; index < end; index++) {
            mobs.get(index).simulateStep(seconds);
        }
    }
}
