package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.MapDefinition;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Exercises pickups, combat, and timed completion through an in-memory Pacman session. */
final class PacmanRunTest {
    private static final Tile EXIT = new Tile(9, 1);
    private static final List<Tile> CHECKPOINTS = List.of(new Tile(3, 1), new Tile(4, 1), new Tile(5, 1), new Tile(6, 1), new Tile(7, 1));
    private static final List<Tile> HOMES = List.of(new Tile(21, 11), new Tile(22, 11), new Tile(23, 11), new Tile(24, 11));
    private static final MapGeometry GEOMETRY = new MapGeometry(25, 12, TileCollisions.EMPTY);

    /** Checks that a leftward push lands on the right edge without changing the respawn or collecting across the maze. */
    @Test
    void pushesOutwardToWarpWithinTheCurrentRun() {
        var session = new GameSession(GEOMETRY, new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 80)), assets(), null, null);
        var spawn = session.savePlayer("arena").respawn();
        session.update(0, 0, 0.25f);
        assertFalse(session.warpedAtEdge());
        assertEquals(spawn.x(), session.player().x());

        session.update(-1, 0, 0.25f);
        assertTrue(session.warpedAtEdge());
        var player = session.player();
        assertEquals(GEOMETRY.columns() - 1f, player.x());
        assertEquals(spawn, session.savePlayer("arena").respawn());
        assertEquals(0.5, session.pacman().elapsedSeconds());
        assertEquals(GroundItem.Pickup.XP, session.pacman().pickupAt(12, 5));
        assertNull(session.pacman().pickupAt((int) player.x(), (int) player.y()));
        assertNull(session.takeTeleport());
        assertEquals(0, session.completionBonus());
    }

    /**
     * Checks that held movement continues at speed after wrapping in either vertical direction.
     *
     * <p>Each direction starts a fresh run so a random landing beside the exit cannot affect the other direction.
     *
     * <p>Time: O(1) average and worst case for the fixed test geometry and number of steps.<br>
     * Space: O(1) average and worst case for the fixed test geometry.
     */
    @Test
    void carriesVerticalVelocityAcrossBothOppositeEdges() {
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 80));
        int top = GEOMETRY.rows() - 1;
        for (int direction : new int[] {-1, 1}) {
            int start = direction > 0 ? top : 0;
            int opposite = top - start;
            var session = new GameSession(GEOMETRY, tuning, assets(new Tile(EXIT.x(), 2)), null, null);
            session.arriveAt(new Tile(12, start));
            session.update(0, direction, 0.25f);
            assertTrue(session.warpedAtEdge());
            assertEquals((float) opposite, session.player().y());
            session.update(0, direction, 0.0625f);
            assertFalse(session.warpedAtEdge());
            assertEquals(opposite + direction * 0.5f, session.player().y());
        }
    }

    /**
     * Checks that a blocked opposite side leaves the player at the source edge.
     *
     * <p>Time: O(h²) average upper bound and worst case to build h wall tiles, plus collision indexing and simulation.<br>
     * Space: O(h) average and worst case for the wall, plus maze simulation state.
     */
    @Test
    void staysAtTheEdgeIfTheOppositeSideHasNoOpening() {
        var terrain = TileCollisions.EMPTY;
        for (int y = 0; y < GEOMETRY.rows(); y++) {
            terrain = terrain.withSolidTile(new Tile(GEOMETRY.columns(), y));
        }
        var geometry = new MapGeometry(GEOMETRY.columns() + 1, GEOMETRY.rows(), terrain);
        var session = new GameSession(geometry, new GameTuning(), assets(), null, null);
        session.update(-1, 0, 0.25f);
        assertFalse(session.warpedAtEdge());
        assertEquals(0f, session.player().x());
    }

    /**
     * Checks that a locked gate excludes disconnected edges and the landing requires a fresh push before another warp.
     *
     * <p>Time: O(w²) average upper bound and worst case to assemble w wall tiles, plus collision indexing and simulation.<br>
     * Space: O(w) average and worst case for the wall, plus maze simulation state.
     */
    @Test
    void excludesEdgesBeyondTheLockedGateAndSuppressesBackToBackWarps() {
        var gate = new Tile(EXIT.x(), 2);
        var terrain = TileCollisions.EMPTY;
        for (int x = 0; x < GEOMETRY.columns(); x++) {
            terrain = terrain.withSolidTile(new Tile(x, 0));
            if (x != gate.x()) terrain = terrain.withSolidTile(new Tile(x, gate.y()));
        }
        var geometry = new MapGeometry(GEOMETRY.columns(), GEOMETRY.rows(), terrain);
        var session = new GameSession(geometry, new GameTuning(Map.of(PLAYER_SPEED, 8, PLAYER_ACCELERATION, 80)), assets(gate), null, null);
        session.update(-1, 0, 0.25f);
        assertTrue(session.warpedAtEdge());
        assertFalse(session.pacman().exitUnlocked());
        assertEquals(geometry.columns() - 1f, session.player().x());
        assertEquals(1f, session.player().y());

        session.update(1, 0, 0.25f);
        assertFalse(session.warpedAtEdge());
        session.update(0, 0, 0.25f);
        session.update(1, 0, 0.25f);
        assertTrue(session.warpedAtEdge());
        assertEquals(0f, session.player().x());
        assertEquals(1f, session.player().y());
    }

    /** Checks exit gating, continuous collection, save restore, and one-time rewards on the normal movement path. */
    @Test
    void collectsAcrossFastMovementAndPaysTheTimeBonusOnce() {
        var assets = assets();
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(GEOMETRY, tuning, assets, null, null);
        int initialXp = session.pacman().remainingXp();
        session.arriveAt(new Tile(8, 1));
        session.update(1, 0, 0.25f);
        assertNull(session.takeTeleport());
        assertEquals(0, session.pacman().reachedCheckpoints());
        assertEquals(8f, session.player().x());
        assertEquals(GroundItem.Pickup.XP, session.pacman().pickupAt(EXIT.x(), EXIT.y()));

        session.arriveAt(new Tile(0, 1));
        session.update(1, 0, 0.25f);
        assertEquals(1, session.pacman().reachedCheckpoints());
        assertEquals(PacmanRun.KEY_ITEM_ID, session.inventory().itemAt(2).id());
        assertEquals(1, session.inventory().itemAt(2).qty);
        assertFalse(session.inventory().itemAt(2).droppable());
        var map = session.saveMap();
        var player = session.savePlayer("arena");
        assertEquals(0, player.earnedXp());
        assertEquals(initialXp - session.pacman().collectedOrbs(), session.pacman().remainingXp());

        var savedInventory = Inventory.fromSave(session.inventory().saveState(), assets);
        var restored = new GameSession(GEOMETRY, tuning, assets, savedInventory, null);
        restored.restoreMap(map, assets);
        restored.restorePlayer(player);
        assertEquals(0.5, restored.pacman().elapsedSeconds());
        assertFalse(restored.pacman().hasKey(new Tile(3, 1)));
        assertEquals(session.pacman().remainingXp(), restored.pacman().remainingXp());
        restored.update(1, 0, 0.25f);
        assertEquals(4, restored.pacman().reachedCheckpoints());
        assertNull(restored.takeTeleport());
        restored.update(1, 0, 0.25f);
        assertEquals(5, restored.pacman().reachedCheckpoints());
        assertEquals(5, restored.inventory().itemAt(2).qty);
        assertNull(restored.takeTeleport());
        restored.update(1, 0, 0.25f);
        assertNotNull(restored.takeTeleport());
        assertEquals(restored.pacman().timeBonus(), restored.completionBonus());
        assertEquals(restored.pacman().remainingXp() + 10, restored.player().xp());
        assertTrue(restored.pacman().completed());
        assertNull(restored.inventory().itemAt(2));

        var finished = new GameSession(GEOMETRY, tuning, assets, null, null);
        finished.restoreMap(restored.saveMap(), assets);
        finished.restorePlayer(restored.savePlayer("arena"));
        finished.arriveAt(new Tile(8, 1));
        finished.update(1, 0, 0.25f);
        assertNotNull(finished.takeTeleport());
        assertEquals(0, finished.completionBonus());
        assertEquals(restored.player().xp(), finished.player().xp());
        assertEquals(restored.pacman().elapsedSeconds(), finished.pacman().elapsedSeconds());
    }

    /** Checks that a lethal attack rerolls carried keys and leaves untouched keys and orb history in place. */
    @Test
    void deathRerollsOnlyCarriedKeysAndKeepsTheOrbPenalty() {
        var assets = assets();
        var session = new GameSession(GEOMETRY, new GameTuning(), assets, null, null);
        var carried = CHECKPOINTS.subList(0, 2);
        var untouched = CHECKPOINTS.subList(2, CHECKPOINTS.size());
        assertTrue(session.inventory().setQuestItemCount(PacmanRun.KEY_ITEM_ID, carried.size()));
        var progress = new PacmanRun.Progress(List.of(new Tile(0, 1)), CHECKPOINTS, carried, 12, false);
        session.restoreMap(new SaveGame.MapState(List.of(), Map.of(), progress), assets);
        assertEquals(2, session.inventory().itemAt(2).qty);

        var player = session.player();
        var rover = session.mobs().get(1);
        player.place(player.movementCollisions(), rover.x(), rover.y());
        player.takeDamage(player.maxHealth() - 1);
        session.update(0, 0, 0.01f);
        assertEquals(player.maxHealth(), player.health());
        var maze = session.pacman();
        assertFalse(maze.exitUnlocked());
        assertEquals(0, maze.reachedCheckpoints());
        assertEquals(untouched, maze.checkpoints().subList(2, CHECKPOINTS.size()));
        assertTrue(carried.stream().noneMatch(maze.checkpoints()::contains));
        assertEquals(5, new HashSet<>(maze.checkpoints()).size());
        assertTrue(maze.checkpoints().stream().allMatch(maze::hasKey));
        assertNull(session.inventory().itemAt(2));
        assertNotEquals(GroundItem.Pickup.XP, maze.pickupAt(0, 1));
        assertTrue(maze.elapsedSeconds() > 12);

        var restored = new GameSession(GEOMETRY, new GameTuning(), assets, null, null);
        restored.restoreMap(session.saveMap(), assets);
        assertEquals(maze.checkpoints(), restored.pacman().checkpoints());
        assertTrue(maze.checkpoints().stream().allMatch(restored.pacman()::hasKey));
    }

    /** Checks that rerolled keys cannot appear past a closed gate and still work on cells with orb history. */
    @Test
    void rerollCanUseTouchedOrbCellsButCannotCrossLockedGate() {
        var checkpoints = List.of(new Tile(2, 0), new Tile(3, 0), new Tile(4, 0), new Tile(5, 0), new Tile(6, 0));
        var gate = new Tile(8, 0);
        var exit = new Tile(10, 0);
        var rules = new PacmanRun.Rules(checkpoints, HOMES, Path.of("fixture"), 2, gate);
        var inventory = new Inventory();
        var run = new PacmanRun(new MapGeometry(11, 1, TileCollisions.EMPTY), TileCollisions.MobCollisions.EMPTY, 0, 0, rules, exit, inventory);
        run.collectAlong(2, 0, 3, 0, TileCollisions.EMPTY);
        run.collectAlong(7, 0, 7, 0, TileCollisions.EMPTY);
        run.resetKeys(List.of(), 0, 0);
        assertEquals(new HashSet<>(List.of(new Tile(1, 0), new Tile(7, 0))), new HashSet<>(run.checkpoints().subList(0, 2)));
        assertEquals(checkpoints.subList(2, 5), run.checkpoints().subList(2, 5));
        assertEquals(1, run.collectedOrbs());
        run.collectAlong(7, 0, 7, 0, TileCollisions.EMPTY);
        assertEquals(1, run.reachedCheckpoints());
        assertEquals(1, run.collectedOrbs());
    }

    /** Checks that a key stays at its spawn when a new stack will not fit. */
    @Test
    void leavesKeysOnTheGroundWhenInventoryIsFull() {
        var inventory = new Inventory();
        for (int i = 0; i < inventory.slotCount(); i++) {
            assertTrue(inventory.addItem(new Item("fixture-item", true)));
        }
        var run = new PacmanRun(GEOMETRY, TileCollisions.MobCollisions.EMPTY, 0, 1, assets().pacman(), EXIT, inventory);
        var first = CHECKPOINTS.getFirst();
        run.collectAlong(first.x(), first.y(), first.x(), first.y(), TileCollisions.EMPTY);
        assertTrue(run.hasKey(first));
        inventory.removeSelectedItem();
        run.collectAlong(first.x(), first.y(), first.x(), first.y(), TileCollisions.EMPTY);
        assertFalse(run.hasKey(first));
        assertEquals(PacmanRun.KEY_ITEM_ID, inventory.selectedItem().id());
    }

    /** Checks contact with a wider orb outside the old combined reach, with key reach unchanged. */
    @Test
    void widerOrbReceivesAContactThatStillMissesAKey() {
        var run = new PacmanRun(GEOMETRY, TileCollisions.MobCollisions.EMPTY, 0, 1, assets().pacman(), EXIT, new Inventory());
        run.collectAlong(2, 1.78f, 3, 1.78f, TileCollisions.EMPTY);
        assertNotEquals(GroundItem.Pickup.XP, run.pickupAt(2, 1));
        assertTrue(run.hasKey(CHECKPOINTS.getFirst()));
        run.collectAlong(8, 1.82f, 8, 1.82f, TileCollisions.EMPTY);
        assertEquals(GroundItem.Pickup.XP, run.pickupAt(8, 1));
    }

    /** Checks that rovers use melee combat and all four distant center hostiles begin pursuing immediately. */
    @Test
    void roversHurtThePlayerAndFourCenterMobsChase() {
        var session = new GameSession(GEOMETRY, new GameTuning(), assets(), null, null);
        var chasers = session.mobs().subList(2, session.mobs().size());
        assertEquals(HOMES, chasers.stream().map(mob -> new Tile((int) mob.x(), (int) mob.y())).toList());
        var rover = session.mobs().get(1);
        assertTrue(rover instanceof Skeleton);
        session.update(0, 0, 0.25f);
        for (int i = 0; i < chasers.size(); i++) {
            assertTrue(chasers.get(i).x() < HOMES.get(i).x());
        }
        session.arriveAt(new Tile(Math.round(rover.x()), Math.round(rover.y())));
        session.update(0, 0, true, 0.01f, null);
        assertTrue(session.player().health() < session.player().maxHealth());
        assertTrue(rover.health() < rover.maxHealth());
    }

    /** Checks that saved defeated chasers return after the delay, while defeated rovers stay out. */
    @Test
    void defeatedChasersRespawnAtTheirOriginalHome() {
        var assets = assets();
        var session = new GameSession(GEOMETRY, new GameTuning(), assets, null, null);
        var chaser = session.mobs().get(2);
        var rover = session.mobs().get(1);
        var home = HOMES.getFirst();
        session.restoreMap(new SaveGame.MapState(List.of(), Map.of(home, 0, new Tile(18, 1), 0)), assets);
        for (int frame = 0; frame < 19; frame++) {
            session.update(0, 0, 0.25f);
        }
        assertFalse(session.mobs().contains(chaser));
        session.update(0, 0, 0.25f);
        assertTrue(session.mobs().contains(chaser));
        assertFalse(session.mobs().contains(rover));
        assertEquals(home.x(), chaser.x());
        assertEquals(home.y(), chaser.y());
        assertEquals(chaser.maxHealth(), chaser.health());
    }

    /** Checks that two chasers lead a moving player and rovers resume their route after escape. */
    @Test
    void leadsMovingPlayerAndResumesInterruptedRoverPatrol() {
        var session = new GameSession(GEOMETRY, new GameTuning(Map.of(PLAYER_SPEED, 4, PLAYER_ACCELERATION, 80)), assets(), null, null);
        var chasers = session.mobs().subList(2, session.mobs().size());
        session.update(0, 1, 0.25f);
        assertTrue(chasers.get(1).y() > chasers.get(0).y());
        assertTrue(chasers.get(3).y() > chasers.get(2).y());

        var rover = session.mobs().get(1);
        session.arriveAt(new Tile(16, 1));
        float patrolX = rover.x();
        session.update(0, 0, 0.25f);
        assertTrue(rover.x() < patrolX);
        float pursuitX = rover.x();
        session.arriveAt(new Tile(0, 1));
        session.update(0, 0, 0.25f);
        assertTrue(rover.x() > pursuitX);
    }

    /** Verifies that a running Pacman session patrols the Prim tree even when the authored order differs. */
    @Test
    void roverStartsWithTheCheapestTreeEdgeFromHome() {
        var home = new Waypoint(18, 1);
        var farther = new Waypoint(22, 1);
        var nearer = new Waypoint(17, 1);
        var session = new GameSession(GEOMETRY, new GameTuning(), assets(null, List.of(home, farther, nearer)), null, null);
        var rover = session.mobs().get(1);
        assertEquals(home.x(), rover.x());

        session.update(0, 0, 0.25f);

        assertTrue(rover.x() < home.x());
        assertEquals(nearer, rover.plannedRoute().getLast());
    }

    /** Tests that a distinct gate tile blocks the entrance and opens when restored keys are complete. */
    @Test
    void gatesTheEntranceInsteadOfTheExitTile() {
        var assets = assets(new Tile(9, 2));
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var session = new GameSession(GEOMETRY, tuning, assets, null, null);
        session.arriveAt(new Tile(9, 3));
        session.update(0, -1, 0.25f);
        assertEquals(3f, session.player().y());
        assertNull(session.takeTeleport());

        var keys = new PacmanRun.Progress(List.of(), CHECKPOINTS, CHECKPOINTS, 0, false);
        assertTrue(session.inventory().setQuestItemCount(PacmanRun.KEY_ITEM_ID, CHECKPOINTS.size()));
        session.restoreMap(new SaveGame.MapState(List.of(), Map.of(), keys), assets);
        session.arriveAt(new Tile(9, 3));
        session.update(0, -1, 0.25f);
        assertNotNull(session.takeTeleport());
    }

    /** Checks that the ambusher enters direct pursuit, keeps it at midrange, and resumes leading after escape. */
    @Test
    void ambusherUsesHysteresisAroundDirectPursuit() {
        var session = new GameSession(GEOMETRY, new GameTuning(Map.of(PLAYER_SPEED, 4, PLAYER_ACCELERATION, 80)), assets(), null, null);
        var ambusher = session.mobs().get(3);
        ambusher.place(ambusher.movementCollisions(), 10f, 8f);
        session.arriveAt(new Tile(8, 8));
        session.update(1, 0, 0.1f);
        assertTrue(ambusher.x() < 10f);

        ambusher.place(ambusher.movementCollisions(), 10f, 8f);
        session.arriveAt(new Tile(10, 5));
        session.update(1, 0, 0.1f);
        assertTrue(ambusher.x() < 10.06f);

        ambusher.place(ambusher.movementCollisions(), 10f, 8f);
        session.arriveAt(new Tile(10, 3));
        session.update(1, 0, 0.1f);
        assertTrue(ambusher.x() > 10.08f);
    }

    /** Checks diagonal collection, idempotence, and slower scoring without a graphics runtime. */
    @Test
    void wideOrbPickupCatchesDiagonalGrazesAndLeavesDistantKeys() {
        var rules = assets().pacman();
        var run = new PacmanRun(GEOMETRY, TileCollisions.MobCollisions.EMPTY, 0, 1, rules, EXIT, new Inventory());
        run.collectAlong(0, 1, 3, 4, TileCollisions.EMPTY);
        int after = run.remainingXp();
        run.collectAlong(3, 4, 0, 1, TileCollisions.EMPTY);
        assertEquals(after, run.remainingXp());
        assertNotEquals(GroundItem.Pickup.XP, run.pickupAt(1, 1));
        assertNotEquals(GroundItem.Pickup.XP, run.pickupAt(0, 2));
        assertTrue(run.hasKey(CHECKPOINTS.getFirst()));
        assertEquals(0, run.finish());
        run.collectAlong(3, 1, 7, 1, TileCollisions.EMPTY);
        run.advance(4f);
        assertEquals(5, run.finish());
    }

    /** Verifies that the guide favors a longer visited route and then leads through the unlocked gate. */
    @Test
    void guidePrefersPreservingXpAndUpdatesWhenKeysAreCollected() {
        var keys = List.of(new Tile(5, 1), new Tile(8, 1), new Tile(8, 2), new Tile(8, 3), new Tile(8, 4));
        var exit = new Tile(9, 4);
        var rules = new PacmanRun.Rules(keys, HOMES, Path.of("fixture"), 2);
        var run = new PacmanRun(GEOMETRY, TileCollisions.MobCollisions.EMPTY, 0, 1, rules, exit, new Inventory());
        var safeRoute = List.of(new Tile(0, 1), new Tile(0, 2), new Tile(1, 2), new Tile(2, 2), new Tile(3, 2), new Tile(4, 2), new Tile(5, 2));
        run.restore(new PacmanRun.Progress(safeRoute, keys, List.of(), 0, false));

        var locked = run.terrain().forMob(List.of());
        var route = run.guideRoute(locked, 0f, 1f);
        assertEquals(safeRoute, route.subList(0, route.size() - 1));
        assertEquals(keys.getFirst(), route.getLast());
        run.restore(new PacmanRun.Progress(safeRoute, keys, keys, 0, false));

        var unlocked = run.terrain().forMob(List.of());
        assertEquals(exit, run.guideRoute(unlocked, 8f, 4f).getLast());
        assertTrue(run.finish() > 0);
        assertEquals(List.of(), run.guideRoute(unlocked, 8f, 4f));
    }

    /** Checks that a longer route with a less negative XP return wins across several edge passes. */
    @Test
    void guideMaximizesSignedXpReturnAcrossMultiplePasses() {
        var keys = List.of(new Tile(2, 0), new Tile(13, 0), new Tile(14, 0), new Tile(15, 0), new Tile(16, 0));
        var exit = new Tile(17, 0);
        var rules = new PacmanRun.Rules(keys, HOMES, Path.of("fixture"), 2);
        var open = TileCollisions.MobCollisions.EMPTY;
        var run = new PacmanRun(new MapGeometry(18, 1, TileCollisions.EMPTY), open, 8, 0, rules, exit, new Inventory());
        var visited = List.of(new Tile(8, 0), new Tile(7, 0), new Tile(6, 0), new Tile(5, 0), new Tile(4, 0), new Tile(9, 0), new Tile(10, 0));
        run.restore(new PacmanRun.Progress(visited, keys, List.of(), 0, false));
        int xpBefore = run.remainingXp();

        var route = run.guideRoute(run.terrain().forMob(List.of()), 8f, 0f);

        // The closer key costs two orbs. The farther key costs one and is upstream in the edge scan order.
        assertEquals(List.of(new Tile(8, 0), new Tile(7, 0), new Tile(6, 0), new Tile(5, 0), new Tile(4, 0), new Tile(3, 0), keys.getFirst()), route);
        assertEquals(1, route.stream().filter(tile -> run.pickupAt(tile.x(), tile.y()) == GroundItem.Pickup.XP).count());
        assertEquals(xpBefore, run.remainingXp());
    }

    /** Verifies that a nearer key can take priority over a route that preserves more XP. */
    @Test
    void guideChoosesTheClosestSafeKeyWithinFourTiles() {
        var keys = List.of(new Tile(4, 0), new Tile(11, 0), new Tile(12, 0), new Tile(13, 0), new Tile(14, 0));
        var exit = new Tile(15, 0);
        var rules = new PacmanRun.Rules(keys, HOMES, Path.of("fixture"), 2);
        var open = TileCollisions.MobCollisions.EMPTY;
        var run = new PacmanRun(new MapGeometry(16, 1, TileCollisions.EMPTY), open, 8, 0, rules, exit, new Inventory());
        var visited = List.of(new Tile(8, 0), new Tile(7, 0), new Tile(6, 0), new Tile(5, 0));
        run.restore(new PacmanRun.Progress(visited, keys, List.of(), 0, false));
        var footprint = run.terrain().forMob(List.of());

        assertEquals(List.of(new Tile(8, 0), new Tile(9, 0), new Tile(10, 0), keys.get(1)), run.guideRoute(footprint, 8, 0));
        // A mob on the shorter route leaves the four-step alternative with better safety.
        assertEquals(keys.getFirst(), run.guideRoute(footprint, 8, 0, List.of(new Skeleton(10, 0))).getLast());
    }

    /** Checks that a key across a wall is ranked by its walkable route around the wall. */
    @Test
    void guideUsesWalkingDistanceForKeysAcrossWalls() {
        var terrain = TileCollisions.EMPTY;
        for (int x = 0; x < 6; x++) {
            terrain = terrain.withSolidTile(new Tile(x, 1));
        }
        var keys = List.of(new Tile(3, 2), new Tile(0, 0), new Tile(9, 2), new Tile(10, 2), new Tile(11, 2));
        var exit = new Tile(12, 2);
        var rules = new PacmanRun.Rules(keys, HOMES, Path.of("fixture"), 2);
        var run = new PacmanRun(new MapGeometry(13, 3, terrain), terrain.forMob(List.of()), 3, 0, rules, exit, new Inventory());
        var visited =
                List.of(
                        new Tile(3, 0),
                        new Tile(4, 0),
                        new Tile(5, 0),
                        new Tile(6, 0),
                        new Tile(6, 1),
                        new Tile(6, 2),
                        new Tile(5, 2),
                        new Tile(4, 2));
        run.restore(new PacmanRun.Progress(visited, keys, List.of(), 0, false));

        var route = run.guideRoute(run.terrain().forMob(List.of()), 3, 0);
        assertEquals(List.of(new Tile(3, 0), new Tile(2, 0), new Tile(1, 0), keys.get(1)), route);
    }

    /** Checks that a live enemy changes the guide even when the detour costs more XP. */
    @Test
    void liveMobsChangeTheGuideAndDefeatedMobsStopAffectingIt() {
        var assets = assets();
        var session = new GameSession(GEOMETRY, new GameTuning(), assets, null, null);
        var inventory = session.inventory();
        int guideSlot = 1;
        while (inventory.itemAt(guideSlot) != null) guideSlot++;
        session.collectExperienceOrbs(Economy.Offer.ROUTE_GUIDE.price);
        assertTrue(session.buyUpgrade(Economy.Offer.ROUTE_GUIDE));
        assertTrue(session.pacmanGuideRoute().isEmpty());
        inventory.selectItem(guideSlot);
        var visited = List.of(new Tile(0, 1), new Tile(1, 1), new Tile(2, 1));
        var progress = new PacmanRun.Progress(visited, CHECKPOINTS, List.of(), 0, false);
        session.restoreMap(new SaveGame.MapState(List.of(), Map.of(), progress), assets);
        var shortest = session.pacmanGuideRoute();
        assertEquals(List.of(new Tile(0, 1), new Tile(1, 1), new Tile(2, 1), CHECKPOINTS.getFirst()), shortest);

        var rover = session.mobs().get(1);
        rover.place(rover.movementCollisions(), 1.5f, 1f);
        var detour = session.pacmanGuideRoute();
        assertTrue(detour.size() > shortest.size());
        assertTrue(session.pacman().hasKey(detour.getLast()));
        assertTrue(detour.stream().anyMatch(tile -> session.pacman().pickupAt(tile.x(), tile.y()) == GroundItem.Pickup.XP));
        for (int index = 1; index < detour.size(); index++) {
            var from = detour.get(index - 1);
            var to = detour.get(index);
            assertFalse(GroundItem.touches(rover.x(), rover.y(), Skeleton.REACH, from.x(), from.y(), to.x(), to.y(), session.pacman().terrain()));
        }

        rover.place(rover.movementCollisions(), 1.5f, 7f);
        assertEquals(shortest, session.pacmanGuideRoute());
        rover.place(rover.movementCollisions(), 1.5f, 1f);
        assertEquals(detour, session.pacmanGuideRoute());
        rover.takeDamage(rover.health());
        assertEquals(shortest, session.pacmanGuideRoute());
        inventory.selectItem(1);
        assertTrue(session.pacmanGuideRoute().isEmpty());
    }

    /** Checks that the guide still returns a route through an unavoidable hostile corridor. */
    @Test
    void guideCanCrossThreatenedEdgesWhenNoClearRouteExists() {
        var keys = List.of(new Tile(3, 0), new Tile(4, 0), new Tile(5, 0), new Tile(6, 0), new Tile(7, 0));
        var exit = new Tile(9, 0);
        var rules = new PacmanRun.Rules(keys, HOMES, Path.of("fixture"), 2);
        var open = TileCollisions.MobCollisions.EMPTY;
        var run = new PacmanRun(new MapGeometry(10, 1, TileCollisions.EMPTY), open, 0, 0, rules, exit, new Inventory());
        var locked = run.terrain().forMob(List.of());

        assertEquals(
                List.of(new Tile(0, 0), new Tile(1, 0), new Tile(2, 0), keys.getFirst()),
                run.guideRoute(locked, 0f, 0f, List.of(new Skeleton(1.5f, 0f))));
    }

    /** Builds an asset-free map catalog for the fixed test grid. */
    private static GameAssets assets() {
        return assets(null);
    }

    /** Creates the test catalog with an optional distinct gate tile. */
    private static GameAssets assets(Tile gate) {
        return assets(gate, List.of(new Waypoint(18, 1), new Waypoint(19, 1)));
    }

    /** Creates a test catalog with an explicit rover checkpoint group and optional gate. */
    private static GameAssets assets(Tile gate, List<Waypoint> patrol) {
        var art = Path.of("fixture");
        var rules = new PacmanRun.Rules(CHECKPOINTS, HOMES, art, 2, gate);
        var map =
                new MapDefinition(
                        art,
                        true,
                        1,
                        Map.of(),
                        List.of(new MapTeleport(EXIT, "next", new Tile(0, 0))),
                        null,
                        List.of(patrol),
                        new PlayerSpawn(0, 1),
                        null,
                        null,
                        null,
                        true,
                        rules);
        return new GameAssets(
                "arena",
                Map.of("arena", map),
                art,
                art,
                Map.of("guard-sword", new ItemArtwork(art, art, true), PacmanRun.KEY_ITEM_ID, new ItemArtwork(art, art, false)),
                "guard-sword",
                Map.of(),
                Stats.DEFAULT,
                Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of(),
                Map.of());
    }
}
