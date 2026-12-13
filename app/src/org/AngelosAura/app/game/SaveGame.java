package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.content.TreeMazePuzzle;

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
            if (!new HashSet<>(selection.skeletonPositions()).containsAll(map.skeletonHealth().keySet())) {
                throw new IllegalArgumentException("A saved skeleton spawn is missing from " + id);
            }
        });
        return restored;
    }

    /** Stores the active room, current origin, respawn origin, and health. */
    public record PlayerState(String mapId, PlayerSpawn position, PlayerSpawn respawn, int health) {
        /** Validates the player's identity, coordinates, and health in O(1) time and space. */
        public PlayerState {
            if (mapId.isBlank() || !validPosition(position) || !validPosition(respawn) || health < 0) {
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
        /** Validates the item ID and quantity in O(1) time and space. */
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
        /** Validates the drop in O(1) time and space. */
        public Drop {
            Objects.requireNonNull(stack);
            if (!validPosition(position)) {
                throw new IllegalArgumentException("Invalid saved drop position");
            }
        }
    }

    /**
     * Stores a room's ordered drops and the health of its skeletons, including defeated ones.
     *
     * <p>The spawn tile identifies a skeleton independently of its current position or index in the live mob list.
     *
     * <p>Time: O(n) average and O(n²) worst case to copy n drops and skeleton entries.<br>
     * Space: O(n) average and worst case for the copies.
     */
    public record MapState(List<Drop> drops, Map<Tile, Integer> skeletonHealth) {
        /** Copies the room state and rejects negative skeleton health. */
        public MapState {
            drops = List.copyOf(drops);
            skeletonHealth = Map.copyOf(skeletonHealth);
            if (skeletonHealth.values().stream().anyMatch(health -> health < 0)) {
                throw new IllegalArgumentException("Invalid saved skeleton health");
            }
        }
    }

    /** Holds an immutable maze layout and its completion flag. */
    public record MazeState(TreeMazePuzzle puzzle, boolean solved) {
        /** Requires a maze layout in O(1) time and space. */
        public MazeState {
            Objects.requireNonNull(puzzle);
        }
    }

    /** Checks two nonnegative, finite coordinates in O(1) time and space. */
    private static boolean validPosition(PlayerSpawn position) {
        return Float.isFinite(position.x()) && position.x() >= 0 && Float.isFinite(position.y()) && position.y() >= 0;
    }
}
