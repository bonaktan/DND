package org.AngelosAura.app.content;

import static org.AngelosAura.app.GameTuning.Setting.PLAYER_SPEED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class GameAssetsTest {
    @Test
    void shippedAssetsPassStartupValidation() {
        var assets = GameAssets.load(Path.of(System.getProperty("dnd.assets")));
        assertTrue(assets.tuning().keySet().containsAll(GameTuning.SETTINGS));
    }

    @Test
    void selectingTestingMapLoadsItsOwnPathAndSpawnRules() {
        Path root = Path.of(System.getProperty("dnd.assets"));
        var village = GameAssets.load(root);
        var testing = GameAssets.load(root, "testing");

        assertEquals(root.resolve("map/TheVillage.tmx"), village.map());
        assertTrue(village.spawnCat());
        assertEquals(root.resolve("map/TestingMap.tmx"), testing.map());
        assertFalse(testing.spawnCat());
        assertEquals(village.tuning(), testing.tuning());
    }

    @Test
    void unknownMapReportsAvailableIds() {
        Path root = Path.of(System.getProperty("dnd.assets"));
        var exception =
                assertThrows(
                        IllegalArgumentException.class, () -> GameAssets.load(root, "missing"));
        assertTrue(exception.getMessage().contains("Unknown map 'missing'"));
        assertTrue(exception.getMessage().contains("village"));
        assertTrue(exception.getMessage().contains("testing"));
    }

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
