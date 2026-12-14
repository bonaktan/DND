package org.AngelosAura.app.game;

import java.util.List;
import java.util.function.Consumer;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.TileCollisions.Movement;

/**
 * Provides shared health, positioning, movement, and route planning for simulated actors.
 *
 * <p>Stores the actor's origin and collision footprint. Route planning delegates to the map navigator using the actor’s footprint.
 */
public abstract class Mob {
    public static final float SPRITE_WIDTH_PIXELS = 32f;

    /** Identifies an integer sprite origin in a route. */
    public record Waypoint(int x, int y) {}

    /**
     * Tracks an actor's progress along an immutable waypoint list.
     *
     * <p>Time: O(s) average and worst case for s attempted segments, plus collision queries.<br>
     * Space: O(1) for the cursor and list reference.
     */
    protected final class Route {
        private final List<Waypoint> waypoints;
        private int next;

        /** Wraps a planned path with a cursor. */
        public Route(List<Waypoint> waypoints) {
            this.waypoints = waypoints;
        }

        /** Reports whether another segment remains. */
        public boolean hasNext() {
            return next < waypoints.size();
        }

        /** Returns the unvisited immutable waypoints. */
        public List<Waypoint> remaining() {
            return waypoints.subList(next, waypoints.size());
        }

        /**
         * Spends movement distance along the route and returns the remainder, or a negative value on obstruction.
         *
         * <p>Time: O(s) average and worst case for s attempted segments, plus collision queries.<br>
         * Space: O(1) extra steering state.
         */
        public float advance(float budget) {
            return advance(budget, null);
        }

        /**
         * Spends movement distance and optionally reports each resolved segment.
         *
         * <p>Time: O(s) average and worst case for s attempted segments, plus collision queries and callbacks.<br>
         * Space: O(1) extra steering state.
         */
        public float advance(float budget, Movement movement) {
            while (budget > 0f && hasNext()) {
                var waypoint = waypoints.get(next);
                float dx = waypoint.x() - x;
                float dy = waypoint.y() - y;
                float distance = (float) Math.hypot(dx, dy);
                if (budget < distance) {
                    float fraction = budget / distance;
                    return moveTo(x + dx * fraction, y + dy * fraction, movement) ? 0f : -1f;
                }
                if (!moveTo(waypoint.x(), waypoint.y(), movement)) {
                    return -1f;
                }
                next++;
                budget -= distance;
            }
            return budget;
        }
    }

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
    private Consumer<Mob> damageObserver;
    private int earnedXp;
    private Navigation navigation;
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
    public int maxHealth() {
        return stats.health();
    }

    /** Returns whether this actor accepts damage in O(1) average and worst-case time and space. */
    protected boolean takesDamage() {
        return true;
    }

    /** Returns the damage remaining after the actor's defense in O(1) average and worst-case time and space. */
    protected int damageAfterDefense(int damage) {
        return damage;
    }

    /**
     * Applies damage after defense and reports any health loss before an actor can move or respawn.
     *
     * <p>Time and space: O(1) average and worst case, plus the damage observer.
     */
    protected final void takeDamage(int damage) {
        if (!takesDamage()) return;
        int previousHealth = health;
        health = Math.max(0, health - damageAfterDefense(damage));
        if (health < previousHealth && damageObserver != null) damageObserver.accept(this);
    }

    /** Connects this actor's damage notifications to its session. */
    final void observeDamage(Consumer<Mob> observer) {
        damageObserver = observer;
    }

    /** Restores saved health within the actor's current bounds. */
    protected final void restoreSavedHealth(int savedHealth) {
        health = Math.clamp(savedHealth, 0, maxHealth());
    }

    /** Adds health up to the actor's current maximum. */
    protected final void heal(int amount) {
        health = (int) Math.min(maxHealth(), (long) health + amount);
    }

    /** Resets current health to the configured maximum. */
    protected final void restoreHealth() {
        health = maxHealth();
    }

    /** Transfers current health from another actor, capped at this actor's maximum. */
    protected final void carryHealthFrom(Mob previous) {
        health = Math.min(previous.health(), maxHealth());
    }

    /** Returns starting and earned XP with a saturating sum. */
    public final int xp() {
        return (int) Math.min((long) stats.xp() + earnedXp, Integer.MAX_VALUE);
    }

    /** Adds earned experience with a saturating sum. */
    protected final void gainExperience(int points) {
        if (points < 0) {
            throw new IllegalArgumentException("XP gain must be nonnegative");
        }
        earnedXp = (int) Math.min((long) earnedXp + points, Integer.MAX_VALUE);
    }

    /** Returns XP earned during play. */
    protected final int earnedExperience() {
        return earnedXp;
    }

    /** Replaces earned experience. */
    protected final void setEarnedExperience(int points) {
        if (points < 0) {
            throw new IllegalArgumentException("Earned XP must be nonnegative");
        }
        earnedXp = points;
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

    /** Sets the collision shape and origin for a chosen placement. */
    protected final void place(TileCollisions.MobCollisions collisions, float x, float y) {
        this.collisions = collisions;
        this.x = x;
        this.y = y;
    }

    /** Installs the shared map navigator for this actor. */
    protected final void useNavigation(Navigation navigation) {
        this.navigation = navigation;
    }

    /** Returns the footprint used to resolve this actor's movement. */
    protected final TileCollisions.MobCollisions movementCollisions() {
        return collisions;
    }

    /**
     * Plans a route from this actor's current position with its installed footprint.
     *
     * <p>Time: O(n log n) average upper bound and worst case for n tiles, plus collision queries.<br>
     * Space: O(n) average upper bound and worst case for the search and returned route.
     */
    protected final List<Waypoint> findRoute(Waypoint target, boolean allowRandomFallback) {
        return navigation.findRoute(collisions, x, y, target, allowRandomFallback);
    }

    /** Plans a route with the selected search in O(n log n) time and O(n) space for n tiles, plus collision queries. */
    protected final List<Waypoint> findRoute(Waypoint target, Navigation.Search search) {
        return navigation.findRoute(collisions, x, y, target, false, search);
    }

    /**
     * Shares a preplanned patrol leg when the actor starts at its authored checkpoint.
     *
     * <p>Time: Expected O(1) lookup for cached legs. A cache miss costs O(n log n) worst-case search time for n tiles, plus collision queries.<br>
     * Space: O(1) for lookup and O(n) worst case for a new cached route and its search.
     */
    protected final List<Waypoint> findPatrolLeg(Waypoint start, Waypoint target) {
        return x == start.x() && y == start.y() ? navigation.patrolLeg(collisions, start, target) : findRoute(target, false);
    }

    /** Finds an open tile origin near a continuous target for this mob's footprint. */
    protected final Waypoint routeTarget(float x, float y) {
        return navigation.nearTarget(collisions, x, y);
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
