package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;
import org.junit.jupiter.api.Test;

class GameSessionTest {
    @Test
    void dropsTheSelectedItemAtThePlayerAndClearsTheSlot() {
        var session = new GameSession(31, 21);
        var item = new Item("sample");
        session.inventory().addItem(item);

        session.dropSelectedItem();
        session.dropSelectedItem();

        assertNull(session.inventory().selectedItem());
        assertEquals(
                List.of(
                        new GameSession.DroppedItem(
                                item, session.player().x(), session.player().y())),
                session.droppedItems());
    }

    @Test
    void addsAnItemToTheFirstEmptySlot() {
        var inventory = new GameSession(31, 21).inventory();
        var item = new Item("sample");

        assertTrue(inventory.addItem(item));
        assertSame(item, inventory.itemAt(1));
        assertNull(inventory.itemAt(2));
    }

    @Test
    void eachSessionTracksItsOwnSelectedInventorySlot() {
        var session = new GameSession(31, 21);
        var otherSession = new GameSession(31, 21);

        assertEquals(1, session.inventory().selectedSlot());
        session.inventory().selectItem(2);

        assertEquals(2, session.inventory().selectedSlot());
        assertNull(session.inventory().selectedItem());
        assertEquals(1, otherSession.inventory().selectedSlot());
    }

    @Test
    void aRunningSessionUsesTheAdjustedPlayerSpeed() {
        var tuning = new GameTuning();
        var tuned = new GameSession(100, 100, tuning);
        var baseline = new GameSession(100, 100);
        tuned.update(1, 0, 0.25f);
        baseline.update(1, 0, 0.25f);
        assertEquals(baseline.player().x(), tuned.player().x());

        tuning.adjust(PLAYER_SPEED, 1);
        tuned.update(1, 0, 0.25f);
        baseline.update(1, 0, 0.25f);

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
    void catUsesLiveSpeedAndTurnsAfterReachingTheNextTile() {
        var tuning = new GameTuning();
        var session = new GameSession(2, 1, tuning);
        var cat = Cat.spawnNearPlayer(1, 0, 2, 1, tuning);
        session.addMob(cat);
        float step = 1f / 60f;
        assertEquals(0f, cat.x());
        assertEquals(0f, cat.y());

        session.update(0, 0, step);
        assertEquals(tuning.get(CAT_SPEED) * step, cat.x(), 0.00001f);

        tuning.adjust(CAT_SPEED, 1);
        float fasterStep = tuning.get(CAT_SPEED) * step;
        float before = cat.x();
        session.update(0, 0, step);
        assertEquals(Math.min(1f, before + fasterStep), cat.x(), 0.00001f);

        int maxTicks = (int) Math.ceil(1f / fasterStep) + 1;
        for (int tick = 0; tick < maxTicks && cat.x() < 1f; tick++) {
            session.update(0, 0, step);
        }
        assertEquals(1f, cat.x());

        session.update(0, 0, step);
        assertEquals(1f - fasterStep, cat.x(), 0.00001f);
        assertEquals(0f, cat.y());
    }

    @Test
    void catCanStayOnASingleTileMap() {
        var tuning = new GameTuning();
        var session = new GameSession(1, 1, tuning);
        var cat = Cat.spawnNearPlayer(0, 0, 1, 1, tuning);
        session.addMob(cat);

        session.update(0, 0, 0.25f);

        assertEquals(0f, cat.x());
        assertEquals(0f, cat.y());
    }

    @Test
    void aMobAddedDuringSimulationStartsOnTheNextStep() {
        var session = new GameSession(30, 20);
        var mobs = session.mobs();
        var spawned =
                new Mob(2f, 3f) {
                    @Override
                    protected void onSimulationStep(float seconds) {
                        moveTo(x() + 1f, y());
                    }
                };
        session.addMob(
                new Mob(0f, 0f) {
                    @Override
                    protected void onSimulationStep(float seconds) {
                        if (x() == 0f) {
                            session.addMob(spawned);
                            moveTo(1f, y());
                        }
                    }
                });

        float step = 1f / 60f;
        try (var workers = new ForkJoinPool(2)) {
            session.update(0, 0, step, workers);
            assertSame(spawned, mobs.getLast());
            assertEquals(2f, spawned.x());

            session.update(0, 0, step, workers);
            assertEquals(3f, spawned.x());
            assertEquals(2.5f, spawned.interpolatedX(0.5f));
        }
    }

    @Test
    void completesIndependentMobUpdatesOnBothWorkersBeforeReturning() {
        var session = new GameSession(30, 20);
        var entered = new CountDownLatch(2);
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        var first = workerProbe(entered, threads);
        var second = workerProbe(entered, threads);
        session.addIndependentMob(first);
        session.addIndependentMob(second);

        try (var workers = new ForkJoinPool(2)) {
            session.update(0, 0, 1f / 60f, workers);
            assertEquals(2, threads.size());
            assertTrue(threads.stream().noneMatch(Thread.currentThread()::equals));
            assertEquals(1f, first.x());
            assertEquals(1f, second.x());
        }
    }

    private static Mob workerProbe(CountDownLatch entered, Set<Thread> threads) {
        return new Mob(0f, 0f) {
            @Override
            protected void onSimulationStep(float seconds) {
                threads.add(Thread.currentThread());
                entered.countDown();
                try {
                    assertTrue(entered.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(exception);
                }
                moveTo(1f, y());
            }
        };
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
    void interpolatesPlayerMotionAcrossFramesWithZeroAndMultipleSimulationSteps() {
        var tuning = new GameTuning();
        var session = new GameSession(30, 20, tuning);
        var player = session.player();
        float step = 1f / 60f;
        float speed = tuning.get(PLAYER_SPEED);
        float shortFrame = step * 0.9f;
        float longFrame = step * 1.1f;
        float startY = player.y();
        assertEquals(player.x(), player.interpolatedX(session.interpolationFraction()));
        assertEquals(startY, player.interpolatedY(session.interpolationFraction()));

        int warmupSteps = (int) Math.ceil(speed / tuning.get(PLAYER_ACCELERATION) / step) + 2;
        for (int tick = 0; tick < warmupSteps; tick++) {
            session.update(1, 0, step);
        }

        float simulationX = player.x();
        float renderedX = player.interpolatedX(session.interpolationFraction());
        session.update(1, 0, shortFrame);
        assertEquals(simulationX, player.x());
        float afterShortFrame = player.interpolatedX(session.interpolationFraction());
        assertEquals(speed * shortFrame, afterShortFrame - renderedX, 0.00001f);

        session.update(1, 0, longFrame);
        assertEquals(2f * speed * step, player.x() - simulationX, 0.00001f);
        assertEquals(
                speed * longFrame,
                player.interpolatedX(session.interpolationFraction()) - afterShortFrame,
                0.00001f);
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
}
