package org.AngelosAura.app.game.mob;

import org.AngelosAura.app.game.Mob;

/** Represents a stationary, invulnerable villager who shares a story. */
public final class Dove extends Mob {
    private final String story;

    /** Places Dove and retains the story in O(1) average and worst-case time and space. */
    public Dove(float x, float y, String story) {
        super(x, y);
        this.story = story;
    }

    /** Returns the story in O(1) average and worst-case time and space. */
    public String story() {
        return story;
    }

    /** Makes Dove immune to damage in O(1) average and worst-case time and space. */
    @Override
    protected boolean takesDamage() {
        return false;
    }

    /** Selects the idle artwork in O(1) average and worst-case time and space. */
    @Override
    public String textureId() {
        return "dove";
    }

    /** Keeps Dove at the spawn position in O(1) average and worst-case time and space. */
    @Override
    protected void onSimulationStep(float seconds) {}
}
