package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.mob.Chicken;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Verifies map startup, inventory, combat, timing, and serial or parallel mob updates. */
class GameSessionTest {
    /** Checks the player's initial item and configured mob spawn. */
    @Test
    void initializesConfiguredInventoryAndMobs() {
        var assets = combatAssets();
        var session = new GameSession(100, 100, new GameTuning(), assets);

        assertEquals(assets.startingItem(), session.inventory().selectedItem().id());
        assertEquals(assets.items().get(assets.startingItem()).droppable(), session.inventory().selectedItem().droppable());
        assertEquals(3, session.mobs().size());
        assertEquals("guard-sword", session.inventory().itemAt(2).id());
        assertInstanceOf(Skeleton.class, session.mobs().getLast());
        if (assets.spawnCat()) {
            assertInstanceOf(Chicken.class, session.mobs().get(1));
        }
    }

    /** Checks circular sword reach and that recorded impacts outlive defeated mobs until the effect expires. */
    @Test
    void swordHitsAllSkeletonsInReachRegardlessOfFacing() {
        var assets = combatAssets();
        var session = new GameSession(100, 100, new GameTuning(), assets);
        var skeleton = session.mobs().getLast();
        var spawn = assets.skeletonSpawn().tile();
        session.arriveAt(new MapTeleport.Tile(spawn.x() - 1, spawn.y()));
        var oppositeSide = new Skeleton(spawn.x() - 2, spawn.y());
        var outOfReach = new Skeleton(spawn.x() - 4, spawn.y());
        session.addIndependentMob(oppositeSide);
        session.addIndependentMob(outOfReach);

        session.update(1, 0, true, 0.01f, null);
        assertNull(session.swordSwing());
        assertEquals(skeleton.maxHealth(), skeleton.health());
        assertTrue(session.damageImpacts().isEmpty());
        float impactX = skeleton.x();
        float impactY = skeleton.y();
        session.inventory().selectItem(2);
        session.update(-1, 0, true, 0.01f, null);
        assertNotNull(session.swordSwing());
        assertTrue(skeleton.health() < skeleton.maxHealth());
        assertTrue(oppositeSide.health() < oppositeSide.maxHealth());
        assertEquals(outOfReach.maxHealth(), outOfReach.health());
        assertEquals(Set.of(skeleton, oppositeSide), session.damageImpacts().keySet());
        var impact = session.damageImpacts().get(skeleton);
        assertEquals(impactX, impact.x());
        assertEquals(impactY, impact.y());
        assertEquals(0f, session.damageImpactAge(impact));
        int afterFirstHit = skeleton.health();
        session.update(0, 0, true, 0.01f, null);
        assertEquals(afterFirstHit, skeleton.health());
        for (int i = 0; i < 4 && skeleton.health() > 0; i++) {
            session.update(0, 0, 0.25f);
            session.update(0, 0, true, 0.25f, null);
        }

        assertEquals(0, skeleton.health());
        assertEquals(List.of(outOfReach), session.mobs().stream().filter(Skeleton.class::isInstance).toList());
        assertTrue(session.player().health() > 0);
        assertTrue(session.damageImpacts().containsKey(skeleton));
        session.update(0, 0, 0.25f);
        session.update(0, 0, 0.25f);
        assertFalse(session.damageImpacts().containsKey(skeleton));
    }

