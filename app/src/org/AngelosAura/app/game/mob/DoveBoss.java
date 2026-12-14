package org.AngelosAura.app.game.mob;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.SaveGame.BossState;
import org.AngelosAura.app.game.SaveGame.SummonState;
import org.AngelosAura.app.game.content.GameAssets.BossSpawn;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;

/**
 * Runs Dove's ranged attacks, close-range strikes, and skeleton waves.
 *
 * <p>Time: O(p) average and worst case per step for p active projectiles, plus terrain sweeps.<br>
 * Space: O(p) average and worst case for the active projectile list.
 */
public final class DoveBoss extends Mob {
    public static final double WAVE_RESPAWN_SECONDS = 5d;
    private static final double WARMUP_SECONDS = 5d;
    private static final double OPENING_WAVE_SECONDS = 3d;
    private static final float MELEE_REACH = 1.2f;
    private static final float MELEE_COOLDOWN = 1f;
    private static final float RESUMED_CAST_SECONDS = 0.25f;
    private static final float RANGED_COOLDOWN = 0.7f;
    private static final float FAN_SPEED = 4.2f;
    private static final float RING_SPEED = 2.8f;
    private static final int FAN_SHOTS = 5;
    private static final int RING_SHOTS = 10;
    private static final double FAN_SPACING = Math.toRadians(22);
    private static final double RING_SPACING = 2d * Math.PI / RING_SHOTS;
    private static final float PROJECTILE_RADIUS = 0.24f;
    private static final float PROJECTILE_LIFETIME = 5f;
    private static final float PROJECTILE_HIT_GRACE = 0.3f;
    private static final float IMPACT_SECONDS = 0.24f;
    private static final int MELEE_DAMAGE = 20;
    private static final int RANGED_DAMAGE = 7;

    /** Represents one live projectile and its fan or ring artwork in world tile units. */
    public record Projectile(float x, float y, float vx, float vy, float remaining, boolean ring) {}

    /** Locates the most recent damaging contact and its animation age in simulation seconds. */
    public record Impact(float x, float y, float age) {}

    private final List<Tile> summonSpawns;
    private final List<Projectile> projectiles = new ArrayList<>();
    private final List<Projectile> projectileView = Collections.unmodifiableList(projectiles);
    private double warmupRemaining = WARMUP_SECONDS;
    private double waveRespawnRemaining = WAVE_RESPAWN_SECONDS;
    private float attackRemaining;
    private int volley;
    private float hitGraceRemaining;
    private Impact impact;

    /** Places Dove with full health and retains the authored summon sequence in O(1) average and worst-case time and space. */
    public DoveBoss(BossSpawn spawn) {
        super(spawn.tile().x(), spawn.tile().y(), new Stats(650, 0));
        summonSpawns = spawn.summonSpawns();
    }

    /** Returns the live projectile view in O(1) average and worst-case time and space. */
    public List<Projectile> projectiles() {
        return projectileView;
    }

    /** Returns the current impact for rendering in O(1) average and worst-case time and space. */
    public Impact impact() {
        return impact;
    }

    /** Returns the immutable skeleton wave positions in O(1) average and worst-case time and space. */
    public List<Tile> waveSpawns() {
        return summonSpawns;
    }

    /**
     * Advances the opening and wave respawn countdowns and signals when to spawn a group.
     *
     * <p>The opening wave fires on crossing its threshold. Later waves wait until every skeleton from the prior wave was dead for the entire step.
     * <br>
     * Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public boolean advanceWave(float elapsed, boolean waveWasCleared) {
        double waveThreshold = WARMUP_SECONDS - OPENING_WAVE_SECONDS;
        boolean openingWavePending = warmupRemaining > waveThreshold;
        warmupRemaining = Math.max(0d, warmupRemaining - elapsed);
        if (warmupRemaining > waveThreshold) return false;
        if (!openingWavePending) {
            if (!waveWasCleared) return false;
            waveRespawnRemaining -= elapsed;
            if (waveRespawnRemaining > 0d) return false;
        }
        waveRespawnRemaining = WAVE_RESPAWN_SECONDS;
        return true;
    }

    /** Selects Dove's boss artwork in O(1) average and worst-case time and space. */
    @Override
    public String textureId() {
        return "dove-boss";
    }

