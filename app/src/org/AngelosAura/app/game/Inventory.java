package org.AngelosAura.app.game;

import java.util.Arrays;

public class Inventory {
    private static final Item EMPTY_SLOT = new Item();
    private final Item[] items = new Item[8];
    private int selectedItemIndex;

    public Inventory() {
        Arrays.fill(items, EMPTY_SLOT);
    }

    public int slotCount() {
        return items.length;
    }

    public int selectedSlot() {
        return selectedItemIndex + 1;
    }

    public Item selectedItem() {
        return itemAt(selectedSlot());
    }

    public Item itemAt(int slot) {
        Item item = items[slot - 1];
        return item == EMPTY_SLOT ? null : item;
    }

    Item removeSelectedItem() {
        Item item = selectedItem();
        items[selectedItemIndex] = EMPTY_SLOT;
        return item;
    }

    public boolean addItem(Item item) {
        // IMPLEMENTS: Sorting ALgorithm (Linear Search)
        // Time: O(n), Space: O(1), n = inv length
        boolean found = false;
        int emptySlot = -1;

        for (int i = 0; i < items.length; i++) { // loop thru all inventory slots
            Item storedItem = items[i];
            if (item == storedItem) { // item exists in inventory
                storedItem.qty += 1;
                found = true;
                return true;
            }
            if (storedItem == EMPTY_SLOT
                    && emptySlot == -1) { // if an empty slot is found, note it. will be used later
                emptySlot = i;
            }
        }

        if (!found
                && emptySlot != -1) { // if no same items are found, add it to the first empty slot
            items[emptySlot] = item;
            return true;
        }
        return false; // means your invslot is full and you can't collect it
    }

    public void selectItem(int requestedSlot) {
        if (requestedSlot < 1 || requestedSlot > items.length) {
            throw new IllegalArgumentException("Slot must be between 1 and 8");
        }

        selectedItemIndex = requestedSlot - 1;
    }
}
