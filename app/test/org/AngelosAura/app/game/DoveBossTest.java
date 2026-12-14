package org.AngelosAura.app.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.BossSpawn;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.MapDefinition;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.mob.DoveBoss;
import org.AngelosAura.app.game.mob.Skeleton;
import org.junit.jupiter.api.Test;

/** Exercises Dove's encounter independently of production artwork and room layout. */
final class DoveBossTest {
    private static final Path ARTWORK = Path.of("unused");
    private static final Tile DOVE = new Tile(4, 7);
    private static final Tile FIRST_SUMMON = new Tile(2, 8);
    private static final Tile SECOND_SUMMON = new Tile(7, 8);
    private static final Tile COVER = new Tile(4, 5);
    private static final float STEP = 0.25f;

    /**
     * Checks the opening events at three and five seconds, including saves on either side of the wave.
     *
     * <p>Time and space: O(1) average and worst case for the fixed fixture, plus simulation and collision queries.
     */
    @Test
    void openingSpawnsAtThreeSecondsAndFirstVolleyAtFive() {
        var session = room(TileCollisions.EMPTY);
        advance(session, 11);
        assertTrue(summonHomes(session).isEmpty());
        assertTrue(session.boss().projectiles().isEmpty());

        var beforeWave = room(TileCollisions.EMPTY);
        beforeWave.restoreMap(session.saveMap(), assets());
        advance(beforeWave, 1);
        assertEquals(List.of(FIRST_SUMMON, SECOND_SUMMON), summonHomes(beforeWave));
        assertTrue(beforeWave.boss().projectiles().isEmpty());

        var afterWave = room(TileCollisions.EMPTY);
        afterWave.restoreMap(beforeWave.saveMap(), assets());
        advance(afterWave, 7);
        assertEquals(List.of(FIRST_SUMMON, SECOND_SUMMON), summonHomes(afterWave));
        assertTrue(afterWave.boss().projectiles().isEmpty());
        advance(afterWave, 1);
        assertEquals(5, afterWave.boss().projectiles().size());
    }

    /** Verifies that Dove waits between casts and follows two fans with a radial ring. */
    @Test
    void firesOverlappingFansAndRings() {
        var session = solo(TileCollisions.EMPTY);
        int health = session.player().health();
        advance(session, 1);
        assertEquals(5, session.boss().projectiles().size());
        assertEquals(health, session.player().health());
        advance(session, 2);
        assertEquals(5, session.boss().projectiles().size());
        advance(session, 1);
        assertEquals(10, session.boss().projectiles().size());
        advance(session, 3);
        assertEquals(10, session.boss().projectiles().stream().filter(DoveBoss.Projectile::ring).count());
        assertTrue(session.player().health() < health);
    }

    /** Verifies close-range damage and the use of terrain as cover. */
    @Test
    void usesMeleeUpCloseAndRespectsCover() {
        var melee = solo(TileCollisions.EMPTY);
        melee.arriveAt(new Tile(4, 6));
        int health = melee.player().health();
        advance(melee, 1);
        assertTrue(melee.player().health() < health);
        assertTrue(melee.boss().projectiles().isEmpty());

        var covered = solo(TileCollisions.EMPTY.withSolidTile(COVER));
        advance(covered, 20);
        assertEquals(health, covered.player().health());
        assertFalse(covered.boss().projectiles().isEmpty());
        assertTrue(covered.boss().projectiles().stream().noneMatch(shot -> Math.abs(shot.x() - 4.5f) < 0.01f && shot.y() < 6f));
    }

