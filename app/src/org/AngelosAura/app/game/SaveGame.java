package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle;
import org.AngelosAura.app.game.map.tree.TreeMazeRun.Progress;

/**
 * Captures the durable state of a run independently of the simulation and renderer.
 *
 * <p>Hash maps associate map and maze state with the same IDs used by the asset registry.
 *
 * <p>Time: O(n) average and O(n²) worst case to snapshot n registry entries.<br>
 * Space: O(n) average and worst case for the immutable copies.
 */
public record SaveGame(PlayerState player, InventoryState inventory, Map<String, MapState> maps, Map<String, MazeState> mazes) {
    /**
     * Copies the saved registries and checks that the active map has a snapshot.
     *
     * <p>Time: O(n) average and O(n²) worst case for n registry entries.<br>
     * Space: O(n) average and worst case for the immutable copies.
     */
    public SaveGame {
        Objects.requireNonNull(player);
        Objects.requireNonNull(inventory);
        maps = Map.copyOf(maps);
        mazes = Map.copyOf(mazes);
        if (!maps.containsKey(player.mapId())) {
            throw new IllegalArgumentException("The save is missing the active map state");
        }
    }

    /**
     * Installs the saved maze layouts and validates saved content references.
     *
     * <p>Resolves room addresses against the saved trees and matches skeletons by their spawn tile within each room.
     *
     * <p>Time: O(n) average and O(n²) worst case for n content and save entries, plus room address traversal.<br>
     * Space: O(n) average and worst case for the restored registry and spawn lookups.
     */
    public GameAssets resolveAssets(GameAssets assets) {
        var puzzles = new HashMap<String, TreeMazePuzzle>();
        mazes.forEach((id, maze) -> puzzles.put(id, maze.puzzle()));
        var restored = assets.withMazePuzzles(puzzles, player.mapId());
        inventory.slots().stream().filter(Objects::nonNull).forEach(stack -> stack.definition(restored));
        maps.forEach((id, map) -> {
            var selection = restored.forMap(id);
            if (selection.mazeSection() != null && !mazes.containsKey(selection.mazeRootId())) {
                throw new IllegalArgumentException("The save is missing the maze layout for " + id);
            }
            map.drops().forEach(drop -> drop.stack().definition(restored));
            if (!new HashSet<>(selection.hostilePositions()).containsAll(map.skeletonHealth().keySet())) {
                throw new IllegalArgumentException("A saved hostile spawn is missing from " + id);
            }
            if (map.pacman() != null && selection.pacman() == null) {
                throw new IllegalArgumentException("The saved Pacman objectives are missing from " + id);
            }
        });
        return restored;
    }

    /** Stores the player's room, positions, health, purchases, and effect timers. */
    public record PlayerState(
            String mapId,
            PlayerSpawn position,
            PlayerSpawn respawn,
            int health,
            int earnedXp,
            Economy economy,
            float strengthPotionSeconds,
            float speedPotionSeconds,
            float necklaceDefenseSeconds,
            float necklaceCooldownSeconds) {
        /** Creates a player snapshot with no earned XP. */
        public PlayerState(String mapId, PlayerSpawn position, PlayerSpawn respawn, int health) {
            this(mapId, position, respawn, health, 0);
        }

        /** Creates a player snapshot with earned XP and no purchases. */
        public PlayerState(String mapId, PlayerSpawn position, PlayerSpawn respawn, int health, int earnedXp) {
            this(mapId, position, respawn, health, earnedXp, Economy.EMPTY);
        }

        /** Creates a player snapshot with no active potion effects in constant time and space. */
        public PlayerState(String mapId, PlayerSpawn position, PlayerSpawn respawn, int health, int earnedXp, Economy economy) {
            this(mapId, position, respawn, health, earnedXp, economy, 0f, 0f);
        }

        /** Creates a snapshot without necklace timers in O(1) average and worst-case time and space. */
        public PlayerState(
                String mapId,
                PlayerSpawn position,
                PlayerSpawn respawn,
                int health,
                int earnedXp,
                Economy economy,
                float strengthPotionSeconds,
                float speedPotionSeconds) {
            this(mapId, position, respawn, health, earnedXp, economy, strengthPotionSeconds, speedPotionSeconds, 0f, 0f);
        }

        /** Validates positions, spending, and finite nonnegative effect timers in O(1) average and worst-case time and space. */
        public PlayerState {
            if (mapId.isBlank()
                    || !validPosition(position)
                    || !validPosition(respawn)
                    || health < 0
                    || earnedXp < 0
                    || economy.spentXp() > earnedXp
                    || !Float.isFinite(strengthPotionSeconds)
                    || !Float.isFinite(speedPotionSeconds)
                    || strengthPotionSeconds < 0f
                    || speedPotionSeconds < 0f
                    || !Float.isFinite(necklaceDefenseSeconds)
                    || !Float.isFinite(necklaceCooldownSeconds)
                    || necklaceDefenseSeconds < 0f
                    || necklaceCooldownSeconds < 0f) {
                throw new IllegalArgumentException("Invalid saved player state");
            }
        }
    }

    /**
     * Stores each inventory stack at its slot index, including empty slots.
     *
     * <p>Time: O(n) average and worst case to copy n slots, fixed at eight.<br>
     * Space: O(n) average and worst case for the copy.
     */
    public record InventoryState(List<Stack> slots, int selectedSlot) {
        /** Copies the slots while retaining null empty entries in O(n) time and space. */
        public InventoryState {
            if (slots.size() != Inventory.SLOT_COUNT || selectedSlot < 1 || selectedSlot > slots.size()) {
                throw new IllegalArgumentException("Invalid saved inventory slots");
            }
            slots = Collections.unmodifiableList(new ArrayList<>(slots));
        }
    }

