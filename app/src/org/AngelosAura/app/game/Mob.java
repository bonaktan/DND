package org.AngelosAura.app.game;

public abstract class Mob {
    private float x;
    private float y;

    protected Mob(float x, float y) {
        moveTo(x, y);
    }

    public String textureId() {
        return getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
    }

    public final float x() {
        return x;
    }

    public final float y() {
        return y;
    }

    public final void simulateStep(float seconds) {
        onSimulationStep(seconds);
    }

    protected abstract void onSimulationStep(float seconds);

    protected final void moveTo(float x, float y) {
        this.x = x;
        this.y = y;
    }
}
