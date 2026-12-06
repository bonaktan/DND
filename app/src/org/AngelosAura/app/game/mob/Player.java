package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_DECELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;

import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.Mob;

public final class Player extends Mob {
    private final int columns;
    private final int rows;
    private final GameTuning tuning;
    private final Movement teleportCheck;
    private MapTeleport enteredTeleport;
    private int inputX;
    private int inputY;
    private int pendingMoveX;
    private int pendingMoveY;
    private float velocityX;
    private float velocityY;

    public Player(float x, float y, int columns, int rows, GameTuning tuning) {
        this(x, y, columns, rows, tuning, Stats.DEFAULT);
    }

    public Player(float x, float y, int columns, int rows, GameTuning tuning, Stats stats) {
        this(x, y, columns, rows, tuning, stats, List.of());
    }

    public Player(
            float x,
            float y,
            int columns,
            int rows,
            GameTuning tuning,
            Stats stats,
            List<MapTeleport> teleports) {
        super(x, y, stats);
        this.columns = columns;
        this.rows = rows;
        this.tuning = tuning;
        teleportCheck =
                teleports.isEmpty()
                        ? null
                        : (startX, startY, endX, endY) -> {
                            if (enteredTeleport != null) {
                                return;
                            }
                            double earliest = Double.POSITIVE_INFINITY;
                            for (var teleport : teleports) {
                                double entry = teleport.entryTime(startX, startY, endX, endY);
                                if (entry < earliest) {
                                    earliest = entry;
                                    enteredTeleport = teleport;
                                }
                            }
                        };
    }

    public MapTeleport takeTeleport() {
        var teleport = enteredTeleport;
        enteredTeleport = null;
        return teleport;
    }

    public void resetMovement() {
        inputX = 0;
        inputY = 0;
        pendingMoveX = 0;
        pendingMoveY = 0;
        velocityX = 0f;
        velocityY = 0f;
        enteredTeleport = null;
    }

    public void setMovementInput(int dx, int dy) {
        inputX = dx;
        inputY = dy;
        // Keep a movement input that begins and ends between simulation updates.
        if (dx != 0 || dy != 0) {
            pendingMoveX = dx;
            pendingMoveY = dy;
        }
    }

    @Override
    protected void onSimulationStep(float seconds) {
        boolean hasPendingMove = pendingMoveX != 0 || pendingMoveY != 0;
        int dx = hasPendingMove ? pendingMoveX : inputX;
        int dy = hasPendingMove ? pendingMoveY : inputY;
        pendingMoveX = 0;
        pendingMoveY = 0;

        float inputLength = (float) Math.hypot(dx, dy);
        float speedPerInput = tuning.get(PLAYER_SPEED) / Math.max(1f, inputLength);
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

        float cruiseTime = seconds - rampTime;
        float x = x() + (velocityX + nextVelocityX) * 0.5f * rampTime + nextVelocityX * cruiseTime;
        float y = y() + (velocityY + nextVelocityY) * 0.5f * rampTime + nextVelocityY * cruiseTime;
        float clampedX = Math.clamp(x, 0f, columns - 1f);
        float clampedY = Math.clamp(y, 0f, rows - 1f);
        moveTo(clampedX, clampedY, teleportCheck);
        velocityX = x() == clampedX ? stopAtEdge(nextVelocityX, x(), columns - 1f) : 0f;
        velocityY = y() == clampedY ? stopAtEdge(nextVelocityY, y(), rows - 1f) : 0f;
    }

    private static float stopAtEdge(float velocity, float position, float maxPosition) {
        if ((position == 0f && velocity < 0f) || (position == maxPosition && velocity > 0f)) {
            return 0f;
        }
        return velocity;
    }
}
