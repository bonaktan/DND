package org.AngelosAura.app.game;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.MapTeleport.Tile;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.Mob.Waypoint;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.MapDefinition;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Exercises pickups, combat, and timed completion through an in-memory Pacman session. */
final class PacmanRunTest {
    private static final Tile EXIT = new Tile(9, 1);
    private static final List<Tile> CHECKPOINTS = List.of(new Tile(3, 1), new Tile(4, 1), new Tile(5, 1), new Tile(6, 1), new Tile(7, 1));
    private static final List<Tile> HOMES = List.of(new Tile(21, 11), new Tile(22, 11), new Tile(23, 11), new Tile(24, 11));
    private static final MapGeometry GEOMETRY = new MapGeometry(25, 12, TileCollisions.EMPTY);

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
        assertFalse(session.pacman().hasOrb(EXIT.x(), EXIT.y()));

        session.arriveAt(new Tile(0, 1));
        session.update(1, 0, 0.25f);
        assertEquals(1, session.pacman().reachedCheckpoints());
        var map = session.saveMap();
        var player = session.savePlayer("arena");
        assertEquals(0, player.earnedXp());
        assertEquals(initialXp - session.pacman().collectedOrbs(), session.pacman().remainingXp());

        var restored = new GameSession(GEOMETRY, tuning, assets, null, null);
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
        assertNotNull(restored.takeTeleport());
        assertEquals(restored.pacman().remainingXp() + 10, restored.player().xp());
        assertTrue(restored.pacman().completed());

        var finished = new GameSession(GEOMETRY, tuning, assets, null, null);
        finished.restoreMap(restored.saveMap(), assets);
        finished.restorePlayer(restored.savePlayer("arena"));
        finished.arriveAt(new Tile(8, 1));
        finished.update(1, 0, 0.25f);
        assertNotNull(finished.takeTeleport());
        assertEquals(restored.player().xp(), finished.player().xp());
        assertEquals(restored.pacman().elapsedSeconds(), finished.pacman().elapsedSeconds());
    }

    /** Checks that rovers use melee combat and all four distant center hostiles begin pursuing immediately. */
    @Test
    void roversHurtThePlayerAndFourCenterMobsChase() {
        var session = new GameSession(GEOMETRY, new GameTuning(), assets(), null, null);
        var chasers = session.mobs().stream().filter(Skeleton.class::isInstance).toList();
        assertEquals(HOMES, chasers.stream().map(mob -> new Tile((int) mob.x(), (int) mob.y())).toList());
        var rover = session.mobs().stream().filter(Cat.class::isInstance).findFirst().orElseThrow();
        assertTrue(session.isHostile(rover));
        session.update(0, 0, 0.25f);
        for (int i = 0; i < chasers.size(); i++) {
            assertTrue(chasers.get(i).x() < HOMES.get(i).x());
        }
        session.arriveAt(new Tile(Math.round(rover.x()), Math.round(rover.y())));
        session.update(0, 0, true, 0.01f, null);
        assertTrue(session.player().health() < session.player().maxHealth());
        assertTrue(rover.health() < rover.maxHealth());
    }

    /** Checks diagonal collection, idempotence, and slower scoring without a graphics runtime. */
    @Test
    void wideOrbPickupCatchesDiagonalGrazesAndLeavesDistantKeys() {
        var rules = assets().pacman();
        var run = new PacmanRun(25, 12, TileCollisions.MobCollisions.EMPTY, 0, 1, rules, EXIT);
        run.collectAlong(0, 1, 3, 4, TileCollisions.EMPTY);
        int after = run.remainingXp();
        run.collectAlong(3, 4, 0, 1, TileCollisions.EMPTY);
        assertEquals(after, run.remainingXp());
        assertFalse(run.hasOrb(1, 1));
        assertFalse(run.hasOrb(0, 2));
        assertTrue(run.hasKey(CHECKPOINTS.getFirst()));
        assertEquals(0, run.finish());
        run.collectAlong(3, 1, 7, 1, TileCollisions.EMPTY);
        run.advance(4f);
        assertEquals(5, run.finish());
    }

    /** Builds an asset-free map catalog for the fixed test grid in O(1) time and space. */
    private static GameAssets assets() {
        var art = Path.of("fixture");
        var rules = new PacmanRun.Rules(CHECKPOINTS, HOMES, art, 2);
        var map =
                new MapDefinition(
                        art,
                        true,
                        1,
                        Map.of(),
                        List.of(new MapTeleport(EXIT, "next", new Tile(0, 0))),
                        null,
                        List.of(List.of(new Waypoint(18, 1), new Waypoint(19, 1))),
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
                Map.of("guard-sword", new ItemArtwork(art, art, true)),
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
