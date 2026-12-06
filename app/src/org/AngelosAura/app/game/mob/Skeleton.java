package org.AngelosAura.app.game.mob;

import org.AngelosAura.app.game.Mob;

public final class Skeleton extends Mob {
    private static final float SPEED = 2.5f;

    public Skeleton(float x, float y) {
        super(x, y, new Stats(60, 0));
    }

    @Override
    protected void onSimulationStep(float seconds) {}

    public void chase(Mob target, float seconds, float stopDistance) {
        float dx = target.x() - x();
        float dy = target.y() - y();
        float distance = (float) Math.hypot(dx, dy);
        if (distance > stopDistance) {
            float fraction = Math.min(SPEED * seconds, distance - stopDistance) / distance;
            moveTo(x() + dx * fraction, y() + dy * fraction);
        }
    }
}
