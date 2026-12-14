package org.AngelosAura.app.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Economy;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Inventory;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.Mob.Stats;
import org.AngelosAura.app.game.SaveGame;
import org.AngelosAura.app.game.SaveGame.BossState;
import org.AngelosAura.app.game.SaveGame.MapState;
import org.AngelosAura.app.game.SaveGame.MazeState;
import org.AngelosAura.app.game.SaveGame.PlayerState;
import org.AngelosAura.app.game.SaveGame.SummonState;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.MapDefinition;
import org.AngelosAura.app.game.content.GameAssets.PlayerSpawn;
import org.AngelosAura.app.game.map.MapGeometry;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.memoization.MemoizationPuzzle;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle;
import org.AngelosAura.app.game.map.tree.TreeMazeRun.Progress;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises save replacement, clean startup restoration, and invalid save handling. */
class SaveStoreTest {
    @TempDir Path directory;

    /** Verifies boss saves retain living summons and timers, including necklace timers from older saves. */
    @Test
    void roundTripsBossEncounter() throws IOException {
        var session = new GameSession(10, 10);
        var home = new Tile(2, 6);
        var boss = new BossState(113, 1.25, 2.25, List.of(new SummonState(home, 12), new SummonState(home, 60)));
        var spawn = new PlayerSpawn(5, 5);
        var player = new PlayerState("boss", spawn, spawn, 90, 0, Economy.EMPTY, 0f, 0f, 8.5f, 53.5f);
        var saved =
                new SaveGame(player, session.inventory().saveState(), Map.of("boss", new MapState(List.of(), Map.of(), null, null, boss)), Map.of());
        var store = SaveStore.forSlot(directory, 1);
        store.write(saved);
        assertEquals(saved, store.read());
        var file = directory.resolve("save.json");
        Files.writeString(
                file,
                Files.readString(file)
                        .replace("necklaceDefenseSeconds", "necklaceImmunitySeconds")
                        .replace("\"waveRespawnRemaining\":2.25", "\"summonRemaining\":17.25,\"nextSummon\":1"));
        var legacy = store.read();
        assertEquals(8.5f, legacy.player().necklaceDefenseSeconds());
        assertEquals(5d, legacy.maps().get("boss").boss().waveRespawnRemaining());
        assertEquals(boss.summons(), legacy.maps().get("boss").boss().summons());
    }

    /** Checks that every numbered slot persists independently and Slot 1 can read an existing save file. */
    @Test
    void keepsFiveIndependentSaveFiles() throws IOException {
        var session = new GameSession(10, 10);
        var inventory = session.inventory().saveState();
        var map = session.saveMap();
        var ids = List.of("legacy", "second", "third", "fourth", "fifth");
        var legacySave = new SaveGame(session.savePlayer(ids.getFirst()), inventory, Map.of(ids.getFirst(), map), Map.of());
        var legacyFile = directory.resolve("save.json");
        new SaveStore(legacyFile).write(legacySave);
        assertEquals(legacySave, SaveStore.forSlot(directory, 1).read());

        for (int slot = 2; slot <= SaveStore.SLOT_COUNT; slot++) {
            String id = ids.get(slot - 1);
            var store = SaveStore.forSlot(directory, slot);
            assertFalse(store.exists());
            store.write(new SaveGame(session.savePlayer(id), inventory, Map.of(id, map), Map.of()));
            assertTrue(Files.isRegularFile(directory.resolve("save-" + slot + ".json")));
        }

        SaveStore.forSlot(directory, 5).write(legacySave);
        for (int slot = 1; slot < SaveStore.SLOT_COUNT; slot++) {
            assertEquals(ids.get(slot - 1), SaveStore.forSlot(directory, slot).read().player().mapId());
        }
        assertEquals(legacySave, SaveStore.forSlot(directory, 5).read());
        assertEquals(legacySave, new SaveStore(legacyFile).read());
        assertThrows(IllegalArgumentException.class, () -> SaveStore.forSlot(directory, 0));
        assertThrows(IllegalArgumentException.class, () -> SaveStore.forSlot(directory, 6));
    }

