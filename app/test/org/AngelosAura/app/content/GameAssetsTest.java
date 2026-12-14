package org.AngelosAura.app.content;

import static org.AngelosAura.app.GameTuning.Setting.CAMERA_ZOOM_PERCENT;
import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_ACCELERATION;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;
import org.AngelosAura.app.game.map.MapTeleport;
import org.AngelosAura.app.game.map.TileCollisions;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazeRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies startup validation, map selection, asset references, and authored tuning. */
final class GameAssetsTest {
    /** Checks that startup resolves both artwork references and the drop permission from item configuration. */
    @Test
    void resolvesBothTexturesForTheConfiguredStartingItem(@TempDir Path root) throws IOException {
        writeMap(root.resolve("level.tmx"));
        copyTexture(root);
        Path dropped = copyImage("Oak-Door.png", root.resolve("dropped.png"));
        Files.writeString(root.resolve("game.json"), "{\"map\":\"level.tmx\"}");
        Path mobs = Files.createDirectory(root.resolve("mobs"));
        Files.writeString(mobs.resolve("player.json"), "{\"startingItem\":\"sample\"}");
        Path items = Files.createDirectories(root.resolve("data/items"));
        Files.writeString(
                items.resolve("sample.json"),
                """
                {"inventoryTexture":"textures/mobs/cat.png","droppedTexture":"dropped.png","droppable":true}
                """);

        var assets = GameAssets.load(root);
        assertEquals("sample", assets.startingItem());
        assertEquals(new GameAssets.ItemArtwork(root.resolve("textures/mobs/cat.png"), dropped, true), assets.items().get("sample"));
    }

    /** Verifies that TSX animation references preserve frame order and timing. */
    @Test
    void resolvesMobAnimationFramesInTsxOrder(@TempDir Path root) throws IOException {
        writeMap(root.resolve("level.tmx"));
        Files.writeString(root.resolve("game.json"), "{\"map\":\"level.tmx\"}");
        var cat = copyTexture(root);
        var mobs = Files.createDirectory(root.resolve("mobs"));
        var sprite = copyImage("Grass-Block.ase", mobs.resolve("player.ase"));
        Files.writeString(mobs.resolve("player.json"), "{\"tileset\":\"mobs/player.tsx\",\"tileId\":0}");
        Files.writeString(
                mobs.resolve("player.tsx"),
                """
                <tileset columns="0">
                  <tile id="0">
                    <image source="player.ase"/>
                    <animation>
                      <frame tileid="1" duration="70"/>
                      <frame tileid="0" duration="125"/>
                    </animation>
                  </tile>
                  <tile id="1"><image source="../textures/mobs/cat.png"/></tile>
                </tileset>
                """);

        var assets = GameAssets.load(root);
        assertEquals(sprite, assets.playerTexture());
        assertEquals(List.of(new TextureFrame(cat, 70), new TextureFrame(sprite, 125)), assets.mobAnimations().get("player"));
    }

    /** Checks that selecting a map applies its own cat settings, tuning, and fractional player start. */
    @Test
    void selectedMapAppliesItsOwnOverrides(@TempDir Path root) throws IOException {
        Path baseMap = writeMap(root.resolve("base.tmx"));
        Path alternateMap = writeMap(root.resolve("alternate.tmx"));
        Path texture = copyTexture(root);

        int baseSpeed = 6;
        int alternateSpeed = 9;
        Path mobs = Files.createDirectory(root.resolve("mobs"));
        Files.writeString(mobs.resolve("cat.json"), "{\"speed\": %d}".formatted(baseSpeed));
        Files.writeString(
                root.resolve("game.json"),
                """
                {
                  "startMap": "base",
                  "maps": {
                    "base": {"tmx": "base.tmx"},
                    "alternate": {
                      "tmx": "alternate.tmx",
                      "playerSpawn": {"x": 8.25, "y": 17.5},
                      "spawnCat": false,
                      "catSpeed": %d
                    }
                  }
                }
                """
                        .formatted(alternateSpeed));

        var base = GameAssets.load(root);
        var alternate = GameAssets.load(root, "alternate");

        assertEquals(baseMap, base.map());
        assertTrue(base.spawnCat());
        assertEquals(texture, base.playerTexture());
        assertEquals(texture, base.catTexture());
        assertEquals(baseSpeed, base.tuning().get(CAT_SPEED));
        var defaultTuning = new GameTuning(base.tuning());
        assertEquals(RENDER_FPS.defaultValue(), defaultTuning.get(RENDER_FPS));
        assertEquals(RENDER_VSYNC.defaultValue(), defaultTuning.get(RENDER_VSYNC));
        assertEquals(alternateMap, alternate.map());
        assertFalse(alternate.spawnCat());
        assertEquals(alternateSpeed, alternate.tuning().get(CAT_SPEED));
        var session = new GameSession(100, 100, new GameTuning(alternate.tuning()), alternate);
        assertEquals(8.25f, session.player().x());
        assertEquals(17.5f, session.player().y());
    }