    /** Checks player damage effects, state carryover, and health restoration on defeat. */
    @Test
    void skeletonDealsDamageAndDefeatRestoresThePlayerAtTheMapEntry() {
        var assets = combatAssets();
        var session = new GameSession(100, 100, new GameTuning(), assets);
        var player = session.player();
        var skeleton = session.mobs().getLast();
        var spawn = assets.skeletonSpawn().tile();
        var entry = new MapTeleport.Tile(spawn.x() - 5, spawn.y());
        session.arriveAt(entry);
        for (int i = 0; i < 12 && player.x() < spawn.x() - 2; i++) {
            session.update(1, 0, 0.1f);
        }
        for (int i = 0; i < 16 && player.health() == player.maxHealth(); i++) {
            session.update(0, 0, 0.25f);
        }
        assertTrue(player.health() < player.maxHealth());
        var firstImpact = session.damageImpacts().get(player);
        assertNotNull(firstImpact);
        assertEquals(0f, session.damageImpactAge(firstImpact));

        var otherMap = new GameSession(100, 100);
        otherMap.carryPlayerStateFrom(session);
        assertEquals(player.health(), otherMap.player().health());
        assertTrue(otherMap.damageImpacts().isEmpty());
        assertEquals(Player.Animation.IDLE_RIGHT, assertInstanceOf(Player.class, otherMap.player()).animation());

        for (int i = 0; i < 40 && player.health() < player.maxHealth(); i++) {
            session.update(0, 0, 0.25f);
        }
        assertEquals(player.maxHealth(), player.health());
        assertEquals(entry.x(), player.x());
        assertEquals(entry.y(), player.y());
        var lethalImpact = session.damageImpacts().get(player);
        assertNotNull(lethalImpact);
        assertTrue(lethalImpact.time() > firstImpact.time());
        assertTrue(lethalImpact.x() > player.x());
        assertEquals(spawn.x(), skeleton.x());
        assertEquals(skeleton.maxHealth(), skeleton.health());
    }

    /** Checks that non-hostile mobs can report independent impacts during a parallel simulation step. */
    @Test
    void recordsDamageFromAnyMobDuringParallelUpdates() {
        var session = new GameSession(20, 20);
        class DamagedMob extends Mob {
            /** Places a test actor at the given tile. */
            DamagedMob(float x) {
                super(x, 3);
            }

            /** Takes damage during the actor's own simulation step. */
            @Override
            protected void onSimulationStep(float seconds) {
                takeDamage(1);
            }
        }
        var first = new DamagedMob(4);
        var second = new DamagedMob(5);
        session.addIndependentMob(first);
        session.addIndependentMob(second);
        try (var workers = new ForkJoinPool(2)) {
            session.update(0, 0, 0.01f, workers);
        }
        var impacts = session.damageImpacts();
        assertEquals(Set.of(first, second), impacts.keySet());
        assertEquals(first.x(), impacts.get(first).x());
        assertEquals(second.x(), impacts.get(second).x());
    }

    /** Verifies that the starting necklace honors the drop permission loaded from its definition. */
    @Test
    void startingNecklaceUsesConfiguredDroppableFlag() {
        var path = Path.of("unused");
        var assets =
                new GameAssets(path, path, path, false, 1, Map.of("necklace", new GameAssets.ItemArtwork(path, path, true)), "necklace", Map.of());
        var session = new GameSession(31, 21, new GameTuning(), assets);

        session.dropSelectedItem();

        assertNull(session.inventory().selectedItem());
        assertEquals("necklace", session.droppedItems().getFirst().item().id());
    }

    /** Checks that dropping records the player position and clears the selected slot. */
    @Test
    void dropsTheSelectedItemAtThePlayerAndClearsTheSlot() {
        var session = new GameSession(31, 21);
        var item = new Item("sample", true);
        session.inventory().addItem(item);

        session.dropSelectedItem();
        session.dropSelectedItem();

        assertNull(session.inventory().selectedItem());
        assertEquals(List.of(new GameSession.DroppedItem(item, session.player().x(), session.player().y())), session.droppedItems());
    }

    /** Checks that a drop attempt leaves an undroppable item in its slot. */
    @Test
    void keepsAnUndroppableItemInInventory() {
        var session = new GameSession(31, 21);
        var item = new Item("sample", false);
        session.inventory().addItem(item);

        session.dropSelectedItem();

        assertSame(item, session.inventory().selectedItem());
        assertTrue(session.droppedItems().isEmpty());
    }

