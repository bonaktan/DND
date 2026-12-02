package org.AngelosAura.app.game;

public class Inventory {
    Item[] items = new Item[8]; // how do we define null
    Item selectedItem;

    public void addItem(Item item) {
        boolean found = false;
        int emptySlot = -1;

        for (int i = 0; i < items.length; i++) {
            Item storedItem = items[i];
            if (item == storedItem) {
                storedItem.qty += 1;
                found = true;
                return;
            }
            if (storedItem.id == 0 && emptySlot == -1) {
                emptySlot = i;
            }
            if (!found && emptySlot != -1) {
                items[emptySlot] = item;
            }
        }
    }

    public void selectItem(int requestedSlot) {
        if (requestedSlot < 1 || requestedSlot > items.length) {
            throw new IllegalArgumentException("Slot must be between 1 and 8");
        }

        selectedItem = items[requestedSlot - 1];
    }
}
