package org.AngelosAura.app.game.mob;

import java.util.List;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.Navigation.Search;
import org.AngelosAura.app.game.map.TileCollisions;

/**
 * Pursues the player with direct steering and collision-aware detours.
 *
 * <p>The skeleton stores its current goal and a cursor into an immutable route. The session coordinates attacks after the player moves.
 *
 * <p>Time: O(s) average and worst case for s movement segments, plus collision queries and any new route search.<br>
 * Space: O(r) for r waypoints in the retained route.
 */
public class Skeleton extends Mob {
    public static final float REACH = 0.85f;
    protected static final float STOP_DISTANCE = REACH * 0.8f;
    private static final float NOTICE_RANGE = 4f;
    private static final float SPEED = 2.5f;
    private final Search search;
    private final float replanInterval;
    private float replanRemaining;

    private Waypoint goal;
    private Route route;

    /** Creates a full-health skeleton with Dijkstra detours. */
    public Skeleton(float x, float y) {
        this(x, y, Search.DIJKSTRA, 0f);
    }

    /** Sets the route strategy and detour refresh interval. */
    protected Skeleton(float x, float y, Search search, float replanInterval) {
        super(x, y, new Stats(60, 0));
        this.search = search;
        this.replanInterval = replanInterval;
    }

    /** Leaves movement to the session's combat step so the chase uses updated player coordinates. */
    @Override
    protected void onSimulationStep(float seconds) {}

    /** Returns the remaining waypoints around an obstacle. */
    @Override
    public List<Waypoint> plannedRoute() {
        return route == null ? List.of() : route.remaining();
    }

    /** Clears the current route when pursuit ends or the skeleton is repositioned. */
    public void clearChase() {
        goal = null;
        route = null;
        replanRemaining = 0f;
    }

    /** Keeps all skeleton behaviors on the same artwork. */
    @Override
    public final String textureId() {
        return "skeleton";
    }

    /** Clears pursuit when the encounter returns to its home. */
    public void resetBehavior() {
        clearChase();
    }

    /** Ordinary skeletons stay defeated until the map resets. */
    public boolean readyToRespawn(float seconds) {
        return false;
    }

    /** Pursues a nearby player and reports whether this skeleton can attack. */
    public boolean engage(Player player, float seconds, float dx, float dy, TileCollisions terrain) {
        if (distanceSquared(player) > NOTICE_RANGE * NOTICE_RANGE) return false;
        chase(player, seconds, STOP_DISTANCE);
        return true;
    }

    /** Measures range from the skeleton's anchor to another actor. */
    public final float distanceSquared(Mob target) {
        float dx = x() - target.x();
        float dy = y() - target.y();
        return dx * dx + dy * dy;
    }

    /** Pursues the supplied actor using the coordinate-based chase, with the same route costs. */
    public void chase(Mob target, float seconds, float stopDistance) {
        chase(target.x(), target.y(), seconds, stopDistance);
    }

    /**
     * Moves toward the target, planning a detour if terrain blocks the approach.
     *
     * <p>Keeps a route for the same target tile and replans if the tile changes or a segment is blocked. A refresh interval can limit detours to one
     * every fifth of a second while following a valid route. A clear direct approach stops at melee distance. If a detour cannot bring the skeleton
     * closer, its ordinary movement sweep can still approach or slide along the obstruction.
     *
     * <p>Time: O(s) average and worst case for s attempted route segments, plus collision queries and an O(n log n) worst-case search for n tiles
     * when replanning.<br>
     * Space: O(r) for r retained waypoints, and O(n) scratch while searching.
     */
    public void chase(float targetX, float targetY, float seconds, float stopDistance) {
        replanRemaining = Math.max(0f, replanRemaining - seconds);
        float dx = targetX - x();
        float dy = targetY - y();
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
            var nextGoal = routeTarget(targetX, targetY);
            if (nextGoal == null) {
                clearChase();
            } else if (!nextGoal.equals(goal) && (replanRemaining == 0f || route == null || !route.hasNext())) {
                goal = nextGoal;
                route = new Route(findRoute(goal, search));
                replanRemaining = replanInterval;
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
