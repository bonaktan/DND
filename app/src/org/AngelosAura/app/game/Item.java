package org.AngelosAura.app.game;

import java.util.Objects;

public class Item {
    private final String id;
    private final boolean droppable;
    int qty;

    Item() {
        id = null;
        droppable = false;
    }

    public Item(String id, boolean droppable) {
        this.id = Objects.requireNonNull(id);
        this.droppable = droppable;
        qty = 1;
    }

    public final String id() {
        return id;
    }

    public final boolean droppable() {
        return droppable;
    }

    public void applyEffects() {}
}