    /** Checks that a fresh runtime restores the exact deep room, inventory, encounters, and off-map drops. */
    @Test
    void restoresRunAgainstANewlyGeneratedCatalog() throws IOException {
        var puzzle = TreeMazePuzzle.generate(new Random(17));
        var assets = fixtureAssets(puzzle);
        var room = wrongRoom(puzzle);
        var selection = assets.forMap(room);
        var geometry = new MapGeometry(TreeMaze.COLUMNS, TreeMaze.ROWS, TileCollisions.EMPTY);
        var tuning = new GameTuning();
        var village = new GameSession(geometry, tuning, assets, null, null);
        var inventory = village.inventory();
        inventory.addItem(inventory.itemAt(1));
        inventory.addItem(new Item(inventory.itemAt(1).id(), false));
        var maze = new GameSession(geometry, tuning, selection, inventory, null);
        var spawn = selection.skeletonPositions().getFirst();
        maze.arriveAt(spawn);
        inventory.selectItem(2);
        for (int i = 0; i < 7; i++) {
            maze.update(0, 0, true, 0.25f, null);
        }
        assertEquals(0, maze.saveMap().skeletonHealth().get(spawn));
        village.dropSelectedItem();
        inventory.selectItem(7);
        int earnedXp = 25 + Economy.Offer.CALCULATOR.price;
        var previousEconomy = new Economy(1, 0, true, true, false);
        var economy = previousEconomy.buy(Economy.Offer.CALCULATOR, earnedXp);
        assertTrue(economy.calculator());
        assertEquals(earnedXp, economy.spentXp());
        assertEquals(economy, economy.buy(Economy.Offer.CALCULATOR, earnedXp + Economy.Offer.CALCULATOR.price));
        var player = new PlayerState(room, new PlayerSpawn(15.25f, 14.5f), new PlayerSpawn(spawn.x(), spawn.y()), 107, earnedXp, economy);
        var legacyInventory = inventory.saveState();
        maze.restorePlayer(player);
        var saved =
                new SaveGame(
                        maze.savePlayer(room),
                        inventory.saveState(),
                        Map.of(room, maze.saveMap(), "village", village.saveMap()),
                        Map.of("maze", new MazeState(puzzle, new Progress(true, 51.5, 2, List.of(0, 2)))));

        var path = directory.resolve("profile").resolve("save.json");
        var firstStore = new SaveStore(path);
        assertFalse(firstStore.exists());
        firstStore.write(saved);
        firstStore.write(saved);

        var secondStore = new SaveStore(path);
        assertTrue(secondStore.exists());
        var loaded = secondStore.read();
        assertEquals(saved, loaded);
        var legacyPath = directory.resolve("version-five.json");
        var legacyStore = new SaveStore(legacyPath);
        legacyStore.write(new SaveGame(player, legacyInventory, saved.maps(), saved.mazes()));
        Files.writeString(legacyPath, Files.readString(legacyPath).replace("\"version\":7", "\"version\":5").replace(",\"calculator\":true", ""));
        var legacy = legacyStore.read();
        assertEquals(previousEconomy, legacy.player().economy());
        var legacySession = new GameSession(geometry, tuning, selection, Inventory.fromSave(legacy.inventory(), selection), null);
        legacySession.restorePlayer(legacy.player());
        assertEquals(Economy.Offer.ROUTE_GUIDE.itemId, legacySession.inventory().itemAt(2).id());
        try (var files = Files.list(path.getParent())) {
            assertEquals(List.of(path), files.toList());
        }

        var differentPuzzle = TreeMazePuzzle.generate(new Random(23));
        var restored = loaded.resolveAssets(fixtureAssets(differentPuzzle));
        assertEquals(selection.mazeSection(), restored.mazeSection());
        assertEquals(puzzle, restored.maps().get("maze").mazePuzzle());
        assertTrue(loaded.mazes().get("maze").solved());
        var restoredInventory = Inventory.fromSave(loaded.inventory(), restored);
        assertEquals(inventory.saveState(), restoredInventory.saveState());
        assertEquals(2, restoredInventory.saveState().slots().getFirst().quantity());
        assertEquals(Economy.Offer.ROUTE_GUIDE.itemId, restoredInventory.itemAt(2).id());
        assertNotSame(restoredInventory.itemAt(1), restoredInventory.itemAt(3));
        assertEquals(7, restoredInventory.selectedSlot());

        var restoredMaze = new GameSession(geometry, tuning, restored, restoredInventory, null);
        restoredMaze.restoreMap(loaded.maps().get(room), restored);
        assertTrue(restoredMaze.mobs().size() < selection.skeletonPositions().size() + 1);
        restoredMaze.restorePlayer(loaded.player());
        assertEquals(player, restoredMaze.savePlayer(room));
        int initialXp = restored.playerStats().xp();
        assertEquals(initialXp + player.earnedXp(), restoredMaze.player().xp());
        assertEquals(0, restoredMaze.availableXp());
        restoredMaze.collectExperienceOrbs(2);
        assertEquals(initialXp + player.earnedXp() + 2, restoredMaze.player().xp());
        assertEquals(2, restoredMaze.availableXp());
        assertEquals(loaded.maps().get(room), restoredMaze.saveMap());

        var previousMaze = new GameSession(geometry, tuning, restored, restoredInventory, null);
        previousMaze.restoreMap(new MapState(List.of(), Map.of(new Tile(18, 17), 0)), restored);
        assertEquals(0, previousMaze.saveMap().skeletonHealth().get(spawn));

        var restoredVillageAssets = restored.forMap("village");
        var restoredVillage = new GameSession(geometry, tuning, restoredVillageAssets, restoredMaze.inventory(), null);
        restoredVillage.restoreMap(loaded.maps().get("village"), restoredVillageAssets);
        restoredVillage.carryPlayerStateFrom(restoredMaze);
        assertEquals(restoredVillageAssets.playerStats().xp() + player.earnedXp() + 2, restoredVillage.player().xp());
        assertEquals(restoredMaze.availableXp(), restoredVillage.availableXp());
        assertSame(restoredMaze.inventory(), restoredVillage.inventory());
        assertEquals(village.saveMap(), restoredVillage.saveMap());
        assertEquals("guard-sword", restoredVillage.droppedItems().getFirst().item().id());
    }

