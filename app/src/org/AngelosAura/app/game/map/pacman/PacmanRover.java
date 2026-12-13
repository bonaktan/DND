package org.AngelosAura.app.game.map.pacman;

import java.util.List;
import org.AngelosAura.app.game.Navigation.Search;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;

/** Follows a checkpoint tree patrol and pursues the player while in sight. */
final class PacmanRover extends Skeleton {
    private static final float ROVER_NOTICE_RANGE = 3.5f;
    private static final float ROVER_LOSE_RANGE = 7f;
    private static final float ROVER_LOSE_SIGHT_SECONDS = 1.25f;
    private final List<Waypoint> patrol;
    private int nextCheckpoint;
    private Route patrolRoute;

    private boolean pursuing;
    private float unseenSeconds;

    /** Starts at the first waypoint of the patrol loop. */
    PacmanRover(List<Waypoint> patrol) {
        super(patrol.getFirst().x(), patrol.getFirst().y(), Search.DIJKSTRA, 0.2f);
        this.patrol = List.copyOf(patrol);
        nextCheckpoint = patrol.size() > 1 ? 1 : 0;
    }

    /** Shows the active patrol leg or pursuit route. */
    @Override
    public List<Waypoint> plannedRoute() {
        return patrolRoute == null ? super.plannedRoute() : patrolRoute.remaining();
    }

    /** Restarts the patrol after the player respawns. */
    @Override
    public void resetBehavior() {
        super.resetBehavior();
        pursuing = false;
        unseenSeconds = 0f;
        patrolRoute = null;
        nextCheckpoint = patrol.size() > 1 ? 1 : 0;
    }

    /**
     * Switches a rover between its patrol and a nearby player.
     *
     * <p>A wider escape radius prevents flickering at the detection boundary, and brief breaks in sight allow a chase around corners.
     *
     * <p>Time: O(1) average and worst case for the state change plus visibility, patrol or chase queries.<br>
     * Space: O(1) average and worst case beyond route storage.
     */
    @Override
    public boolean engage(Player player, float elapsed, float dx, float dy, TileCollisions terrain) {
        float distance = distanceSquared(player);
        boolean visible =
                (pursuing || distance <= ROVER_NOTICE_RANGE * ROVER_NOTICE_RANGE)
                        && terrain.clearPath(player.x() + 0.5f, player.y() + 0.5f, x() + 0.5f, y() + 0.5f);
        if (pursuing) {
            unseenSeconds = visible ? 0f : unseenSeconds + elapsed;
            pursuing = distance <= ROVER_LOSE_RANGE * ROVER_LOSE_RANGE && unseenSeconds < ROVER_LOSE_SIGHT_SECONDS;
        } else if (visible) {
            pursuing = true;
            unseenSeconds = 0f;
        }
        if (pursuing) {
            patrolRoute = null;
            chase(player, elapsed, STOP_DISTANCE);
        } else {
            patrol(elapsed);
        }
        return true;
    }

    /**
     * Resumes the tree patrol at its next waypoint after a chase.
     *
     * <p>Reuses the shared route cache when the skeleton is at a checkpoint and replans from its current position after a pursuit.
     *
     * <p>Time: O(s) for s attempted route segments, plus collision checks and O(n log n) for a route search over n tiles.<br>
     * Space: O(n) worst case for the route and search state.
     */
    private void patrol(float seconds) {
        clearChase();
        var checkpoint = patrol.get(nextCheckpoint);
        if (x() == checkpoint.x() && y() == checkpoint.y()) {
            if (patrol.size() == 1) return;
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
}
