package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Objects;
import org.AngelosAura.app.game.SaveGame.InventoryState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.content.GameAssets;

/**
 * Stores item stacks in eight selectable inventory slots.
 *
 * <p>A fixed array converts a one-based slot number into an index.
 */
public final class Inventory {
    static final int SLOT_COUNT = 8;
    private final Item[] items = new Item[SLOT_COUNT];
    private int selectedItemIndex;

    /**
     * Captures the inventory with empty slots and selection intact.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight.<br>
     * Space: O(n) average and worst case for the snapshot.
     */
    public InventoryState saveState() {
        var slots = new ArrayList<Stack>(items.length);
        for (var item : items) {
            slots.add(item == null ? null : new Stack(item.id(), item.qty));
        }
        return new InventoryState(slots, selectedSlot());
    }

    /**
     * Rebuilds the shared inventory by slot index, retaining gaps and independent stacks with the same ID.
     *
     * <p>Time: O(n) average and O(nm) worst case for n slots and m item definitions.<br>
     * Space: O(n) average and worst case for the inventory and stacks.
     */
    public static Inventory fromSave(InventoryState state, GameAssets assets) {
        var inventory = new Inventory();
        for (int index = 0; index < inventory.items.length; index++) {
            var stack = state.slots().get(index);
            if (stack != null) {
                inventory.items[index] = stack.restore(assets);
            }
        }
        inventory.selectItem(state.selectedSlot());
        return inventory;
    }

    /** Returns the number of selectable slots. */
    public int slotCount() {
        return items.length;
    }

    /** Returns the selected slot as a one-based number. */
    public int selectedSlot() {
        return selectedItemIndex + 1;
    }

    /** Returns the selected stack, or {@code null} when the slot is empty. */
    public Item selectedItem() {
        return items[selectedItemIndex];
    }

    /**
     * Reports whether the inventory has space for a new item stack.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots.<br>
     * Space: O(1) average and worst case.
     */
    public boolean hasFreeSlot() {
        for (var item : items) {
            if (item == null) return true;
        }
        return false;
    }

    /**
     * Reports whether one potion can fit in an existing stack or an empty slot.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots.<br>
     * Space: O(1) average and worst case.
     */
    public boolean canAddPotion(String id) {
        return findPartialStack(id) != null || hasFreeSlot();
    }

    /**
     * Adds one potion to its existing stack or the first empty slot.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots.<br>
     * Space: O(1) average and worst case.
     */
    boolean addPotion(String id) {
        var stack = findPartialStack(id);
        if (stack == null) return addItem(new Item(id, true));
        stack.qty++;
        return true;
    }

    /**
     * Finds the first stack with the given item ID that can accept another unit.
     *
     * <p>Time: O(n) average upper bound and worst case for n slots.<br>
     * Space: O(1) average and worst case.
     */
    private Item findPartialStack(String id) {
        for (var item : items) {
            if (item != null && item.qty < Integer.MAX_VALUE && id.equals(item.id())) return item;
        }
        return null;
    }

    /** Consumes one unit from the selected stack and clears an exhausted slot in constant time and space. */
    void consumeSelectedItem() {
        if (--selectedItem().qty == 0) removeSelectedItem();
    }

    /** Reads a stack by its one-based array slot. */
    public Item itemAt(int slot) {
        return items[slot - 1];
    }

    /** Clears the selected slot while preserving the selection. */
    void removeSelectedItem() {
        items[selectedItemIndex] = null;
    }

    /**
     * Adds an item to the inventory or reports that it is full.
     *
     * <p>Linear search checks for the same item instance and remembers the first empty slot. It increments a matching stack or fills the remembered
     * slot.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight.<br>
     * Space: O(1) extra space for the first empty index.
     */
    public boolean addItem(Item item) {
        Objects.requireNonNull(item);
        int emptySlot = -1;

        for (int i = 0; i < items.length; i++) {
            Item storedItem = items[i];
            if (item == storedItem) {
                storedItem.qty += 1;
                return true;
            }
            if (storedItem == null && emptySlot == -1) {
                // Keep searching in case a later slot already holds this stack.
                emptySlot = i;
            }
        }

        if (emptySlot != -1) {
            items[emptySlot] = item;
            return true;
        }
        return false;
    }

    /**
     * Updates a quest-item stack, returning false when a new stack needs a free slot.
     *
     * <p>Matches the item by ID so a restored stack stays in its original slot. Zero removes the stack.
     *
     * <p>Time: O(n) average and worst case for n inventory slots.<br>
     * Space: O(1) average and worst case.
     */
    public boolean setQuestItemCount(String id, int count) {
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && id.equals(items[i].id())) {
                if (count == 0) {
                    items[i] = null;
                } else {
                    items[i].qty = count;
                }
                return true;
            }
        }
        if (count == 0) {
            return true;
        }
        var item = new Item(id, false);
        item.qty = count;
        return addItem(item);
    }

    /** Sets the selected index after validating a one-based slot number. */
    public void selectItem(int requestedSlot) {
        if (requestedSlot < 1 || requestedSlot > items.length) {
            throw new IllegalArgumentException("Slot must be between 1 and 8");
        }

        selectedItemIndex = requestedSlot - 1;
    }
}