    /** Checks that a fast return recovers a whole stack exactly once after stepping away. */
    @Test
    void recoversStackOnlyAfterLeavingAndReturning() {
        var tuning = new GameTuning();
        tuning.setAuthoredValues(Map.of(GameTuning.Setting.PLAYER_SPEED, 20, GameTuning.Setting.PLAYER_ACCELERATION, 100));
        var session = new GameSession(31, 21, tuning);
        var inventory = session.inventory();
        var stack = new Item("sample", true);
        inventory.addItem(stack);
        inventory.addItem(stack);
        session.dropSelectedItem();
        session.update(0, 0, 0.1f);
        session.update(1, 0, 0.2f);
        assertNull(inventory.selectedItem());
        session.update(-1, 0, 0.25f);
        session.update(-1, 0, 0.25f);
        assertSame(stack, inventory.selectedItem());
        assertEquals(2, stack.qty);
        assertTrue(session.droppedItems().isEmpty());
    }

    /** Leaves the original drop available if a returning player has no free slot. */
    @Test
    void fullInventoryLeavesStackOnGround() {
        var tuning = new GameTuning(Map.of(GameTuning.Setting.PLAYER_SPEED, 8, GameTuning.Setting.PLAYER_ACCELERATION, 80));
        var session = new GameSession(31, 21, tuning);
        var inventory = session.inventory();
        var stack = new Item("sample", true);
        inventory.addItem(stack);
        session.dropSelectedItem();
        for (int i = 0; i < inventory.slotCount(); i++) inventory.addItem(new Item("filler", false));
        session.arriveAt(new MapTeleport.Tile(14, 10));
        session.update(1, 0, 0.25f);
        assertTrue(session.player().x() > 15);
        assertSame(stack, session.droppedItems().getFirst().item());
    }

    /**
     * Checks that a tool purchase needs a free slot and that selecting it makes it the held tool.
     *
     * <p>Time: O(n) average and worst case for n inventory slots.<br>
     * Space: O(n) average and worst case for the filled inventory.
     */
    @Test
    void purchasesToolOnlyWhenInventoryHasRoom() {
        var session = new GameSession(31, 21);
        var inventory = session.inventory();
        for (int index = 0; index < inventory.slotCount(); index++) {
            assertTrue(inventory.addItem(new Item("filler", true)));
        }
        var offer = Economy.Offer.CALCULATOR;
        session.collectExperienceOrbs(offer.price);
        assertFalse(session.buyUpgrade(offer));
        assertEquals(offer.price, session.availableXp());
        assertFalse(session.economy().owns(offer));

        inventory.selectItem(2);
        session.dropSelectedItem();
        inventory.selectItem(1);
        assertTrue(session.buyUpgrade(offer));
        assertEquals(0, session.availableXp());
        assertFalse(session.isHoldingTool(offer));
        inventory.selectItem(2);
        assertTrue(session.isHoldingTool(offer));
        assertFalse(inventory.selectedItem().droppable());
    }

    /**
     * Checks that a Health Potion stacks, is kept at full health, and heals up to the current maximum.
     *
     * <p>Time: O(n) average and worst case for n inventory slots.<br>
     * Space: O(n) average and worst case for the filled inventory.
     */
    @Test
    void stocksAndDrinksHealthPotions() {
        var session = new GameSession(31, 21);
        var inventory = session.inventory();
        var health = Economy.Offer.HEALTH_POTION;
        var speed = Economy.Offer.SPEED_POTION;
        session.collectExperienceOrbs(2 * health.price + speed.price);
        assertTrue(session.buyUpgrade(health));
        for (int slot = 2; slot <= inventory.slotCount(); slot++) inventory.addItem(new Item("filler", true));
        assertTrue(session.buyUpgrade(health));
        assertFalse(session.buyUpgrade(speed));
        assertEquals(speed.price, session.availableXp());
        assertEquals(2, inventory.selectedItem().quantity());
        assertFalse(session.drinkSelectedPotion());
        assertEquals(2, inventory.selectedItem().quantity());

        var player = session.player();
        int maxHealth = player.maxHealth();
        player.takeDamage(50);
        assertTrue(session.drinkSelectedPotion());
        assertEquals(maxHealth - 10, player.health());
        assertEquals(1, inventory.selectedItem().quantity());
        assertTrue(session.drinkSelectedPotion());
        assertEquals(maxHealth, player.health());
        assertNull(inventory.selectedItem());
    }