    /**
     * Checks that potion spending, inventory, and both timers round-trip through the save file.
     *
     * <p>Time: O(n) average and worst case for n bytes in the fixed snapshot.<br>
     * Space: O(n) average and worst case for the parsed save.
     */
    @Test
    void roundTripsPotions() throws IOException {
        var session = new GameSession(20, 20);
        var strength = Economy.Offer.STRENGTH_POTION;
        var speed = Economy.Offer.SPEED_POTION;
        session.collectExperienceOrbs(2 * strength.price + speed.price);
        assertTrue(session.buyUpgrade(strength));
        assertTrue(session.buyUpgrade(strength));
        assertTrue(session.buyUpgrade(speed));
        assertTrue(session.drinkSelectedPotion());
        session.inventory().selectItem(2);
        assertTrue(session.drinkSelectedPotion());
        session.update(0, 0, 0.25f);

        var store = new SaveStore(directory.resolve("potions.json"));
        var save = new SaveGame(session.savePlayer("village"), session.inventory().saveState(), Map.of("village", session.saveMap()), Map.of());
        store.write(save);
        var loaded = store.read();
        assertEquals(save, loaded);
        var restored = new GameSession(20, 20);
        restored.restorePlayer(loaded.player());
        assertEquals(0, restored.availableXp());
        assertEquals(session.player().strengthPotionSeconds(), restored.player().strengthPotionSeconds());
        assertEquals(session.player().speedPotionSeconds(), restored.player().speedPotionSeconds());
    }

    /** Checks that a version-one save preserves completed mazes and enables rewards in unvisited mazes. */
    @Test
    void migratesLegacySaveWithoutInventingMazeHistory() throws IOException {
        var path = directory.resolve("save.json");
        Files.writeString(
                path,
                """
                {
                  "version": 1,
                  "player": {"mapId": "maze/L", "health": 55, "position": [11, 24], "respawn": [11, 24]},
                  "inventory": {"selectedSlot": 1, "slots": [null, null, null, null, null, null, null, null]},
                  "maps": {"maze/L": {"drops": [], "skeletons": []}},
                  "mazes": {
                    "maze": {"solved": false, "target": 1, "preorder": [2, 1, null, null, null]},
                    "unvisited": {"solved": false, "target": 1, "preorder": [1, null, null]},
                    "finished": {"solved": true, "target": 1, "preorder": [1, null, null]}
                  }
                }
                """);
        var saved = new SaveStore(path).read();
        assertEquals(0, saved.player().earnedXp());
        assertEquals(Progress.NEW, saved.mazes().get("maze").progress());
        assertEquals(Progress.NEW, saved.mazes().get("unvisited").progress());
        assertTrue(saved.mazes().get("finished").solved());
    }

    /** Preserves elapsed time from version two and starts the new reward history empty. */
    @Test
    void migratesTimedMazeSave() throws IOException {
        var path = directory.resolve("save.json");
        Files.writeString(
                path,
                """
                {
                  "version": 2,
                  "player": {"mapId": "maze", "health": 55, "earnedXp": 7, "position": [11, 24], "respawn": [11, 24]},
                  "inventory": {"selectedSlot": 1, "slots": [null, null, null, null, null, null, null, null]},
                  "maps": {"maze": {"drops": [], "skeletons": []}},
                  "mazes": {
                    "maze": {"solved": false, "clean": false, "elapsedSeconds": 23.5, "target": 1, "preorder": [2, 1, null, null, null]}
                  }
                }
                """);
        var saved = new SaveStore(path).read();
        assertEquals(7, saved.player().earnedXp());
        assertEquals(Economy.EMPTY, saved.player().economy());
        assertEquals(new Progress(false, 23.5, 0, List.of()), saved.mazes().get("maze").progress());
    }