    /** Checks camera zoom and minimap visibility for authored maps, generated rooms, and restored mazes. */
    @Test
    void resolvesMapDisplaySettingsForAuthoredMapsAndMazeRooms(@TempDir Path root) throws IOException {
        writeMap(root.resolve("level.tmx"));
        copyTexture(root);
        Files.writeString(
                root.resolve("game.json"),
                """
                {
                  "startMap": "base",
                  "cameraZoomPercent": 90,
                  "maps": {
                    "base": {"tmx": "level.tmx"},
                    "detail": {"tmx": "level.tmx", "cameraZoomPercent": 160, "showMinimap": false},
                    "maze": {"generator": "tree-maze", "cameraZoomPercent": 125, "showMinimap": false}
                  }
                }
                """);

        var base = GameAssets.load(root);
        var detail = base.forMap("detail");
        var maze = base.forMap("maze");
        var room = maze.forMap(maze.teleports().getFirst().targetMap());
        assertEquals(90, base.tuning().get(CAMERA_ZOOM_PERCENT));
        assertEquals(160, detail.tuning().get(CAMERA_ZOOM_PERCENT));
        assertEquals(125, maze.tuning().get(CAMERA_ZOOM_PERCENT));
        assertEquals(125, room.tuning().get(CAMERA_ZOOM_PERCENT));
        assertEquals(90, room.forMap("base").tuning().get(CAMERA_ZOOM_PERCENT));
        assertTrue(base.showsMinimap());
        assertFalse(detail.showsMinimap());
        assertFalse(maze.showsMinimap());
        assertFalse(room.showsMinimap());

        var restored = base.withMazePuzzles(Map.of("maze", maze.maps().get("maze").mazePuzzle()), room.mapId());
        assertEquals(125, restored.tuning().get(CAMERA_ZOOM_PERCENT));
        assertFalse(restored.showsMinimap());
    }

    /** Verifies that the authored software frame cap and vertical sync can be set independently. */
    @Test
    void loadsSoftwareCapAndVsyncIndependently(@TempDir Path root) throws IOException {
        writeMap(root.resolve("level.tmx"));
        copyTexture(root);
        Files.writeString(
                root.resolve("game.json"),
                """
                {"map":"level.tmx","renderFps":0,"renderVsync":0}
                """);

        var tuning = new GameTuning(GameAssets.load(root).tuning());
        assertEquals(0, tuning.get(RENDER_FPS));
        assertEquals(0, tuning.get(RENDER_VSYNC));
        tuning.adjust(RENDER_VSYNC, 1);
        assertEquals(1, tuning.get(RENDER_VSYNC));
        assertEquals(0, tuning.get(RENDER_FPS));
    }

    /** Checks that the session uses the configured stats when spawning its player and cat. */
    @Test
    void spawnsMobsWithTheirConfiguredStats(@TempDir Path root) throws IOException {
        copyTexture(root);
        writeMap(root.resolve("level.tmx"));
        Files.writeString(root.resolve("game.json"), "{\"map\":\"level.tmx\"}");
        Path mobs = Files.createDirectory(root.resolve("mobs"));
        var playerConfig = mobs.resolve("player.json");
        Files.writeString(playerConfig, "{\"health\":37,\"xp\":120,\"level\":3}");
        Files.writeString(mobs.resolve("cat.json"), "{\"health\":8,\"xp\":5}");

        var assets = GameAssets.load(root);
        var session = new GameSession(31, 21, new GameTuning(assets.tuning()), assets);
        assertEquals(37, session.player().health());
        assertEquals(120, session.player().xp());
        assertEquals(3, session.player().level());
        assertEquals(8, session.mobs().getLast().health());
        assertEquals(5, session.mobs().getLast().xp());
        assertEquals(1, session.mobs().getLast().level());

        Files.writeString(playerConfig, "{\"xp\":-1}");
        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(exception.getMessage().contains("player.json: xp:"));

        Files.writeString(playerConfig, "{\"level\":0}");
        var invalidLevel = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(invalidLevel.getMessage().contains("player.json: level:"));
    }