    /** Checks movement, damage, refresh, transfer, and expiry in constant time and space for a fixed simulation. */
    @Test
    void timedPotionsRefreshAndExpireAfterAMapChange() {
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 8, GameTuning.Setting.PLAYER_ACCELERATION, 80));
        var session = new GameSession(100, 100, tuning);
        var normal = new GameSession(100, 100, tuning);
        var strength = Economy.Offer.STRENGTH_POTION;
        var speed = Economy.Offer.SPEED_POTION;
        int xp = 2 * strength.price + speed.price;
        session.collectExperienceOrbs(xp);
        normal.collectExperienceOrbs(xp);
        assertTrue(session.buyUpgrade(strength));
        assertTrue(session.buyUpgrade(strength));
        assertTrue(session.buyUpgrade(speed));
        assertTrue(session.drinkSelectedPotion());
        session.inventory().selectItem(2);
        assertTrue(session.drinkSelectedPotion());

        session.update(1, 0, 0.25f);
        normal.update(1, 0, 0.25f);
        assertTrue(session.player().x() > normal.player().x());
        assertEquals(normal.player().swordDamage() + 15, session.player().swordDamage());

        session.inventory().selectItem(1);
        assertTrue(session.drinkSelectedPotion());
        var next = new GameSession(100, 100, tuning);
        next.carryPlayerStateFrom(session);
        assertEquals(Player.POTION_DURATION, next.player().strengthPotionSeconds());
        assertEquals(Player.POTION_DURATION - 0.25f, next.player().speedPotionSeconds());
        for (int step = 0; step < Player.POTION_DURATION / 0.25f; step++) next.update(0, 0, 0.25f);
        assertEquals(0f, next.player().speedPotionSeconds());
        assertEquals(normal.player().swordDamage(), next.player().swordDamage());
    }

    /** Checks that two separately created inventories track selection independently. */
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

    /** Verifies that movement uses a live speed change without recreating the session. */
    @Test
    void aRunningSessionUsesTheAdjustedPlayerSpeed() {
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 8));
        var tuned = new GameSession(100, 100, tuning);
        var baseline = new GameSession(100, 100, new GameTuning(Map.of(PLAYER_SPEED, 8)));
        tuned.update(1, 0, 0.25f);
        baseline.update(1, 0, 0.25f);
        assertEquals(baseline.player().x(), tuned.player().x());

        tuning.adjust(PLAYER_SPEED, 1);
        tuned.update(1, 0, 0.25f);
        baseline.update(1, 0, 0.25f);

        assertTrue(tuned.player().x() > baseline.player().x());
    }

    /** Checks that spending XP preserves lifetime bonuses through map changes and save restoration. */
    @Test
    void spendsOnlyAvailableXpAndCarriesThePlayersBonuses() {
        var session = new GameSession(30, 30);
        var player = session.player();
        int baseHealth = player.maxHealth();
        int baseDamage = player.swordDamage();
        session.collectExperienceOrbs(10);
        assertTrue(player.maxHealth() > baseHealth);
        assertTrue(player.swordDamage() > baseDamage);
        assertTrue(session.buyUpgrade(Economy.Offer.STRENGTH));
        assertTrue(session.buyUpgrade(Economy.Offer.SPEED));
        assertFalse(session.buyUpgrade(Economy.Offer.STRENGTH));
        assertEquals(0, session.availableXp());
        assertEquals(10, session.savePlayer("test").earnedXp());
        assertEquals(player.maxHealth(), player.health());

        var next = new GameSession(30, 30);
        next.carryPlayerStateFrom(session);
        assertEquals(session.economy(), next.economy());
        assertEquals(player.maxHealth(), next.player().maxHealth());
        assertEquals(player.health(), next.player().health());
        var restored = new GameSession(30, 30);
        restored.restorePlayer(next.savePlayer("test"));
        assertEquals(player.swordDamage(), restored.player().swordDamage());
        assertEquals(0, restored.availableXp());

        var baseline = new GameSession(30, 30);
        for (int i = 0; i < 4; i++) {
            baseline.update(1, 0, 0.2f);
            restored.update(1, 0, 0.2f);
        }
        assertTrue(restored.player().x() > baseline.player().x());
        restored.collectExperienceOrbs(40);
        assertTrue(restored.buyUpgrade(Economy.Offer.ROUTE_GUIDE));
        assertFalse(restored.buyUpgrade(Economy.Offer.ROUTE_GUIDE));
        assertEquals(40 - Economy.Offer.ROUTE_GUIDE.price, restored.availableXp());
    }

    /** Checks that a new session places the player at the map center. */
    @Test
    void spawnsPlayerMobAtMapCenter() {
        var session = new GameSession(31, 21);

        assertInstanceOf(Player.class, session.player());
        assertSame(session.player(), session.mobs().getFirst());
        assertEquals(15f, session.player().x());
        assertEquals(10f, session.player().y());
    }

    /** Checks that a chicken uses the current speed and continues moving when it reaches a waypoint with time remaining. */
    @Test
    void chickenUsesLiveSpeedAndSpendsRemainingFrameTimeAfterTurning() {
        var tuning = new GameTuning(Map.of(CAT_SPEED, 4));
        var session = new GameSession(2, 1, tuning);
        var chicken = Chicken.spawnNearPlayer(1, 0, 2, 1, tuning, 2);
        session.addMob(chicken);
        float step = 1f / 60f;
        assertEquals(0f, chicken.x());
        assertEquals(0f, chicken.y());

        session.update(0, 0, step);
        assertEquals(tuning.get(CAT_SPEED) * step, chicken.x(), 0.00001f);
        assertFalse(chicken.facingLeft());

        tuning.adjust(CAT_SPEED, 1);
        float fasterStep = tuning.get(CAT_SPEED) * step;
        float before = chicken.x();
        session.update(0, 0, step);
        assertEquals(Math.min(1f, before + fasterStep), chicken.x(), 0.00001f);

        float turnTime = (1f - chicken.x()) / tuning.get(CAT_SPEED);
        session.update(0, 0, turnTime + step);
        assertEquals(1f - fasterStep, chicken.x(), 0.00001f);
        assertTrue(chicken.facingLeft());
        assertEquals(0f, chicken.y());
    }

    /** Verifies that a chicken stays put on a one-tile map. */
    @Test
    void chickenCanStayOnASingleTileMap() {
        var tuning = new GameTuning();
        var session = new GameSession(1, 1, tuning);
        var chicken = Chicken.spawnNearPlayer(0, 0, 1, 1, tuning);
        session.addMob(chicken);

        session.update(0, 0, 0.25f);

        assertEquals(0f, chicken.x());
        assertEquals(0f, chicken.y());
    }

    /** Checks that a newly appended mob starts updating on the following step. */
    @Test
    void aMobAddedDuringSimulationStartsOnTheNextStep() {
        var session = new GameSession(30, 20);
        var mobs = session.mobs();
        var spawned =
                new Mob(2f, 3f) {
                    /** Moves one tile when the newly registered probe first receives an update. */
                    @Override
                    protected void onSimulationStep(float seconds) {
                        moveTo(x() + 1f, y());
                    }
                };
        session.addMob(
                new Mob(0f, 0f) {
                    /** Registers the additional probe during this mob's first update. */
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
        }
    }

    /** Verifies that a small session stays on the calling thread even when workers are available. */
    @Test
    void smallIndependentSessionUpdatesOnTheCallingThread() {
        var session = new GameSession(30, 20);
        Thread caller = Thread.currentThread();
        session.addIndependentMob(
                new Mob(0f, 0f) {
                    /** Checks the execution thread before recording progress via position. */
                    @Override
                    protected void onSimulationStep(float seconds) {
                        assertSame(caller, Thread.currentThread());
                        moveTo(1f, y());
                    }
                });

        try (var workers = new ForkJoinPool(2)) {
            session.update(0, 0, 1f / 60f, workers);
            assertEquals(1f, session.mobs().getLast().x());
        }
    }

    /** Verifies that eligible updates run on both workers and finish before the caller resumes. */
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

    /** Creates a probe that records its worker in a concurrent hash set and synchronizes with the other worker through a countdown latch. */
    private static Mob workerProbe(CountDownLatch entered, Set<Thread> threads) {
        return new Mob(0f, 0f) {
            /** Records the current worker, waits at the latch, then moves so the caller can verify completion. */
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

    /** Checks that movement input from a zero-duration step survives until the next valid step. */
    @Test
    void keepsMovementInputUntilTimeCanAdvance() {
        var tapped = new GameSession(30, 20);
        var reference = new GameSession(30, 20);
        float step = 1f / 60f;

        tapped.update(1, 0, 0f);
        assertEquals(reference.player().x(), tapped.player().x());

        tapped.update(0, 0, step);
        tapped.update(0, 0, step);
        reference.update(1, 0, step);
        reference.update(0, 0, step);

        assertTrue(tapped.player().x() > 15f);
        assertEquals(reference.player().x(), tapped.player().x());
    }

    /** Compares split frames with one equivalent elapsed interval during acceleration. */
    @Test
    void playerMovesTheSameDistanceAcrossDifferentFrameDurations() {
        var tuning = new GameTuning();
        var session = new GameSession(30, 20, tuning);
        var reference = new GameSession(30, 20, tuning);
        var player = session.player();
        float startX = player.x();
        float shortFrame = 0.005f;
        float longFrame = 0.2f;

        session.update(1, 0, shortFrame);
        assertTrue(player.x() > startX);
        session.update(1, 0, longFrame);
        reference.update(1, 0, shortFrame + longFrame);

        assertEquals(reference.player().x(), player.x(), 0.00001f);
        assertEquals(reference.player().y(), player.y());
    }

    /** Verifies one update per positive-duration frame and checks that time beyond the stall cap is discarded. */
    @Test
    void advancesOncePerFrameAndDiscardsTimeBeyondTheStallCap() {
        var session = new GameSession(100, 100);
        var durations = new ArrayList<Float>();
        session.addMob(
                new Mob(0f, 0f) {
                    /** Appends the step duration to the list used to verify the simulation schedule. */
                    @Override
                    protected void onSimulationStep(float seconds) {
                        durations.add(seconds);
                    }
                });

        session.update(0, 0, 0.12f);
        session.update(0, 0, 2f);
        session.update(0, 0, 5f);
        session.update(0, 0, 0.005f);

        assertEquals(4, durations.size());
        assertEquals(0.12f, durations.getFirst());
        assertEquals(0.005f, durations.getLast());
        float cappedDuration = durations.get(1);
        assertTrue(cappedDuration > 0f && cappedDuration < 2f);
        assertEquals(cappedDuration, durations.get(2));
    }

    /** Supplies a map with a starting item, sword, chicken patrol, and skeleton for session tests. */
    private static GameAssets combatAssets() {
        var unused = Path.of("unused");
        var map =
                new GameAssets.MapDefinition(
                        unused,
                        true,
                        1,
                        Map.of(),
                        List.of(),
                        new GameAssets.SkeletonSpawn(new MapTeleport.Tile(20, 20), unused),
                        List.of(List.of(new Mob.Waypoint(5, 5), new Mob.Waypoint(6, 5))),
                        null);
        var artwork = new GameAssets.ItemArtwork(unused, unused, true);
        return new GameAssets(
                "arena",
                Map.of("arena", map),
                unused,
                unused,
                Map.of("sample", artwork, "guard-sword", artwork),
                "sample",
                Map.of(),
                Mob.Stats.DEFAULT,
                Mob.Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of(),
                Map.of());
    }
}
