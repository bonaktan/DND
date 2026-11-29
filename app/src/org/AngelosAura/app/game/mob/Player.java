package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_DECELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;

import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;

public final class Player extends Mob {
    private float velocityX;
    private float velocityY;

    public Player(float x, float y) {
        super(x, y);
    }

    public void move(int dx, int dy, float seconds, int columns, int rows, GameTuning tuning) {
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
        moveTo(clampedX, clampedY);
        velocityX = stopAtEdge(nextVelocityX, clampedX, columns - 1f);
        velocityY = stopAtEdge(nextVelocityY, clampedY, rows - 1f);
    }

    private static float stopAtEdge(float velocity, float position, float maxPosition) {
        if ((position == 0f && velocity < 0f) || (position == maxPosition && velocity > 0f)) {
            return 0f;
        }
        return velocity;
    }
}
