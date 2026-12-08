package org.AngelosAura.app.game.mob;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_DECELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.AngelosAura.app.GameTuning;
import org.junit.jupiter.api.Test;

/** Verifies acceleration, deceleration, direction normalization, and motion at map bounds. */
class PlayerTest {
    /** Checks that diagonal normalization keeps travel distance equal to cardinal movement. */
    @Test
    void diagonalAndCardinalMovementCoverTheSameDistance() {
        var cardinal = new Player(15, 10, 30, 20, new GameTuning());
        var diagonal = new Player(15, 10, 30, 20, new GameTuning());
        float startX = cardinal.x();
        float startY = cardinal.y();

        step(cardinal, 1, 0, 0.5f);
        step(diagonal, 1, 1, 0.5f);

        assertTrue(cardinal.x() > startX);
        assertEquals(startY, cardinal.y());
        assertEquals(
                cardinal.x() - startX,
                Math.hypot(diagonal.x() - startX, diagonal.y() - startY),
                0.00001);
    }

    /** Checks the velocity ramp, full-speed travel, and coasting after release. */
    @Test
    void acceleratesToTopSpeedAndCoastsToAStop() {
        var tuning = new GameTuning();
        var player = new Player(15, 10, 30, 20, tuning);
        float speed = tuning.get(PLAYER_SPEED);
        float halfRamp = speed / tuning.get(PLAYER_ACCELERATION) / 2f;
        float startX = player.x();

        step(player, 1, 0, halfRamp);
        float midpointX = player.x();
        step(player, 1, 0, halfRamp);
        float fullSpeedX = player.x();
        assertTrue(midpointX > startX);
        assertTrue(fullSpeedX - midpointX > midpointX - startX);

        step(player, 1, 0, halfRamp);
        float releaseX = player.x();
        assertEquals(speed * halfRamp, releaseX - fullSpeedX, 0.00001f);

        float stopTime = speed / tuning.get(PLAYER_DECELERATION);
        step(player, 0, 0, stopTime);
        float stoppedX = player.x();
        assertTrue(stoppedX > releaseX);
        assertTrue(stoppedX - releaseX < speed * stopTime);
        step(player, 0, 0, 1f);
        assertEquals(stoppedX, player.x());
    }

    /** Verifies that changing input direction reverses velocity through the acceleration ramp. */
    @Test
    void retainsMomentumWhenReversingDirection() {
        var tuning = new GameTuning();
        var player = new Player(15, 10, 30, 20, tuning);
        float rampTime = (float) tuning.get(PLAYER_SPEED) / tuning.get(PLAYER_ACCELERATION);

        step(player, 1, 0, rampTime);
        float reversalX = player.x();
        step(player, -1, 0, rampTime);
        assertTrue(player.x() > reversalX);
        step(player, -1, 0, rampTime);
        assertEquals(reversalX, player.x(), 0.00001f);
    }

    /** Checks that motion stops at a map limit and can resume inward from rest. */
    @Test
    void clampsMovementToTheMapEdges() {
        var player = new Player(2, 1, 4, 3, new GameTuning());
        var fromRest = new Player(15, 10, 30, 20, new GameTuning());
        float restX = fromRest.x();
        float restY = fromRest.y();

        step(player, -1, 1, 1f);
        assertEquals(0f, player.x());
        assertEquals(2f, player.y());

        step(player, 1, -1, 0.1f);
        step(fromRest, 1, -1, 0.1f);
        assertEquals(fromRest.x() - restX, player.x(), 0.00001f);
        assertEquals(fromRest.y() - restY, player.y() - 2f, 0.00001f);

        step(player, 1, -1, 1f);
        assertEquals(3f, player.x());
        assertEquals(0f, player.y());
    }

    /** Sets directional input and advances the player by one test step. */
    private static void step(Player player, int dx, int dy, float seconds) {
        player.setMovementInput(dx, dy);
        player.simulateStep(seconds);
    }
}