    /**
     * Verifies that only the last skeleton's death starts the five-second wave respawn delay.
     *
     * <p>Time: O(n) average and worst case for n simulated steps, plus movement and collision queries.<br>
     * Space: O(1) average and worst case for the fixed fixture.
     */
    @Test
    void skeletonWaveRespawnsAfterTheLastKillAndPreservesTheDelayOnLoad() {
        var terrain = TileCollisions.EMPTY;
        var session = room(terrain);
        var first = new SaveGame.SummonState(FIRST_SUMMON, 1);
        var second = new SaveGame.SummonState(SECOND_SUMMON, 1);
        session.restoreMap(
                new SaveGame.MapState(
                        List.of(), Map.of(), null, null, new SaveGame.BossState(session.boss().maxHealth(), 0d, 5d, List.of(first, second))),
                assets());
        session.arriveAt(FIRST_SUMMON);
        session.update(0, 0, true, STEP, null);
        assertEquals(List.of(SECOND_SUMMON), summonHomes(session));
        advance(session, 24);
        assertEquals(List.of(SECOND_SUMMON), summonHomes(session));
        assertEquals(5d, session.saveMap().boss().waveRespawnRemaining());

        var last = session.mobs().stream().filter(Skeleton.class::isInstance).findFirst().orElseThrow();
        session.arriveAt(new Tile(Math.round(last.x()), Math.round(last.y())));
        session.update(0, 0, true, STEP, null);
        assertTrue(summonHomes(session).isEmpty());
        advance(session, 19);
        assertTrue(summonHomes(session).isEmpty());

        var reloaded = room(terrain);
        reloaded.restoreMap(session.saveMap(), assets());
        assertTrue(summonHomes(reloaded).isEmpty());
        assertEquals(0.25d, reloaded.saveMap().boss().waveRespawnRemaining());
        advance(reloaded, 1);
        assertEquals(List.of(FIRST_SUMMON, SECOND_SUMMON), summonHomes(reloaded));
    }

    /** Verifies that a sword kill ends the fight and that restoring victory does not respawn Dove. */
    @Test
    void swordVictoryDismissesSummonsAndPersists() {
        var session = room(TileCollisions.EMPTY);
        session.restoreMap(
                new SaveGame.MapState(
                        List.of(), Map.of(), null, null, new SaveGame.BossState(1, 0d, 5d, List.of(new SaveGame.SummonState(FIRST_SUMMON, 60)))),
                assets());
        session.arriveAt(new Tile(4, 6));
        session.inventory().selectItem(1);
        session.update(0, 0, true, STEP, null);
        assertEquals(0, session.boss().health());
        assertEquals(List.of(session.player()), session.mobs());
        assertTrue(session.boss().projectiles().isEmpty());

        var reloaded = room(TileCollisions.EMPTY);
        reloaded.restoreMap(session.saveMap(), assets());
        advance(reloaded, 124);
        assertEquals(0, reloaded.boss().health());
        assertEquals(List.of(reloaded.player()), reloaded.mobs());
    }

    /** Verifies a lethal boss strike returns the player to the entry and resets the encounter. */
    @Test
    void playerDefeatRestartsTheEncounter() {
        var session = room(TileCollisions.EMPTY);
        session.restoreMap(
                new SaveGame.MapState(
                        List.of(), Map.of(), null, null, new SaveGame.BossState(100, 0d, 5d, List.of(new SaveGame.SummonState(SECOND_SUMMON, 60)))),
                assets());
        session.restorePlayer(new SaveGame.PlayerState("boss-test", new PlayerSpawn(4, 6), new PlayerSpawn(4, 3), 1));
        advance(session, 1);
        assertEquals(session.player().maxHealth(), session.player().health());
        assertEquals(new PlayerSpawn(4, 3), new PlayerSpawn(session.player().x(), session.player().y()));
        assertEquals(session.boss().maxHealth(), session.boss().health());
        assertEquals(5d, session.saveMap().boss().waveRespawnRemaining());
        assertTrue(summonHomes(session).isEmpty());
        assertTrue(session.takeDefeatNotice());
        assertFalse(session.takeDefeatNotice());
        assertEquals("guard-sword", session.inventory().selectedItem().id());
        advance(session, 11);
        assertTrue(summonHomes(session).isEmpty());
        advance(session, 1);
        assertEquals(List.of(FIRST_SUMMON, SECOND_SUMMON), summonHomes(session));
        assertTrue(session.boss().projectiles().isEmpty());
    }

