package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Arrays;
import org.AngelosAura.app.game.SaveGame.InventoryState;
import org.AngelosAura.app.game.SaveGame.Stack;
import org.AngelosAura.app.game.content.GameAssets;

/**
 * Stores item stacks in eight selectable inventory slots.
 *
 * <p>A fixed array converts a one-based slot number into an index. A shared marker represents empty slots.
 *
 * <p>Time: O(1) average and worst-case indexed access and selection.<br>
 * Space: O(n) for n slots, fixed at eight.
 */
public class Inventory {
    static final int SLOT_COUNT = 8;
    private static final Item EMPTY_SLOT = new Item();
    private final Item[] items = new Item[SLOT_COUNT];
    private int selectedItemIndex;

    /**
     * Initializes the empty inventory.
     *
     * <p>Each array position receives the shared empty-slot marker.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight.<br>
     * Space: O(n) for the slot array and O(1) extra fill state.
     */
    public Inventory() {
        Arrays.fill(items, EMPTY_SLOT);
    }

    /**
     * Captures the inventory with empty slots and selection intact.
     *
     * <p>Time: O(n) average and worst case for n slots, fixed at eight.<br>
     * Space: O(n) average and worst case for the snapshot.
     */
    public InventoryState saveState() {
        var slots = new ArrayList<Stack>(items.length);
        for (var item : items) {
            slots.add(item == EMPTY_SLOT ? null : new Stack(item.id(), item.qty));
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
        return itemAt(selectedSlot());
    }

    /** Reads a stack by its one-based array slot, translating the internal empty marker to {@code null}. */
    public Item itemAt(int slot) {
        Item item = items[slot - 1];
        return item == EMPTY_SLOT ? null : item;
    }

    /** Clears the selected slot and returns its former stack, preserving the selection. */
    Item removeSelectedItem() {
        Item item = selectedItem();
        items[selectedItemIndex] = EMPTY_SLOT;
        return item;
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
        boolean found = false;
        int emptySlot = -1;

        for (int i = 0; i < items.length; i++) {
            Item storedItem = items[i];
            if (item == storedItem) {
                storedItem.qty += 1;
                found = true;
                return true;
            }
            if (storedItem == EMPTY_SLOT && emptySlot == -1) {
                // Keep searching in case a later slot already holds this stack.
                emptySlot = i;
            }
        }

        if (!found && emptySlot != -1) {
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
    boolean setQuestItemCount(String id, int count) {
        for (int i = 0; i < items.length; i++) {
            if (id.equals(items[i].id())) {
                if (count == 0) {
                    items[i] = EMPTY_SLOT;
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