    /** Reduces incoming damage by 40%, rounding fractional damage up, in O(1) average and worst-case time and space. */
    @Override
    protected int damageAfterDefense(int damage) {
        return damage - (int) (2L * damage / 5);
    }

    /** Keeps Dove stationary while the session resolves combat in O(1) average and worst-case time and space. */
    @Override
    protected void onSimulationStep(float seconds) {}

    /**
     * Resolves existing shots, then chooses a melee strike or emits a fan or ring of projectiles.
     *
     * <p>Compacts surviving shots in place and gives the player a short grace period between projectile hits.<br>
     * Time: O(p) average and worst case for p in-flight shots, plus terrain queries.<br>
     * Space: O(p) for active shots and O(1) auxiliary space per step.
     */
    public int advanceAttacks(float elapsed, Mob player, float startX, float startY, TileCollisions terrain) {
        if (warmupRemaining > 0d) return 0;
        float targetX = player.x() + 0.5f;
        float targetY = player.y() + 0.5f;
        if (impact != null) {
            float age = impact.age() + elapsed;
            impact = age < IMPACT_SECONDS ? new Impact(impact.x(), impact.y(), age) : null;
        }
        hitGraceRemaining = Math.max(0f, hitGraceRemaining - elapsed);
        int damage = 0;
        int survivors = 0;
        for (int index = 0; index < projectiles.size(); index++) {
            var shot = projectiles.get(index);
            float travel = Math.min(elapsed, shot.remaining());
            float endX = shot.x() + shot.vx() * travel;
            float endY = shot.y() + shot.vy() * travel;
            float playerFraction = travel / elapsed;
            float hit =
                    contactFraction(
                            shot.x() - (startX + 0.5f),
                            shot.y() - (startY + 0.5f),
                            endX - shot.x() - (player.x() - startX) * playerFraction,
                            endY - shot.y() - (player.y() - startY) * playerFraction);
            if (hit <= 1f && terrain.clearPath(shot.x(), shot.y(), shot.x() + (endX - shot.x()) * hit, shot.y() + (endY - shot.y()) * hit)) {
                if (hitGraceRemaining == 0f) {
                    damage = RANGED_DAMAGE;
                    hitGraceRemaining = PROJECTILE_HIT_GRACE;
                    impact = new Impact(shot.x() + (endX - shot.x()) * hit, shot.y() + (endY - shot.y()) * hit, 0f);
                }
            } else if (travel < shot.remaining() && terrain.clearPath(shot.x(), shot.y(), endX, endY)) {
                projectiles.set(survivors++, new Projectile(endX, endY, shot.vx(), shot.vy(), shot.remaining() - travel, shot.ring()));
            }
        }
        if (survivors < projectiles.size()) projectiles.subList(survivors, projectiles.size()).clear();

        if (attackRemaining > 0f) attackRemaining -= elapsed;
        if (attackRemaining > 0f) return damage;
        float originX = x() + 0.5f;
        float originY = y() + 0.5f;
        float dx = targetX - originX;
        float dy = targetY - originY;
        if (dx * dx + dy * dy <= MELEE_REACH * MELEE_REACH && terrain.clearPath(originX, originY, targetX, targetY)) {
            attackRemaining = MELEE_COOLDOWN;
            impact = new Impact(targetX, targetY, 0f);
            return damage + MELEE_DAMAGE;
        }
        attackRemaining += RANGED_COOLDOWN;
        fireVolley(originX, originY, Math.atan2(dy, dx));
        return damage;
    }

