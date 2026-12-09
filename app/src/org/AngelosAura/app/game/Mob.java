package org.AngelosAura.app.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Provides shared health, positioning, movement, and route planning for simulated actors.
 *
 * <p>Stores the actor's origin and collision footprint. Route planning builds a temporary tile search using that footprint.
 *
 * <p>Time: O(1) average and worst case for state access. See the movement and route methods for their bounds.<br>
 * Space: O(1) average and worst case per actor, plus the shared footprint and temporary route search.
 */
public abstract class Mob {
    public static final float SPRITE_WIDTH_PIXELS = 32f;

    private static final double DIAGONAL_DISTANCE = Math.sqrt(2);

    /**
     * Identifies an integer sprite origin in a route.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public record Waypoint(int x, int y) {}

    /**
     * Holds a queued tile index and its current path distance.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private record Visit(int tile, double distance) {}

    /** Holds an actor's configured maximum health, experience, and level. */
    public record Stats(int health, int xp, int level) {
        public static final Stats DEFAULT = new Stats(100, 0, 1);

        /** Builds an actor stat line with the default level. */
        public Stats(int health, int xp) {
            this(health, xp, DEFAULT.level());
        }

        /** Rejects negative health or experience and levels below one before creating the stat line. */
        public Stats {
            if (health < 0 || xp < 0) {
                throw new IllegalArgumentException("Health and XP must be nonnegative");
            }
            if (level < 1) {
                throw new IllegalArgumentException("Level must be positive");
            }
        }
    }

    private final Stats stats;
    private int health;
    private TileCollisions.MobCollisions collisions = TileCollisions.MobCollisions.EMPTY;
    private float x;
    private float y;

    /** Creates an actor at the given origin with default stats. */
    protected Mob(float x, float y) {
        this(x, y, Stats.DEFAULT);
    }

    /** Creates an actor at the given origin with full health and the supplied stats. */
    protected Mob(float x, float y, Stats stats) {
        this.stats = java.util.Objects.requireNonNull(stats);
        health = stats.health();
        this.x = x;
        this.y = y;
    }

    /** Returns the actor's current health. */
    public final int health() {
        return health;
    }

    /** Returns the actor's configured maximum health. */
    public final int maxHealth() {
        return stats.health();
    }

    /** Subtracts damage while keeping health at or above zero. */
    protected final void takeDamage(int damage) {
        health = Math.max(0, health - damage);
    }

    /** Resets current health to the configured maximum. */
    protected final void restoreHealth() {
        health = maxHealth();
    }

    /** Transfers current health from another actor, capped at this actor's maximum. */
    protected final void carryHealthFrom(Mob previous) {
        health = Math.min(previous.health(), maxHealth());
    }

    /** Returns the actor's configured experience. */
    public final int xp() {
        return stats.xp();
    }

    /** Returns the actor's configured level. */
    public final int level() {
        return stats.level();
    }

    /** Derives the artwork key from the actor's class name using locale-independent lowercase. */
    public String textureId() {
        return getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
    }

    /** Returns the horizontal world coordinate of the sprite origin. */
    public final float x() {
        return x;
    }

    /** Returns the vertical world coordinate of the sprite origin. */
    public final float y() {
        return y;
    }

    /**
     * Returns a read-only list of remaining planned waypoints, excluding the current origin.
     *
     * <p>The default has no active route. Subclasses that follow routes can expose their remaining waypoints here.
     *
     * <p>Time: O(1) average and worst case for the default.<br>
     * Space: O(1) average and worst case for the default.
     */
    public List<Waypoint> plannedRoute() {
        return List.of();
    }

    /** Advances this actor's behavior by one simulation step. */
    public final void simulateStep(float seconds) {
        onSimulationStep(seconds);
    }

    /** Implements the actor-specific work for one simulation step. */
    protected abstract void onSimulationStep(float seconds);

    /** Receives resolved motion segments in traversal order. */
    @FunctionalInterface
    protected interface Movement {
        /** Observes a single resolved segment from start to end in world coordinates. */
        void segment(float startX, float startY, float endX, float endY);
    }