    /** Verifies that necklace defense halves melee damage, expires, and recharges on schedule. */
    @Test
    void necklaceReducesDamageForFifteenSecondsAndRechargesInSixty() {
        var session = solo(TileCollisions.EMPTY);
        session.arriveAt(new Tile(4, 6));
        carryAndSelectNecklace(session);
        assertTrue(session.activateSelectedNecklace());
        assertEquals(15f, session.necklaceDefenseSeconds());
        assertEquals(60f, session.necklaceCooldownSeconds());
        session.inventory().selectItem(1);
        int health = session.player().health();

        advance(session, 1);
        assertEquals(10, health - session.player().health());
        advance(session, 58);
        assertEquals(0.25f, session.necklaceDefenseSeconds());
        assertFalse(session.takeDefeatNotice());

        int protectedHealth = session.player().health();
        advance(session, 9);
        assertEquals(0f, session.necklaceDefenseSeconds());
        assertTrue(protectedHealth - session.player().health() >= 20);
        session.inventory().selectItem(2);
        assertFalse(session.activateSelectedNecklace());
        advance(session, 171);
        assertEquals(0.25f, session.necklaceCooldownSeconds());
        assertFalse(session.activateSelectedNecklace());
        advance(session, 1);
        assertTrue(session.activateSelectedNecklace());
        assertEquals(1, session.inventory().selectedItem().qty);
    }

    /** Verifies that carrying the necklace strengthens a sword swing and that the active effect is boss-only. */
    @Test
    void necklaceAddsPassiveSwordDamageAndCannotActivateOutsideCombat() {
        var outside = new GameSession(10, 10);
        outside.inventory().addItem(new Item("necklace", false));
        assertFalse(outside.activateSelectedNecklace());

        var session = solo(TileCollisions.EMPTY);
        session.arriveAt(new Tile(4, 6));
        carryAndSelectNecklace(session);
        session.inventory().selectItem(1);
        assertFalse(session.activateSelectedNecklace());
        int health = session.boss().health();
        session.update(0, 0, true, STEP, null);
        assertEquals(650, session.boss().maxHealth());
        assertEquals(15, health - session.boss().health());

        session.inventory().selectItem(2);
        assertTrue(session.activateSelectedNecklace());
        var saved = session.savePlayer("boss-test");
        var reloaded = solo(TileCollisions.EMPTY);
        carryAndSelectNecklace(reloaded);
        reloaded.restorePlayer(saved);
        assertEquals(15f, reloaded.necklaceDefenseSeconds());
        assertFalse(reloaded.activateSelectedNecklace());
        outside.carryPlayerStateFrom(reloaded);
        assertEquals(0f, outside.necklaceDefenseSeconds());
        assertEquals(60f, outside.necklaceCooldownSeconds());
    }

    /** Adds a necklace in the second slot of the test inventory and selects it. */
    private static void carryAndSelectNecklace(GameSession session) {
        assertTrue(session.inventory().addItem(new Item("necklace", false)));
        session.inventory().selectItem(2);
    }

    /** Advances the supplied room in fixed steps in O(n) time for n steps, plus simulation work, and O(1) auxiliary space. */
    private static void advance(GameSession session, int steps) {
        for (int i = 0; i < steps; i++) session.update(0, 0, STEP);
    }

    /** Builds an arena with test-owned collision and configuration. */
    private static GameSession room(TileCollisions terrain) {
        return new GameSession(10, 10, new GameTuning(), assets(), terrain);
    }

    /** Restores a fight in which the opening summons have been defeated. */
    private static GameSession solo(TileCollisions terrain) {
        var session = room(terrain);
        var boss = session.saveMap().boss();
        session.restoreMap(
                new SaveGame.MapState(
                        List.of(), Map.of(), null, null, new SaveGame.BossState(boss.health(), 0d, boss.waveRespawnRemaining(), List.of())),
                assets());
        return session;
    }

    /** Extracts summon homes in O(n) average and worst-case time and space for n saved encounters. */
    private static List<Tile> summonHomes(GameSession session) {
        return session.saveMap().boss().summons().stream().map(SaveGame.SummonState::home).toList();
    }

    /** Builds fixed test assets in O(1) average and worst-case time and space. */
    private static GameAssets assets() {
        var boss = new BossSpawn(DOVE, ARTWORK, ARTWORK, ARTWORK, ARTWORK, null, List.of(FIRST_SUMMON, SECOND_SUMMON));
        var map =
                new MapDefinition(
                        ARTWORK, false, 1, Map.of(), List.of(), null, List.of(), new PlayerSpawn(4, 3), null, null, null, true, null, null, boss);
        return new GameAssets(
                "boss-test",
                Map.of("boss-test", map),
                ARTWORK,
                ARTWORK,
                Map.of("guard-sword", new ItemArtwork(ARTWORK, ARTWORK, false)),
                "guard-sword",
                Map.of(),
                new Mob.Stats(10_000, 0),
                Mob.Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of(),
                Map.of());
    }
}