    /** Identifies a stack by its content ID and positive quantity. */
    public record Stack(String itemId, int quantity) {
        /** Validates the item ID and quantity. */
        public Stack {
            if (itemId.isBlank() || quantity <= 0) {
                throw new IllegalArgumentException("Invalid saved item stack");
            }
        }

        /**
         * Resolves the current item definition.
         *
         * <p>Time: O(1) average and O(n) worst case for n item definitions.<br>
         * Space: O(1) average and worst case.
         */
        GameAssets.ItemArtwork definition(GameAssets assets) {
            var definition = assets.items().get(itemId);
            if (definition == null) {
                throw new IllegalArgumentException("Missing item definition: " + itemId);
            }
            return definition;
        }

        /**
         * Rebuilds the stack using its saved quantity and current item rules.
         *
         * <p>Time: O(1) average and O(n) worst case for n item definitions.<br>
         * Space: O(1) average and worst case.
         */
        Item restore(GameAssets assets) {
            var item = new Item(itemId, definition(assets).droppable());
            item.qty = quantity;
            return item;
        }
    }

    /** Stores a dropped stack and its original world position. */
    public record Drop(Stack stack, PlayerSpawn position) {
        /** Validates the drop. */
        public Drop {
            Objects.requireNonNull(stack);
            if (!validPosition(position)) {
                throw new IllegalArgumentException("Invalid saved drop position");
            }
        }
    }

    /**
     * Stores a room's ordered drops, hostile health, and optional puzzle progress.
     *
     * <p>The spawn tile identifies a hostile independently of its current position or index in the live mob list.
     *
     * <p>Time: O(n) average and O(n²) worst case to copy n drops and skeleton entries.<br>
     * Space: O(n) average and worst case for the copies.
     */
    public record MapState(
            List<Drop> drops, Map<Tile, Integer> skeletonHealth, PacmanRun.Progress pacman, MemoizationPuzzle.Progress memoization, BossState boss) {
        /**
         * Captures room state without a boss encounter.
         *
         * <p>Time: O(n) average and O(n²) worst case for n room entries.<br>
         * Space: O(n) average and worst case for the copies.
         */
        public MapState(List<Drop> drops, Map<Tile, Integer> skeletonHealth, PacmanRun.Progress pacman, MemoizationPuzzle.Progress memoization) {
            this(drops, skeletonHealth, pacman, memoization, null);
        }

        /** Captures an untimed map in O(n) space and average time for n drops and hostiles, plus worst-case hash costs. */
        public MapState(List<Drop> drops, Map<Tile, Integer> skeletonHealth) {
            this(drops, skeletonHealth, null, null);
        }

        /** Captures timed maze progress in O(n) average time and space for n drops and hostiles, plus worst-case hash costs. */
        public MapState(List<Drop> drops, Map<Tile, Integer> skeletonHealth, PacmanRun.Progress pacman) {
            this(drops, skeletonHealth, pacman, null);
        }

        /** Copies the room state and rejects negative hostile health. */
        public MapState {
            drops = List.copyOf(drops);
            skeletonHealth = Map.copyOf(skeletonHealth);
            if (skeletonHealth.values().stream().anyMatch(health -> health < 0)) {
                throw new IllegalArgumentException("Invalid saved skeleton health");
            }
        }
    }

    /**
     * Stores boss health, opening and wave respawn timing, and living summons for the room.
     *
     * <p>Summons are stored in encounter order because multiple summons may share a home.<br>
     * Time: O(n) average and worst case to copy n summons.<br>
     * Space: O(n) average and worst case for the copy.
     */
    public record BossState(int health, double warmupRemaining, double waveRespawnRemaining, List<SummonState> summons) {
        /** Copies the summons and validates the durable encounter counters. */
        public BossState {
            if (health < 0
                    || !Double.isFinite(warmupRemaining)
                    || warmupRemaining < 0d
                    || !Double.isFinite(waveRespawnRemaining)
                    || waveRespawnRemaining < 0d) {
                throw new IllegalArgumentException("Invalid saved boss state");
            }
            summons = List.copyOf(summons);
        }
    }

    /** Stores the home and remaining health of a living summon. */
    public record SummonState(Tile home, int health) {
        /** Validates the summon in O(1) average and worst-case time and space. */
        public SummonState {
            Objects.requireNonNull(home);
            if (home.x() < 0 || home.y() < 0 || health <= 0) throw new IllegalArgumentException("Invalid saved summon");
        }
    }

    /** Holds an immutable maze layout and its progress snapshot. */
    public record MazeState(TreeMazePuzzle puzzle, Progress progress) {
        /** Records a layout and completion flag with an empty reward history. */
        public MazeState(TreeMazePuzzle puzzle, boolean solved) {
            this(puzzle, new Progress(solved, 0, 0, List.of()));
        }

        /** Requires a maze layout and progress snapshot. */
        public MazeState {
            Objects.requireNonNull(puzzle);
            Objects.requireNonNull(progress);
        }

        /** Returns the saved completion flag. */
        public boolean solved() {
            return progress.solved();
        }
    }

    /** Checks two nonnegative, finite coordinates. */
    private static boolean validPosition(PlayerSpawn position) {
        return Float.isFinite(position.x()) && position.x() >= 0 && Float.isFinite(position.y()) && position.y() >= 0;
    }
}
