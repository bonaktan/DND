package org.AngelosAura.app.game;

public class Inventory {
    Item[] items = new Item[8]; // how do we define null
    Item selectedItem;

    public void addItem(Item item) {
        // so bale we used 2 dsa here: array of Item and a searching algorithm (linear)
        /* pseudocode: time: O(n) average/worst, O(1) best; space: O(1)
        found = False
        emptySlot = -1
        for index, storedItem in enumerate(items):
            if item == storedItem:
                storedItem.qty += 1
                found = True
                return
            if storedItem.id == 0 and emptySlot is null:
                emptySlot = index
        if not found and emptySlot != -1:
            items[emptySlot] = item
        */
    }

    public void equipItem(int index) {}
}
