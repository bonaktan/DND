package org.AngelosAura.app.game;

public abstract class Item {
    int id; // null = 0;
    int qty;

    public abstract void applyEffects();
}