    /**
     * Exercises Dove’s authored spawn, conversation range, and immunity to a nearby sword swing.
     *
     * <p>Time and space: O(1) average and worst case for the fixed fixture and inputs.
     */
    @Test
    void doveSharesTheAuthoredStoryAndCannotBeHit(@TempDir Path root) throws IOException {
        var texture = copyTexture(root);
        writeMap(root.resolve("village.tmx"));
        Files.writeString(
                root.resolve("game.json"),
                """
                {"maps":{"village":{"tmx":"village.tmx","spawnCat":false,"config":"village.json"}}}
                """);
        Files.writeString(
                root.resolve("village.json"),
                """
                {"dove":{"x":8,"y":8,"texture":"textures/mobs/cat.png","story":"A test story."}}
                """);

        var assets = GameAssets.load(root);
        assertEquals(texture, assets.mobTextures().get("dove"));
        var session = new GameSession(32, 24, new GameTuning(assets.tuning()), assets);
        assertNull(session.nearbyDove());

        session.arriveAt(new MapTeleport.Tile(7, 8));
        var dove = session.nearbyDove();
        assertNotNull(dove);
        assertEquals("A test story.", dove.story());
        session.inventory().addItem(new Item("guard-sword", true));
        session.update(0, 0, true, 0.01f, null);

        assertNotNull(session.swordSwing());
        assertEquals(dove.maxHealth(), dove.health());
        assertTrue(session.damageImpacts().isEmpty());
        assertSame(dove, session.nearbyDove());
    }

