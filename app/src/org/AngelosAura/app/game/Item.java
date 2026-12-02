package org.AngelosAura.app.game;

import java.util.Objects;

public class Item {
    private final String id;
    int qty;

    Item() {
        id = null;
    }

    public Item(String id) {
        this.id = Objects.requireNonNull(id);
        qty = 1;
    }

    public final String id() {
        return id;
    }

    public void applyEffects() {}
}
