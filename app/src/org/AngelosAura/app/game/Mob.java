package org.AngelosAura.app.game;

public abstract class Mob {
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
    private float x;
    private float y;

    protected Mob(float x, float y) {
        this(x, y, Stats.DEFAULT);
    }

    protected Mob(float x, float y, Stats stats) {
        this.stats = java.util.Objects.requireNonNull(stats);
        moveTo(x, y);
    }

    public final int health() {
        return stats.health();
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

    protected final void moveTo(float x, float y) {
        this.x = x;
        this.y = y;
    }
}
