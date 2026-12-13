package org.AngelosAura.app.game.mob;

import java.util.List;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.Navigation.Search;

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
    private final Search search;
    private final float replanInterval;
    private float replanRemaining;

    private Waypoint goal;
    private Route route;
    private List<Waypoint> patrol = List.of();
    private int nextCheckpoint = 1;
    private Route patrolRoute;

    /** Creates a full-health skeleton with Dijkstra detours in O(1) time and space. */
    public Skeleton(float x, float y) {
        this(x, y, Search.DIJKSTRA, 0f);
    }

    /** Creates a full-health skeleton with the selected detour search in O(1) time and space. */
    public Skeleton(float x, float y, Search search) {
        this(x, y, search, 0.2f);
    }

    /** Creates a hostile patrol with an ordered loop in O(p) time and space for p checkpoints. */
    public Skeleton(List<Waypoint> patrol) {
        this(patrol.getFirst().x(), patrol.getFirst().y(), Search.DIJKSTRA, 0.2f);
        this.patrol = List.copyOf(patrol);
    }

    /** Sets the route strategy and detour refresh interval in O(1) time and space. */
    private Skeleton(float x, float y, Search search, float replanInterval) {
        super(x, y, new Stats(60, 0));
        this.search = search;
        this.replanInterval = replanInterval;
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
        return route != null ? route.remaining() : patrolRoute == null ? List.of() : patrolRoute.remaining();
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
        replanRemaining = 0f;
    }

    /** Returns a repositioned skeleton to its initial patrol state in O(1) time and space. */
    public void resetPatrol() {
        clearChase();
        patrolRoute = null;
        nextCheckpoint = 1;
    }

    /**
     * Resumes the authored patrol at its next waypoint after a chase.
     *
     * <p>Reuses the shared route cache when the skeleton is at a checkpoint and replans from its current position after a pursuit.
     *
     * <p>Time: O(s) for s attempted route segments, plus collision checks and O(n log n) for a route search over n tiles.<br>
     * Space: O(n) worst case for the route and search state.
     */
    public void patrol(float seconds) {
        clearChase();
        var checkpoint = patrol.get(nextCheckpoint);
        if (x() == checkpoint.x() && y() == checkpoint.y()) {
            nextCheckpoint = (nextCheckpoint + 1) % patrol.size();
            patrolRoute = null;
        }
        if (patrolRoute == null) {
            var start = patrol.get(Math.floorMod(nextCheckpoint - 1, patrol.size()));
            patrolRoute = new Route(findPatrolLeg(start, patrol.get(nextCheckpoint)));
        }
        if (patrolRoute.advance(3f * seconds) < 0f) {
            patrolRoute = null;
        }
    }

    /** Pursues the supplied actor using the coordinate-based chase, with the same route costs. */
    public void chase(Mob target, float seconds, float stopDistance) {
        chase(target.x(), target.y(), seconds, stopDistance);
    }

    /**
     * Moves toward the target, planning a detour if terrain blocks the approach.
     *
     * <p>Keeps a route for the same target tile and replans if the tile changes or a segment is blocked. Pacman pursuers limit detour refreshes to
     * one every fifth of a second while following a valid route. A clear direct approach stops at melee distance. If a detour cannot bring the
     * skeleton closer, its ordinary movement sweep can still approach or slide along the obstruction.
     *
     * <p>Time: O(s) average and worst case for s attempted route segments, plus collision queries and an O(n log n) worst-case search for n tiles
     * when replanning.<br>
     * Space: O(r) for r retained waypoints, and O(n) scratch while searching.
     */
    public void chase(float targetX, float targetY, float seconds, float stopDistance) {
        patrolRoute = null;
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
