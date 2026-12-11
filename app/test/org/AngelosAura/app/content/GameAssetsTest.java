package org.AngelosAura.app.content;

import static org.AngelosAura.app.GameTuning.Setting.CAT_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_FPS;
import static org.AngelosAura.app.GameTuning.Setting.RENDER_VSYNC;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies startup validation, map selection, asset references, and authored tuning. */
final class GameAssetsTest {
    /** Verifies that the shipped asset definitions can be loaded through the startup path. */
    @Test
    void shippedAssetsPassStartupValidation() {
        assertDoesNotThrow(() -> GameAssets.load(Path.of(System.getProperty("dnd.assets"))));
    }

    /** Checks that the configured starter item resolves both inventory and dropped artwork. */
    @Test
    void resolvesBothTexturesForTheConfiguredStartingItem() {
        Path root = Path.of(System.getProperty("dnd.assets")).toAbsolutePath().normalize();
        var assets = GameAssets.load(root);
        assertEquals("necklace", assets.startingItem());
        var artwork = assets.items().get(assets.startingItem());
        assertEquals(root.resolve("textures/items/Necklace.ase"), artwork.inventory());
        assertEquals(root.resolve("textures/items/Necklace-Dropped.ase"), artwork.dropped());
    }

    /** Verifies that TSX animation references preserve frame order and timing. */
    @Test
    void resolvesMobAnimationFramesInTsxOrder(@TempDir Path root) throws IOException {
        var shippedRoot = Path.of(System.getProperty("dnd.assets"));
        Files.copy(GameAssets.load(shippedRoot).map(), root.resolve("level.tmx"));
        Files.writeString(root.resolve("game.json"), "{\"map\":\"level.tmx\"}");
        var textureDir = Files.createDirectories(root.resolve("textures/mobs"));
        Files.copy(shippedRoot.resolve("textures/mobs/cat.png"), textureDir.resolve("cat.png"));
        var mobs = Files.createDirectory(root.resolve("mobs"));
        var raven = Files.copy(shippedRoot.resolve("mobs/Raven Idle.ase"), mobs.resolve("Raven Idle.ase"));
        Files.writeString(mobs.resolve("player.json"), "{\"tileset\":\"mobs/Raven.tsx\",\"tileId\":0}");
        Files.writeString(
                mobs.resolve("Raven.tsx"),
                """
                <tileset columns="0">
                  <tile id="0">
                    <image source="Raven Idle.ase"/>
                    <animation>
                      <frame tileid="1" duration="70"/>
                      <frame tileid="0" duration="125"/>
                    </animation>
                  </tile>
                  <tile id="1"><image source="../textures/mobs/cat.png"/></tile>
                </tileset>
                """);

        var assets = GameAssets.load(root);
        assertEquals(raven, assets.playerTexture());
        assertEquals(
                List.of(new TextureFrame(textureDir.resolve("cat.png"), 70), new TextureFrame(raven, 125)), assets.mobAnimations().get("player"));
    }

    /**
     * Checks that selecting a map applies its own cat settings, tuning, and fractional player start.
     *
     * <p>Time: O(1) average and worst case for the assertions, plus file reads and session setup.<br>
     * Space: O(1) average and worst case for assertion state, plus loaded assets and session data.
     */
    @Test
    void selectedMapAppliesItsOwnOverrides(@TempDir Path root) throws IOException {
        Path shippedRoot = Path.of(System.getProperty("dnd.assets"));
        Path sourceMap = GameAssets.load(shippedRoot).map();
        Path baseMap = Files.copy(sourceMap, root.resolve("base.tmx"));
        Path alternateMap = Files.copy(sourceMap, root.resolve("alternate.tmx"));
        Path texturePath = Path.of("textures/mobs/cat.png");
        Files.createDirectories(root.resolve(texturePath).getParent());
        Path texture = Files.copy(shippedRoot.resolve(texturePath), root.resolve(texturePath));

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
        assertEquals(1, defaultTuning.get(RENDER_VSYNC));
        assertEquals(alternateMap, alternate.map());
        assertFalse(alternate.spawnCat());
        assertEquals(alternateSpeed, alternate.tuning().get(CAT_SPEED));
        var session = new GameSession(100, 100, new GameTuning(alternate.tuning()), alternate);
        assertEquals(8.25f, session.player().x());
        assertEquals(17.5f, session.player().y());
    }

    /** Verifies that the authored software frame cap and vertical sync can be set independently. */
    @Test
    void loadsSoftwareCapAndVsyncIndependently(@TempDir Path root) throws IOException {
        Path shippedRoot = Path.of(System.getProperty("dnd.assets"));
        Files.copy(GameAssets.load(shippedRoot).map(), root.resolve("level.tmx"));
        Path cat = Path.of("textures/mobs/cat.png");
        Files.createDirectories(root.resolve(cat).getParent());
        Files.copy(shippedRoot.resolve(cat), root.resolve(cat));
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
        Path shippedRoot = Path.of(System.getProperty("dnd.assets"));
        Path texture = Path.of("textures/mobs/cat.png");
        Files.createDirectories(root.resolve(texture).getParent());
        Files.copy(shippedRoot.resolve(texture), root.resolve(texture));
        Files.copy(GameAssets.load(shippedRoot).map(), root.resolve("level.tmx"));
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

    /** Verifies that an invalid selection reports the available map IDs. */
    @Test
    void unknownMapReportsAvailableIds() {
        Path root = Path.of(System.getProperty("dnd.assets"));
        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root, "<missing>"));
        assertTrue(exception.getMessage().contains("Unknown map '<missing>'"));
        String orderedMaps = "available maps: [village, testing, pacman, village2]";
        assertTrue(exception.getMessage().contains(orderedMaps));

        var assets = GameAssets.load(root).forMap("testing");
        var runtimeException = assertThrows(IllegalArgumentException.class, () -> assets.forMap("<missing>"));
        assertTrue(runtimeException.getMessage().contains(orderedMaps));
    }

    /** Checks that an invalid map-specific setting reports the map and field. */
    @Test
    void invalidMapOverrideIdentifiesMapAndField(@TempDir Path root) throws IOException {
        Files.writeString(
                root.resolve("game.json"),
                """
                {"maps":{"village":{"tmx":"map/TheVillage.tmx","catSpeed":0}}}
                """);
        var exception = assertThrows(IllegalArgumentException.class, () -> GameAssets.load(root));
        assertTrue(exception.getMessage().contains("game.json: maps.village: catSpeed:"));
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
}