    /**
     * Aims two fans at the player before firing a full ring, offsetting alternate rings by half a gap.
     *
     * <p>Time: O(1) average and worst case for the fixed volley sizes, plus any array growth.<br>
     * Space: O(1) for each volley, with O(p) peak allocation when a list of p shots grows.
     */
    private void fireVolley(float x, float y, double aim) {
        boolean ring = volley % 3 == 2;
        int count = ring ? RING_SHOTS : FAN_SHOTS;
        float speed = ring ? RING_SPEED : FAN_SPEED;
        double spacing = ring ? RING_SPACING : FAN_SPACING;
        double angle = ring ? (volley == 2 ? 0d : spacing / 2d) : aim - (count / 2) * spacing;
        for (int index = 0; index < count; index++, angle += spacing) {
            projectiles.add(new Projectile(x, y, (float) (speed * Math.cos(angle)), (float) (speed * Math.sin(angle)), PROJECTILE_LIFETIME, ring));
        }
        volley = (volley + 1) % 6;
    }

    /**
     * Finds when the relative projectile path first enters the player hit radius.
     *
     * <p>Solves the segment-circle intersection with the projectile's displacement measured relative to the moving player.<br>
     * Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    private static float contactFraction(float x, float y, float dx, float dy) {
        float outside = x * x + y * y - PROJECTILE_RADIUS * PROJECTILE_RADIUS;
        if (outside <= 0f) return 0f;
        float lengthSquared = dx * dx + dy * dy;
        float along = x * dx + y * dy;
        float discriminant = along * along - lengthSquared * outside;
        if (lengthSquared == 0f || along >= 0f || discriminant < 0f) return Float.POSITIVE_INFINITY;
        return (-along - (float) Math.sqrt(discriminant)) / lengthSquared;
    }

    /**
     * Captures Dove's health and timers together with the session's ordered summons.
     *
     * <p>The save copies the living summon states and omits transient attacks.
     *
     * <p>Time: O(n) average and worst case for n living summons.<br>
     * Space: O(n) average and worst case for the immutable snapshot.
     */
    public BossState snapshot(List<SummonState> summons) {
        return new BossState(health(), warmupRemaining, waveRespawnRemaining, summons);
    }

    /** Restores durable encounter state in O(p) average and worst-case time to clear p transient shots and O(1) auxiliary space. */
    public void restore(BossState state) {
        restoreSavedHealth(state.health());
        warmupRemaining = Math.min(WARMUP_SECONDS, state.warmupRemaining());
        waveRespawnRemaining = Math.min(WAVE_RESPAWN_SECONDS, state.waveRespawnRemaining());
        resetAttacks();
        if (warmupRemaining == 0d) attackRemaining = RESUMED_CAST_SECONDS;
    }

    /** Clears the fight after player defeat in O(p) average and worst-case time for p shots and O(1) auxiliary space. */
    public void resetFight() {
        restoreHealth();
        warmupRemaining = WARMUP_SECONDS;
        waveRespawnRemaining = WAVE_RESPAWN_SECONDS;
        resetAttacks();
    }

    /** Clears transient attacks in O(p) average and worst-case time for p shots and O(1) auxiliary space. */
    public void resetAttacks() {
        attackRemaining = 0f;
        volley = 0;
        hitGraceRemaining = 0f;
        impact = null;
        projectiles.clear();
    }

    /**
     * Pursues the player throughout the boss arena using the ordinary skeleton route planner.
     *
     * <p>Time: O(1) average for direct pursuit and O(n log n) worst case to plan a route on n tiles, plus collision queries.<br>
     * Space: O(n) average upper bound and worst case for a route search on n tiles.
     */
    public static final class SummonedSkeleton extends Skeleton {
        /** Spawns a skeleton at its authored home in O(1) average and worst-case time and space. */
        public SummonedSkeleton(Tile home) {
            super(home.x(), home.y());
        }

        /**
         * Pursues any player in the arena, using the skeleton's collision-aware movement.
         *
         * <p>Time: O(1) average for direct pursuit and O(n log n) worst case for a new route on n tiles, plus collision queries.<br>
         * Space: O(n) worst case for pathfinding scratch and the route.
         */
        @Override
        public boolean engage(Player player, float seconds, float dx, float dy, TileCollisions terrain) {
            chase(player, seconds, STOP_DISTANCE);
            return true;
        }
    }
}
