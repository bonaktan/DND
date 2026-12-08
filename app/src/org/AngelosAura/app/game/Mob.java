package org.AngelosAura.app.game;

/** Provides shared health, positioning, and collision-aware movement for simulated actors. */
public abstract class Mob {
    public static final float SPRITE_WIDTH_PIXELS = 32f;

    /** Holds an actor's configured maximum health, experience, and level. */
    public record Stats(int health, int xp, int level) {
        public static final Stats DEFAULT = new Stats(100, 0, 1);

        /** Builds an actor stat line with the default level. */
        public Stats(int health, int xp) {
            this(health, xp, DEFAULT.level());
        }

        /**
         * Rejects negative health or experience and levels below one before creating the stat line.
         */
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

    /** Sets the collision shape and origin after the session has chosen a placement. */
    final void place(TileCollisions.MobCollisions collisions, float x, float y) {
        this.collisions = collisions;
        this.x = x;
        this.y = y;
    }

    /** Attempts to reach the requested origin without observing intermediate segments. */
    protected final boolean moveTo(float x, float y) {
        return moveTo(x, y, null);
    }

    /**
     * Attempts to move the actor's origin to the requested destination.
     *
     * <p>Delegates to the collision sweep when a footprint is installed and optionally reports each
     * resolved segment. Returns whether the destination was reached.
     *
     * <p>Time: O(1) average and worst case with empty collision geometry, otherwise follows the
     * sweep. Observer cost is separate.<br>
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
