package org.AngelosAura.app.game.mob;

import java.util.List;
import org.AngelosAura.app.game.Mob;

/**
 * Pursues the player with direct steering and collision-aware detours.
 *
 * <p>The skeleton stores its current goal and a cursor into an immutable route. The session coordinates attacks after the player moves.
 *
 * <p>Time: O(s) average and worst case for s movement segments, plus collision queries and any new route search.<br>
 * Space: O(r) for r waypoints in the retained route.
 */
public final class Skeleton extends Mob {
    private static final float SPEED = 2.5f;

    private Waypoint goal;
    private Route route;

    /** Creates a full-health skeleton at the supplied origin. */
    public Skeleton(float x, float y) {
        super(x, y, new Stats(60, 0));
    }

    /** Leaves movement to the session's combat step so the chase uses updated player coordinates. */
    @Override
    protected void onSimulationStep(float seconds) {}

    /**
     * Returns the remaining waypoints around an obstacle.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) for the immutable view.
     */
    @Override
    public List<Waypoint> plannedRoute() {
        return route == null ? List.of() : route.remaining();
    }

    /**
     * Clears the current route when pursuit ends or the skeleton is repositioned.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) for the reset state.
     */
    public void clearChase() {
        goal = null;
        route = null;
    }

    /**
     * Moves toward the target, planning a detour if terrain blocks the approach.
     *
     * <p>Keeps a route for the same target tile and replans if the tile changes or a segment is blocked. A clear direct approach stops at melee
     * distance. If a detour cannot bring the skeleton closer, its ordinary movement sweep can still approach or slide along the obstruction.
     *
     * <p>Time: O(s) average and worst case for s attempted route segments, plus collision queries and an O(n log n) worst-case search for n tiles
     * when replanning.<br>
     * Space: O(r) for r retained waypoints, and O(n) scratch while searching.
     */
    public void chase(Mob target, float seconds, float stopDistance) {
        float dx = target.x() - x();
        float dy = target.y() - y();
        float distance = (float) Math.hypot(dx, dy);
        if (distance == 0f) {
            clearChase();
            return;
        }

        float approach = Math.max(0f, distance - stopDistance);
        float fraction = (approach > 0f ? approach : distance) / distance;
        float budget = SPEED * seconds;
        if (movementCollisions().clearPath(x(), y(), x() + dx * fraction, y() + dy * fraction)) {
            clearChase();
        } else {
            var nextGoal = routeTarget(target.x(), target.y());
            if (nextGoal == null) {
                clearChase();
            } else if (!nextGoal.equals(goal)) {
                goal = nextGoal;
                route = new Route(findRoute(goal, false));
            }
            if (route != null && route.hasNext()) {
                if (route.advance(budget) < 0f) {
                    clearChase();
                }
                return;
            }
        }

        if (approach > 0f) {
            float step = Math.min(budget, approach) / distance;
            moveTo(x() + dx * step, y() + dy * step);
        }
    }
}