    /**
     * Sets the collision shape and origin for a chosen placement.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    protected final void place(TileCollisions.MobCollisions collisions, float x, float y) {
        this.collisions = collisions;
        this.x = x;
        this.y = y;
    }

    /**
     * Returns the footprint used to resolve this actor's movement.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    protected final TileCollisions.MobCollisions movementCollisions() {
        return collisions;
    }

    /**
     * Finds a collision-free route from the actor's current origin to an in-bounds waypoint.
     *
     * <p>A clear straight segment is already shortest. Otherwise Dijkstra's algorithm visits tile origins in increasing distance order using a
     * min-heap. Edges go to the eight neighboring origins and cost their Euclidean length. Each edge must pass the same footprint sweep as movement,
     * including diagonals. A fractional start connects to the corners of its enclosing grid cell that it can reach directly. Distances and
     * predecessors are indexed by flattened tile coordinates. The returned route excludes the start. If the target is unreachable and random fallback
     * is enabled, reservoir sampling picks uniformly from the reachable tiles other than the start. The route is empty when no destination is found
     * or the mob is already at the target.
     *
     * <p>Time: O(n log n) average and worst-case search bound for n map tiles, with O(n) collision queries. A direct route needs just one query.<br>
     * Space: O(n) average and worst-case search bound, plus collision-query scratch.
     */
    protected final List<Waypoint> findRoute(int columns, int rows, Waypoint target, boolean allowRandomFallback) {
        if (target.x() < 0 || target.x() >= columns || target.y() < 0 || target.y() >= rows) {
            throw new IllegalArgumentException("Target waypoint is outside the map");
        }
        float startX = x;
        float startY = y;
        if (target.x() == startX && target.y() == startY) {
            return List.of();
        }
        if (collisions.clearPath(startX, startY, target.x(), target.y())) {
            return List.of(target);
        }

        int tileCount = Math.multiplyExact(columns, rows);
        var distances = new double[tileCount];
        Arrays.fill(distances, Double.POSITIVE_INFINITY);
        var previous = new int[tileCount];
        var frontier = new PriorityQueue<>(Comparator.comparingDouble(Visit::distance));
        for (int y = Math.max(0, (int) Math.floor(startY)); y <= Math.min(rows - 1, (int) Math.ceil(startY)); y++) {
            for (int x = Math.max(0, (int) Math.floor(startX)); x <= Math.min(columns - 1, (int) Math.ceil(startX)); x++) {
                if (collisions.clearPath(startX, startY, x, y)) {
                    int tile = y * columns + x;
                    double distance = Math.hypot(x - (double) startX, y - (double) startY);
                    distances[tile] = distance;
                    previous[tile] = -1;
                    frontier.add(new Visit(tile, distance));
                }
            }
        }

        int destination = -1;
        int reachable = 0;
        var random = ThreadLocalRandom.current();
        while (!frontier.isEmpty()) {
            var visit = frontier.remove();
            if (visit.distance() != distances[visit.tile()]) {
                continue;
            }
            int x = visit.tile() % columns;
            int y = visit.tile() / columns;
            if (x != startX || y != startY) {
                if (x == target.x() && y == target.y()) {
                    destination = visit.tile();
                    break;
                }
                if (allowRandomFallback && random.nextInt(++reachable) == 0) {
                    destination = visit.tile();
                }
            }
            for (int nextY = Math.max(0, y - 1); nextY <= Math.min(rows - 1, y + 1); nextY++) {
                for (int nextX = Math.max(0, x - 1); nextX <= Math.min(columns - 1, x + 1); nextX++) {
                    int next = nextY * columns + nextX;
                    double distance = visit.distance() + (nextX != x && nextY != y ? DIAGONAL_DISTANCE : 1);
                    if (distance < distances[next] && collisions.clearPath(x, y, nextX, nextY)) {
                        distances[next] = distance;
                        previous[next] = visit.tile();
                        frontier.add(new Visit(next, distance));
                    }
                }
            }
        }

        var path = new ArrayList<Waypoint>();
        for (int tile = destination; tile != -1; tile = previous[tile]) {
            int x = tile % columns;
            int y = tile / columns;
            if (x != startX || y != startY) {
                path.add(new Waypoint(x, y));
            }
        }
        return path.reversed();
    }

    /** Attempts to reach the requested origin without observing intermediate segments. */
    protected final boolean moveTo(float x, float y) {
        return moveTo(x, y, null);
    }

    /**
     * Attempts to move the actor's origin to the requested destination.
     *
     * <p>Delegates to the collision sweep when a footprint is installed and optionally reports each resolved segment. Returns whether the destination
     * was reached.
     *
     * <p>Time: O(1) average and worst case with empty collision geometry, otherwise follows the sweep. Observer cost is separate.<br>
     * Space: O(1) local state, plus sweep and observer scratch.
     */
    protected final boolean moveTo(float x, float y, Movement movement) {
        if (collisions == TileCollisions.MobCollisions.EMPTY) {
            if (movement != null) {
                movement.segment(this.x, this.y, x, y);
            }
            this.x = x;
            this.y = y;
            return true;
        }
        var position = collisions.move(this.x, this.y, x, y, movement);
        this.x = position.x();
        this.y = position.y();
        return this.x == x && this.y == y;
    }
}
