package org.AngelosAura.app.game;

public abstract class Mob {
    private float x;
    private float y;
    private float previousX;
    private float previousY;

    protected Mob(float x, float y) {
        moveTo(x, y);
        beginStep();
    }

    public final float x() {
        return x;
    }

    public final float y() {
        return y;
    }

    public final float interpolatedX(float fraction) {
        return previousX + (x - previousX) * fraction;
    }

    public final float interpolatedY(float fraction) {
        return previousY + (y - previousY) * fraction;
    }

    public final void simulateStep(float seconds) {
        beginStep();
        onSimulationStep(seconds);
    }

    protected abstract void onSimulationStep(float seconds);

    private void beginStep() {
        previousX = x;
        previousY = y;
    }

    protected final void moveTo(float x, float y) {
        this.x = x;
        this.y = y;
    }
}
