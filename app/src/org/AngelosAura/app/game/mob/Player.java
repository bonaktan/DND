package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_DECELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;

import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Economy;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.TileCollisions.Movement;
import org.AngelosAura.app.game.map.TileCollisions.Position;

/** Turns directional input into velocity and collision-resolved movement, detecting map triggers along the resulting path. */
public final class Player extends Mob {
    public static final float POTION_DURATION = 20f;

    /** Names the player's directional artwork and pairs each walk with the idle pose facing the same way. */
    public enum Animation {
        IDLE("player"),
        IDLE_LEFT("player.idleLeft"),
        IDLE_RIGHT("player.idleRight"),
        IDLE_BACK("player.idleBack"),
        WALK_LEFT("player.walkLeft", IDLE_LEFT),
        WALK_RIGHT("player.walkRight", IDLE_RIGHT),
        WALK_BACK("player.walkBack", IDLE_BACK),
        WALK_FRONT("player.walkFront", IDLE);

        private final String textureId;
        private final Animation idle;

        /** Associates an idle pose with its artwork key. */
        Animation(String textureId) {
            this(textureId, null);
        }

        /** Associates a walk with its artwork key and matching idle pose. */
        Animation(String textureId, Animation idle) {
            this.textureId = textureId;
            this.idle = idle;
        }

        /** Returns the key used to look up this animation's artwork. */
        public String textureId() {
            return textureId;
        }
    }

    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private final List<MapTeleport> teleports;
    private final Movement onMovement = this::observeSegment;
    private Movement movementObserver;
    private MapTeleport enteredTeleport;
    private Animation facing = Animation.WALK_FRONT;
    private int inputX;
    private Economy economy = Economy.EMPTY;
    private float strengthPotionSeconds;
    private float speedPotionSeconds;
    private int inputY;
    private int pendingMoveX;
    private int pendingMoveY;
    private float velocityX;
    private float velocityY;
    private float velocityBeforeEdgeX;
    private float velocityBeforeEdgeY;

    /** Creates the player with default stats and no map triggers. */
    public Player(float x, float y, int columns, int rows, GameTuning tuning) {
        this(x, y, columns, rows, tuning, Stats.DEFAULT);
    }

    /** Creates the player with authored stats and no map triggers. */
    public Player(float x, float y, int columns, int rows, GameTuning tuning, Stats stats) {
        this(x, y, columns, rows, tuning, stats, List.of());
    }

