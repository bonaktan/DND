package org.AngelosAura.app.game;

public abstract class Mob {
    public static final float SPRITE_WIDTH_PIXELS = 32f;

    public record Stats(int health, int xp, int level) {
        public static final Stats DEFAULT = new Stats(100, 0, 1);

        public Stats(int health, int xp) {
            this(health, xp, DEFAULT.level());
        }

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

    protected Mob(float x, float y) {
        this(x, y, Stats.DEFAULT);
    }

    protected Mob(float x, float y, Stats stats) {
        this.stats = java.util.Objects.requireNonNull(stats);
        health = stats.health();
        this.x = x;
        this.y = y;
    }

    public final int health() {
        return health;
    }

    public final int maxHealth() {
        return stats.health();
    }

    protected final void takeDamage(int damage) {
        health = Math.max(0, health - damage);
    }

    protected final void restoreHealth() {
        health = maxHealth();
    }

    protected final void carryHealthFrom(Mob previous) {
        health = Math.min(previous.health(), maxHealth());
    }

    public final int xp() {
        return stats.xp();
    }

    public final int level() {
        return stats.level();
    }

    public String textureId() {
        return getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
    }

    public final float x() {
        return x;
    }

    public final float y() {
        return y;
    }

    public final void simulateStep(float seconds) {
        onSimulationStep(seconds);
    }

    protected abstract void onSimulationStep(float seconds);

    @FunctionalInterface
    protected interface Movement {
        void segment(float startX, float startY, float endX, float endY);
    }

    final void place(TileCollisions.MobCollisions collisions, float x, float y) {
        this.collisions = collisions;
        this.x = x;
        this.y = y;
    }

    protected final boolean moveTo(float x, float y) {
        return moveTo(x, y, null);
    }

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
