package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_DECELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.mob.Player;
import org.junit.jupiter.api.Test;

class GameSessionTest {
    @Test
    void aRunningSessionUsesTheAdjustedPlayerSpeed() {
        var tuning = new GameTuning();
        var tuned = new GameSession(100, 100, tuning);
        var baseline = new GameSession(100, 100);
        tuned.movePlayer(1, 0, 0.25f);
        baseline.movePlayer(1, 0, 0.25f);
        assertEquals(baseline.player().x(), tuned.player().x());

        tuning.adjust(PLAYER_SPEED, 1);
        tuned.movePlayer(1, 0, 1f);
        baseline.movePlayer(1, 0, 1f);

        assertTrue(tuned.player().x() > baseline.player().x());
    }

    @Test
    void spawnsPlayerMobAtMapCenter() {
        var session = new GameSession(31, 21);

        assertInstanceOf(Player.class, session.player());
        assertSame(session.player(), session.mobs().getFirst());
        assertEquals(15f, session.player().x());
        assertEquals(10f, session.player().y());
    }

    @Test
    void appliesBufferedMovementForOneUpdateAfterRelease() {
        var tapped = new GameSession(30, 20);
        var reference = new GameSession(30, 20);
        float step = 1f / 60f;

        tapped.update(1, 0, step / 2f);
        assertEquals(reference.player().x(), tapped.player().x());

        tapped.update(0, 0, step * 1.5f);
        reference.update(1, 0, step);
        reference.update(0, 0, step);

        assertTrue(tapped.player().x() > 15f);
        assertEquals(reference.player().x(), tapped.player().x());
    }

    @Test
    void capsSimulationCatchUpAfterAStall() {
        var stalled = new GameSession(100, 100);
        var reference = new GameSession(100, 100);

        stalled.update(1, 0, 2f);
        reference.update(1, 0, 0.25f);
        assertTrue(stalled.player().x() > 50f);
        assertEquals(reference.player().x(), stalled.player().x());
    }

    @Test
    void diagonalAndCardinalMovementCoverTheSameDistance() {
        var cardinalSession = new GameSession(30, 20);
        var diagonalSession = new GameSession(30, 20);
        float startX = cardinalSession.player().x();
        float startY = cardinalSession.player().y();

        cardinalSession.movePlayer(1, 0, 0.5f);
        diagonalSession.movePlayer(1, 1, 0.5f);

        assertTrue(cardinalSession.player().x() > startX);
        assertEquals(startY, cardinalSession.player().y());
        assertEquals(
                cardinalSession.player().x() - startX,
                Math.hypot(
                        diagonalSession.player().x() - startX,
                        diagonalSession.player().y() - startY),
                0.00001);
    }

    @Test
    void acceleratesToTopSpeedAndCoastsToAStop() {
        var tuning = new GameTuning();
        var session = new GameSession(30, 20, tuning);
        float speed = tuning.get(PLAYER_SPEED);
        float halfRamp = speed / tuning.get(PLAYER_ACCELERATION) / 2f;
        float startX = session.player().x();

        session.movePlayer(1, 0, halfRamp);
        float midpointX = session.player().x();
        session.movePlayer(1, 0, halfRamp);
        float fullSpeedX = session.player().x();
        assertTrue(midpointX > startX);
        assertTrue(fullSpeedX - midpointX > midpointX - startX);

        session.movePlayer(1, 0, halfRamp);
        float releaseX = session.player().x();
        assertEquals(speed * halfRamp, releaseX - fullSpeedX, 0.00001f);

        float stopTime = speed / tuning.get(PLAYER_DECELERATION);
        session.movePlayer(0, 0, stopTime);
        float stoppedX = session.player().x();
        assertTrue(stoppedX > releaseX);
        assertTrue(stoppedX - releaseX < speed * stopTime);
        session.movePlayer(0, 0, 1f);
        assertEquals(stoppedX, session.player().x());
    }

    @Test
    void retainsMomentumWhenReversingDirection() {
        var tuning = new GameTuning();
        var session = new GameSession(30, 20, tuning);
        float rampTime = (float) tuning.get(PLAYER_SPEED) / tuning.get(PLAYER_ACCELERATION);

        session.movePlayer(1, 0, rampTime);
        float reversalX = session.player().x();
        session.movePlayer(-1, 0, rampTime);
        assertTrue(session.player().x() > reversalX);
        session.movePlayer(-1, 0, rampTime);
        assertEquals(reversalX, session.player().x(), 0.00001f);
    }

    @Test
    void clampsMovementToTheMapEdges() {
        var session = new GameSession(4, 3);
        var fromRest = new GameSession(30, 20);
        float restX = fromRest.player().x();
        float restY = fromRest.player().y();

        session.movePlayer(-1, 1, 1f);
        assertEquals(0f, session.player().x());
        assertEquals(2f, session.player().y());

        session.movePlayer(1, -1, 0.1f);
        fromRest.movePlayer(1, -1, 0.1f);
        assertEquals(fromRest.player().x() - restX, session.player().x(), 0.00001f);
        assertEquals(fromRest.player().y() - restY, session.player().y() - 2f, 0.00001f);

        session.movePlayer(1, -1, 1f);
        assertEquals(3f, session.player().x());
        assertEquals(0f, session.player().y());
    }
}