    /** Creates a player with map triggers along its movement path. */
    public Player(float x, float y, int columns, int rows, GameTuning tuning, Stats stats, List<MapTeleport> teleports) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        this.teleports = teleports;
    }

    /** Returns the upgrades currently applied to this player. */
    public Economy economy() {
        return economy;
    }

    /** Sets the upgrades before applying purchases or restoring saved health. */
    public void setEconomy(Economy economy) {
        this.economy = economy;
    }

    /** Returns the authored maximum health plus lifetime XP and strength bonuses. */
    @Override
    public int maxHealth() {
        return (int) Math.min(Integer.MAX_VALUE, super.maxHealth() + 5L * experienceTiers() + 10L * economy.strength());
    }

    /** Returns sword damage with permanent bonuses and the active Strength Potion in constant time and space. */
    public int swordDamage() {
        int potionBonus = strengthPotionSeconds > 0f ? 15 : 0;
        return (int) Math.min(Integer.MAX_VALUE, 20 + 2L * experienceTiers() + 5L * economy.strength() + potionBonus);
    }

    /** Returns the remaining Strength Potion duration in constant time and space. */
    public float strengthPotionSeconds() {
        return strengthPotionSeconds;
    }

    /** Returns the remaining Speed Potion duration in constant time and space. */
    public float speedPotionSeconds() {
        return speedPotionSeconds;
    }

    /** Sets the active potion timers in constant time and space. */
    public void setPotionTimers(float strengthSeconds, float speedSeconds) {
        strengthPotionSeconds = strengthSeconds;
        speedPotionSeconds = speedSeconds;
    }

    /** Returns one progression tier per ten earned XP with a cap on passive bonuses. */
    private int experienceTiers() {
        return Math.min(30, earnedExperience() / 10);
    }

    /** Returns the pending teleport once and clears it. */
    public MapTeleport takeTeleport() {
        var teleport = enteredTeleport;
        enteredTeleport = null;
        return teleport;
    }

    /** Reports whether movement crossed a map transition in constant time and space. */
    public boolean hasPendingTeleport() {
        return enteredTeleport != null;
    }

    /** Projects a displacement within the map bounds using the player's current movement footprint. */
    public Position project(float dx, float dy) {
        return movementCollisions().move(x(), y(), Math.clamp(x() + dx, 0f, columns - 1f), Math.clamp(y() + dy, 0f, rows - 1f), null);
    }

    /** Installs a listener for collision-resolved movement. */
    public void observeMovement(Movement observer) {
        movementObserver = observer;
    }

    /**
     * Reports movement to the pickup listener and remembers the first crossing.
     *
     * <p>Scan for the earliest trigger on each segment until one is found, preserving list order on ties.
     *
     * <p>Time: O(n) average and worst case for n triggers plus the listener.<br>
     * Space: O(1) average and worst case beyond listener scratch.
     */
    private void observeSegment(float startX, float startY, float endX, float endY) {
        if (movementObserver != null) {
            movementObserver.segment(startX, startY, endX, endY);
        }
        if (enteredTeleport != null) return;
        double earliest = Double.POSITIVE_INFINITY;
        for (var teleport : teleports) {
            double entry = teleport.entryTime(startX, startY, endX, endY);
            if (entry < earliest) {
                earliest = entry;
                enteredTeleport = teleport;
            }
        }
    }

    /** Clears movement and pending teleport state after placement while preserving facing in constant time and space. */
    public void resetMovement() {
        inputX = 0;
        inputY = 0;
        pendingMoveX = 0;
        pendingMoveY = 0;
        velocityX = 0f;
        velocityY = 0f;
        velocityBeforeEdgeX = 0f;
        velocityBeforeEdgeY = 0f;
        enteredTeleport = null;
    }

    /**
     * Places the player across a wrapped edge and restores the velocity from the last movement step.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public void continueAcrossEdge(int x, int y) {
        place(movementCollisions(), x, y);
        velocityX = velocityBeforeEdgeX;
        velocityY = velocityBeforeEdgeY;
    }

    /** Carries held movement and velocity into an adjacent maze section. */
    public void carryMovementFrom(Player previous) {
        inputX = previous.inputX;
        inputY = previous.inputY;
        pendingMoveX = previous.pendingMoveX;
        pendingMoveY = previous.pendingMoveY;
        velocityX = previous.velocityX;
        velocityY = previous.velocityY;
    }

    /** Copies the last facing direction when entering a different map session. */
    public void carryFacingFrom(Player previous) {
        facing = previous.facing;
    }

    /**
     * Records held input, updates facing, and preserves a short press for the next simulation step.
     *
     * <p>The stronger input axis determines facing, with horizontal winning ties. Releasing input retains the previous direction.
     */
    public void setMovementInput(int dx, int dy) {
        inputX = dx;
        inputY = dy;
        // Keep a movement input that begins and ends between simulation updates.
        if (dx != 0 || dy != 0) {
            pendingMoveX = dx;
            pendingMoveY = dy;
            if (Math.abs((long) dx) >= Math.abs((long) dy)) {
                facing = dx < 0 ? Animation.WALK_LEFT : Animation.WALK_RIGHT;
            } else {
                facing = dy > 0 ? Animation.WALK_BACK : Animation.WALK_FRONT;
            }
        }
    }

    /** Selects the walk or idle animation in the player's last facing direction. */
    public Animation animation() {
        return inputX == 0 && inputY == 0 ? facing.idle : facing;
    }

    /**
     * Advances the player's position and velocity for the elapsed time.
     *
     * <p>Normalizes input and integrates a constant-acceleration ramp followed by travel at the target velocity. Clamps the destination to the map
     * and clears velocity on each blocked axis. Keeps the velocity just before the boundary clamp so edge warps can carry it across. Potion timers
     * advance only during simulation.
     *
     * <p>Time: O(1) average and worst case beyond movement collision and trigger checks.<br>
     * Space: O(1) average and worst case beyond movement scratch.
     */
    @Override
    protected void onSimulationStep(float seconds) {
        boolean hasPendingMove = pendingMoveX != 0 || pendingMoveY != 0;
        int dx = hasPendingMove ? pendingMoveX : inputX;
        int dy = hasPendingMove ? pendingMoveY : inputY;
        pendingMoveX = 0;
        pendingMoveY = 0;

        float inputLength = (float) Math.hypot(dx, dy);
        float speedMultiplier = 1f + 0.03f * experienceTiers() + 0.15f * economy.speed();
        if (speedPotionSeconds > 0f) speedMultiplier *= 1.3f;
        float speedPerInput = tuning.get(PLAYER_SPEED) * speedMultiplier / Math.max(1f, inputLength);
        float targetX = dx * speedPerInput;
        float targetY = dy * speedPerInput;
        float rate = tuning.get(inputLength > 0f ? PLAYER_ACCELERATION : PLAYER_DECELERATION);
        float timeToTarget = (float) Math.hypot(targetX - velocityX, targetY - velocityY) / rate;
        float rampTime = Math.min(seconds, timeToTarget);
        float nextVelocityX = targetX;
        float nextVelocityY = targetY;
        if (rampTime < timeToTarget) {
            float progress = rampTime / timeToTarget;
            nextVelocityX = velocityX + (targetX - velocityX) * progress;
            nextVelocityY = velocityY + (targetY - velocityY) * progress;
        }

        // During the ramp, displacement is the average endpoint velocity times ramp time.
        float cruiseTime = seconds - rampTime;
        float x = x() + (velocityX + nextVelocityX) * 0.5f * rampTime + nextVelocityX * cruiseTime;
        float y = y() + (velocityY + nextVelocityY) * 0.5f * rampTime + nextVelocityY * cruiseTime;
        float clampedX = Math.clamp(x, 0f, columns - 1f);
        float clampedY = Math.clamp(y, 0f, rows - 1f);
        moveTo(clampedX, clampedY, movementObserver == null && teleports.isEmpty() ? null : onMovement);
        velocityBeforeEdgeX = x() == clampedX ? nextVelocityX : 0f;
        velocityBeforeEdgeY = y() == clampedY ? nextVelocityY : 0f;
        velocityX = stopAtEdge(velocityBeforeEdgeX, x(), columns - 1f);
        velocityY = stopAtEdge(velocityBeforeEdgeY, y(), rows - 1f);
        strengthPotionSeconds = Math.max(0f, strengthPotionSeconds - seconds);
        speedPotionSeconds = Math.max(0f, speedPotionSeconds - seconds);
    }

    /** Clears outward velocity at a world edge while preserving inward and tangential motion. */
    private static float stopAtEdge(float velocity, float position, float maxPosition) {
        if ((position == 0f && velocity < 0f) || (position == maxPosition && velocity > 0f)) {
            return 0f;
        }
        return velocity;
    }
}
