package org.AngelosAura.app.game;

import java.util.Objects;

/** Represents an inventory stack with a content ID, item count, and drop permission. */
public final class Item implements GroundItem {
    private final String id;
    private final boolean droppable;
    int qty;

    /** Creates a stack containing one item from the given content definition. */
    public Item(String id, boolean droppable) {
        this.id = Objects.requireNonNull(id);
        this.droppable = droppable;
        qty = 1;
    }

    /** Returns the identifier used to resolve the item's artwork and behavior. */
    public final String id() {
        return id;
    }

    /** Returns the number of items in this stack. */
    public int quantity() {
        return qty;
    }

    /** Reports whether the stack may be dropped into the world. */
    public final boolean droppable() {
        return droppable;
    }
}