    /** Checks that timing and visited tile coordinates survive writing and reading a Pacman snapshot. */
    @Test
    void roundTripsPacmanProgress() throws IOException {
        var store = new SaveStore(directory.resolve("save.json"));
        var session = new GameSession(10, 10);
        var progress =
                new PacmanRun.Progress(
                        List.of(new Tile(2, 4), new Tile(3, 4)),
                        List.of(new Tile(4, 4), new Tile(5, 4), new Tile(6, 4), new Tile(7, 4), new Tile(8, 4)),
                        List.of(new Tile(6, 4)),
                        28.75,
                        false);
        var map = new MapState(List.of(), Map.of(new Tile(5, 5), 0), progress);
        var snapshot = new SaveGame(session.savePlayer("pacman"), session.inventory().saveState(), Map.of("pacman", map), Map.of());
        store.write(snapshot);
        assertEquals(snapshot, store.read());
    }

    /** Preserves the signed seed, numbered door cells, unlocked IDs, and notebook rows. */
    @Test
    void roundTripsMemoizationProgress() throws IOException {
        var store = new SaveStore(directory.resolve("save.json"));
        var session = new GameSession(10, 10);
        var progress =
                new MemoizationPuzzle.Progress(Long.MIN_VALUE + 123, List.of(new Tile(2, 4), new Tile(7, 4)), List.of(2), List.of("", "7 * 8 = 56"));
        var map = new MapState(List.of(), Map.of(), null, progress);
        var snapshot = new SaveGame(session.savePlayer("memo"), session.inventory().saveState(), Map.of("memo", map), Map.of());
        store.write(snapshot);
        var saved = store.read();
        assertEquals(snapshot, saved);

        var restored = new MemoizationPuzzle(progress.doorTiles(), 0).restore(saved.maps().get("memo").memoization());
        restored.editNote(1, '9');
        restored.editNote(2, '\b');
        assertEquals(List.of("9", "7 * 8 = 5"), restored.snapshot().notes());
    }

    /** Checks that version mismatches, duplicate required fields, and missing item definitions fail without changing the file. */
    @Test
    void rejectsInvalidSaveFilesAndMissingContent() throws IOException {
        var path = directory.resolve("save.json");
        var store = new SaveStore(path);
        Files.writeString(path, "{\"version\":8}");
        assertEquals("Unsupported save version 8", assertThrows(IOException.class, store::read).getMessage());
        Files.writeString(path, "{\"version\":1,\"version\":2}");
        assertEquals("Invalid save file", assertThrows(IOException.class, store::read).getMessage());

        var assets = fixtureAssets(TreeMazePuzzle.generate(new Random(31)));
        var session = new GameSession(10, 10, new GameTuning(), assets);
        session.inventory().addItem(new Item("removed-item", true));
        var snapshot = new SaveGame(session.savePlayer("village"), session.inventory().saveState(), Map.of("village", session.saveMap()), Map.of());
        store.write(snapshot);
        var loaded = store.read();
        assertEquals(
                "Missing item definition: removed-item",
                assertThrows(IllegalArgumentException.class, () -> loaded.resolveAssets(assets)).getMessage());
        assertEquals(snapshot, store.read());
    }

    /** Selects a deep room on the first wrong branch. */
    private static String wrongRoom(TreeMazePuzzle puzzle) {
        String turns = puzzle.target() < puzzle.root().value() ? "R" : "L";
        while (turns.length() < 4) {
            var layout = puzzle.section(turns).layout();
            turns += layout.hasLeft() ? "L" : "R";
        }
        return "maze/" + turns;
    }

    /** Creates a two-map catalog with in-memory gameplay definitions. */
    private static GameAssets fixtureAssets(TreeMazePuzzle puzzle) {
        Path path = Path.of("fixture");
        var village = new MapDefinition(path, false, 3, Map.of(), List.of(), null, List.of(), new PlayerSpawn(4, 4));
        var maze = new MapDefinition(null, false, 3, Map.of(), List.of(), null, List.of(), new PlayerSpawn(18, 1), path, puzzle);
        return new GameAssets(
                "village",
                Map.of("village", village, "maze", maze),
                path,
                path,
                Map.of(
                        "charm",
                        new ItemArtwork(path, path, false),
                        "guard-sword",
                        new ItemArtwork(path, path, true),
                        Economy.Offer.ROUTE_GUIDE.itemId,
                        new ItemArtwork(path, path, false),
                        Economy.Offer.NOTEBOOK.itemId,
                        new ItemArtwork(path, path, false),
                        Economy.Offer.CALCULATOR.itemId,
                        new ItemArtwork(path, path, false)),
                "charm",
                Map.of(),
                new Stats(500, 3, 1),
                Stats.DEFAULT,
                List.of(),
                List.of(),
                Map.of(),
                Map.of());
    }
}