    /** Verifies that an invalid selection reports the available map IDs. */
    @Test
    void unknownMapReportsAvailableIds(@TempDir Path root) throws IOException {
        writeMap(root.resolve("level.tmx"));
        copyTexture(root);
        Files.writeString(
                root.resolve("game.json"),
                """
                {"startMap":"second","maps":{"second":{"tmx":"level.tmx"},"first":{"tmx":"level.tmx"}}}
                """);
        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root, "<missing>"));
        assertTrue(exception.getMessage().contains("Unknown map '<missing>'"));
        String orderedMaps = "available maps: [second, first]";
        assertTrue(exception.getMessage().contains(orderedMaps));

        var initial = GameAssets.load(root);
        var assets = initial.forMap("first");
        assertEquals("first", assets.mapId());
        assertSame(initial.maps(), assets.maps());
        assertSame(initial.items(), assets.items());
        assertSame(initial.mobAnimations(), assets.mobAnimations());
        var runtimeException = assertThrows(IllegalArgumentException.class, () -> assets.forMap("<missing>"));
        assertTrue(runtimeException.getMessage().contains(orderedMaps));
    }

    /** Checks that teleport configuration resolves the destination and rejects an arrival outside its bounds. */
    @Test
    void resolvesTeleportAndRejectsAnOutOfBoundsArrival(@TempDir Path root) throws IOException {
        writeMap(root.resolve("source.tmx"));
        writeMap(root.resolve("target.tmx"));
        copyTexture(root);
        Files.writeString(
                root.resolve("game.json"),
                """
                {"startMap":"source","maps":{"source":{"tmx":"source.tmx","config":"source.json"},"target":{"tmx":"target.tmx"}}}
                """);
        var config = root.resolve("source.json");
        String teleport =
                """
                {"teleports":[{"x":5,"y":5,"targetMap":"target","targetX":%d,"targetY":3}]}
                """;
        Files.writeString(config, teleport.formatted(2));
        var assets = GameAssets.load(root);
        assertEquals(List.of(new MapTeleport(new MapTeleport.Tile(5, 5), "target", new MapTeleport.Tile(2, 3))), assets.teleports());

        Files.writeString(config, teleport.formatted(32));
        assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
    }

    /** Loads generated sections, walks a parent crossing, and checks when the completion exit becomes available. */
    @Test
    void selectsAndTraversesGeneratedMazeSections(@TempDir Path root) throws IOException {
        copyTexture(root);
        writeMap(root.resolve("level.tmx"));
        Files.writeString(
                root.resolve("game.json"),
                """
                {"startMap":"maze","maps":{"maze":{"generator":"tree-maze","skeletonTexture":"textures/mobs/cat.png",
                  "completionTeleport":{"targetMap":"authored","targetX":2,"targetY":3}},
                  "authored":{"tmx":"level.tmx"}}}
                """);
        var assets = GameAssets.load(root);
        var rootSection = assets.mazeSection();
        String correctId = rootSection.target() < rootSection.value() ? "maze/L" : "maze/R";
        String wrongId = correctId.equals("maze/L") ? "maze/R" : "maze/L";
        var child = assets.forMap(correctId);
        assertNull(assets.map());
        assertEquals(2, assets.maps().size());
        assertEquals(rootSection.target(), child.mazeSection().target());
        assertSame(assets.maps(), child.maps());
        assertSame(child.mazeSection(), child.mazeSection());
        assertTrue(child.mazeSection().onSearchPath());
        var wrong = assets.forMap(wrongId);
        assertEquals(1, wrong.skeletonPositions().size());
        var deeperWrong = wrong.forMap(wrongId + (wrong.mazeSection().layout().hasLeft() ? 'L' : 'R'));
        assertEquals(2, deeperWrong.skeletonPositions().size());
        assertFalse(child.spawnCat());
        assertThrows(IllegalArgumentException.class, () -> assets.forMap("maze/LX"));
        assertThrows(IllegalArgumentException.class, () -> assets.forMap("authored/L"));

        var tuning = new GameTuning(Map.of(PLAYER_SPEED, 30, PLAYER_ACCELERATION, 100));
        var source = new GameSession(TreeMaze.COLUMNS, TreeMaze.ROWS, tuning, assets);
        assertEquals(1, source.mobs().size());
        var exit = assets.teleports().stream().filter(link -> link.targetMap().equals(correctId)).findFirst().orElseThrow();
        source.arriveAt(new MapTeleport.Tile(exit.tile().x() - 1, exit.tile().y()));
        source.update(1, 0, 0.15f);
        assertEquals(exit, source.takeTeleport());

        var session = new GameSession(TreeMaze.COLUMNS, TreeMaze.ROWS, tuning, child, TileCollisions.EMPTY, source.inventory(), exit.arrival());
        assertEquals(1, session.mobs().size());
        var next = child;
        while (!next.mazeSection().isTarget()) {
            var section = next.mazeSection();
            next = next.forMap(next.mapId() + (section.target() < section.value() ? 'L' : 'R'));
            assertTrue(next.skeletonPositions().isEmpty());
        }
        var solved = next;
        assertTrue(solved.mazeSection().depth() >= 4 && solved.mazeSection().depth() <= 10);
        assertEquals(4, solved.teleports().size());
        assertFalse(wrong.mazeSection().reachedTarget(TreeMaze.END_SIGN.x(), TreeMaze.END_SIGN.y()));
        assertFalse(solved.mazeSection().reachedTarget(TreeMaze.END_SIGN.x(), TreeMaze.END_SIGN.y() - 2));
        assertTrue(solved.mazeSection().reachedTarget(TreeMaze.END_SIGN.x(), TreeMaze.END_SIGN.y() - 1.5f));
        var completion = new MapTeleport(TreeMaze.END_SIGN, "authored", new MapTeleport.Tile(2, 3));
        var target = new GameSession(TreeMaze.COLUMNS, TreeMaze.ROWS, tuning, solved);
        target.arriveAt(TreeMaze.END_SIGN);
        target.enterTreeRoom(new TreeMazeRun.Room(new TreeMazeRun(TreeMazeRun.Progress.NEW), solved, tuning));
        int beforeReward = target.player().xp();
        assertEquals(completion, target.takeTeleport());
        assertTrue(target.completionBonus() > 0);
        int rewarded = target.player().xp();
        assertEquals(beforeReward + target.completionBonus(), rewarded);
        assertEquals(completion, target.takeTeleport());
        assertEquals(0, target.completionBonus());
        assertEquals(rewarded, target.player().xp());
        var restored = assets.withMazePuzzles(Map.of("maze", assets.maps().get("maze").mazePuzzle()), solved.mapId());
        assertEquals(completion, restored.mazeCompletionTeleport());
        assertThrows(IllegalArgumentException.class, () -> solved.forMap(solved.mapId() + 'L'));
        int dx = exit.arrival().x() - exit.tile().x();
        int dy = exit.arrival().y() - exit.tile().y();
        session.continueFrom(source, dx, dy);
        assertEquals(source.player().y() + dy, session.player().y());
        float crossedX = session.player().x();
        assertEquals(source.player().x() + dx, crossedX);
        assertNull(session.takeTeleport());
        session.update(0, 0, 0.02f);
        assertTrue(session.player().x() > crossedX, "Velocity should carry through the crossing");

        session.arriveAt(exit.arrival());
        session.update(-1, 0, 0.2f);
        var back = session.takeTeleport();
        assertEquals(assets, child.forMap(back.targetMap()));
        assertNull(session.takeTeleport());
    }

    /** Rejects a maze completion exit with an unknown destination or out-of-bounds arrival. */
    @Test
    void validatesMazeCompletionDestination(@TempDir Path root) throws IOException {
        copyTexture(root);
        writeMap(root.resolve("level.tmx"));
        var game = root.resolve("game.json");
        String configuration =
                """
                {"startMap":"maze","maps":{"maze":{"generator":"tree-maze",
                  "completionTeleport":{"targetMap":"%s","targetX":%d,"targetY":3}},
                  "authored":{"tmx":"level.tmx"}}}
                """;
        Files.writeString(game, configuration.formatted("missing", 2));
        var missing = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(missing.getMessage().contains("maps.maze.completionTeleport"));
        Files.writeString(game, configuration.formatted("authored", 32));
        assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
    }

    /** Checks that an invalid map-specific setting reports the map and field. */
    @Test
    void invalidMapOverrideIdentifiesMapAndField(@TempDir Path root) throws IOException {
        Files.writeString(
                root.resolve("game.json"),
                """
                {"maps":{"test":{"tmx":"level.tmx","catSpeed":0}}}
                """);
        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(exception.getMessage().contains("game.json: maps.test: catSpeed:"));
    }

    /** Verifies that resetting a live override reveals the authored value. */
    @Test
    void tuningResetsToAuthoredValue() {
        int authoredSpeed = PLAYER_SPEED.defaultValue() + 1;
        var tuning = new GameTuning(Map.of(PLAYER_SPEED, authoredSpeed));

        assertEquals(authoredSpeed, tuning.get(PLAYER_SPEED));
        tuning.adjust(PLAYER_SPEED, -1);
        assertEquals(PLAYER_SPEED.defaultValue(), tuning.get(PLAYER_SPEED));
        tuning.reset(PLAYER_SPEED);
        assertEquals(authoredSpeed, tuning.get(PLAYER_SPEED));
    }

    /** Checks that an invalid mob value identifies its source file and field. */
    @Test
    void invalidMobSettingIdentifiesItsFileAndField(@TempDir Path root) throws IOException {
        Path file = Files.createDirectory(root.resolve("mobs")).resolve("cat.json");
        Files.writeString(
                file,
                """
                {"speed": 0}
                """);

        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(exception.getMessage().contains(file + ": speed:"));
    }

    /** Writes only the map dimensions required by coordinate validation. */
    private static Path writeMap(Path path) throws IOException {
        return Files.writeString(path, "<map width=\"32\" height=\"24\"/>");
    }

    /** Installs an existing image fixture at the default mob texture path. */
    private static Path copyTexture(Path root) throws IOException {
        return copyImage("Grass-Block.png", Files.createDirectories(root.resolve("textures/mobs")).resolve("cat.png"));
    }

    /** Copies existing fixture bytes into the isolated test directory. */
    private static Path copyImage(String name, Path path) throws IOException {
        try (var input = GameAssetsTest.class.getResourceAsStream("/aseprite/" + name)) {
            Files.copy(Objects.requireNonNull(input, name), path);
            return path;
        }
    }
}
