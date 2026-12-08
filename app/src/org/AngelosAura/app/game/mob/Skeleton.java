package org.AngelosAura.app.game.mob;

import org.AngelosAura.app.game.Mob;

/** Represents a hostile mob whose chase is coordinated by the session's combat logic. */
public final class Skeleton extends Mob {
    private static final float SPEED = 2.5f;

    /** Creates a full-health skeleton at the supplied origin. */
    public Skeleton(float x, float y) {
        super(x, y, new Stats(60, 0));
    }

    /**
     * Leaves movement to the session's combat step so the chase uses updated player coordinates.
     */
    @Override
    protected void onSimulationStep(float seconds) {}

    /**
     * Moves the skeleton toward the target while respecting the stopping distance.
     *
     * <p>Normalizes the direction to the target and caps travel by the step's speed budget and the
     * remaining distance to the stopping point.
     *
     * <p>Time: O(1) average and worst-case steering work, plus collision resolution.<br>
     * Space: O(1) steering state, plus collision scratch.
     */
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
