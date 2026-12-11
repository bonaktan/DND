package org.AngelosAura.app.presentation.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.content.GameAssets;
import org.AngelosAura.app.game.mob.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies still images, animation timing, playback order, and malformed input using existing image fixtures. */
final class AsepriteDecoderTest {
    /**
     * Checks the decoder's output against a known PNG export.
     *
     * <p>Scans both rasters by row to compare alpha and fully opaque colors at each coordinate.
     *
     * <p>Time: O(n) average and worst case for n pixels, excluding decoding.<br>
     * Space: O(1) extra comparison state beyond the images.
     */
    @ParameterizedTest
    @ValueSource(strings = {"Dry-Grass-Path", "Dry-Path", "Grass-Block", "Oak-Door", "Water-Block", "Water-Grass-Block"})
    void matchesExportedTexture(String name) throws IOException {
        try (var source = fixture(name + ".ase");
                var export = fixture(name + ".png")) {
            var decoded = AsepriteDecoder.decode(source.readAllBytes());
            var exported = ImageIO.read(export);

            assertEquals(exported.getWidth(), decoded.getWidth());
            assertEquals(exported.getHeight(), decoded.getHeight());
            for (int y = 0; y < decoded.getHeight(); y++) {
                for (int x = 0; x < decoded.getWidth(); x++) {
                    int expected = exported.getRGB(x, y);
                    int actual = decoded.getRGB(x, y);
                    int alpha = expected >>> 24;
                    assertEquals(alpha, actual >>> 24, "Alpha at " + x + "," + y);
                    if (alpha == 255) {
                        assertEquals(expected, actual, "Opaque pixel at " + x + "," + y);
                    }
                }
            }
        }
    }

    /** Verifies that the inventory artwork and its item icon use matching dimensions. */
    @Test
    void decodesInventorySpritesAtTheSameSize() throws IOException {
        var assets = Path.of(System.getProperty("dnd.assets"));
        var normal = AsepriteDecoder.decode(Files.readAllBytes(assets.resolve("UI/Tool Bar Default.ase")));
        var selected = AsepriteDecoder.decode(Files.readAllBytes(assets.resolve("UI/Tool Bar Selectedt.ase")));
        var necklace = AsepriteDecoder.decode(Files.readAllBytes(assets.resolve("textures/items/Necklace.ase")));

        assertEquals(normal.getWidth(), selected.getWidth());
        assertEquals(normal.getHeight(), selected.getHeight());
        assertEquals(normal.getWidth(), necklace.getWidth());
        assertEquals(normal.getHeight(), necklace.getHeight());
    }

    /**
     * Verifies that the HUD panel supplies distinct base and filled frames.
     *
     * <p>Compares both decoded rasters in the playback order used by the HUD.
     *
     * <p>Time: O(n) average and worst case for n pixels, excluding decoding.<br>
     * Space: O(n) for the compared rasters.
     */
    @Test
    void decodesBothStatsPanelFrames() throws IOException {
        var path = Path.of(System.getProperty("dnd.assets"), "UI", "HP,Stm,XP.ase");
        var frames = AsepriteDecoder.decode(Files.readAllBytes(path), true).playback();

        assertEquals(2, frames.size());
        assertFalse(Arrays.equals(pixels(frames.getFirst().image()), pixels(frames.getLast().image())));
    }

    /** Checks that the shipped dropped necklace artwork decodes successfully. */
    @Test
    void decodesTheDroppedNecklaceSprite() throws IOException {
        var sprite = Path.of(System.getProperty("dnd.assets"), "textures", "items", "Necklace-Dropped.ase");
        AsepriteDecoder.decode(Files.readAllBytes(sprite));
    }

    /**
     * Checks Raven's directional walk and idle sprites against the shipped artwork registry.
     *
     * <p>Checks the selected sprite before and after input release, then verifies authored frame counts and timing.
     *
     * <p>Time: O(n) average and worst case for n compared pixels, plus content loading and decoding.<br>
     * Space: O(n) for the compared rasters, plus content and decoded frames.
     */
    @ParameterizedTest
    @CsvSource({
        "-1, 0, Raven Walking Left.ase, 4, Raven Idle Left.ase",
        "1, 0, Raven Walking Right.ase, 4, Raven Idle Right.ase",
        "0, 1, Raven Walking Back.ase, 1, Raven Idle Back.ase",
        "0, -1, Raven Walking Front.ase, 4, Raven Idle.ase",
        "-1, 1, Raven Walking Left.ase, 4, Raven Idle Left.ase"
    })
    void decodesRavensAnimationForMovementInput(int dx, int dy, String walk, int walkFrames, String idle) throws IOException {
        var assets = GameAssets.load(Path.of(System.getProperty("dnd.assets")));
        var textures = assets.mobTextures();
        var player = new Player(1, 1, 3, 3, new GameTuning());
        assertEquals(Player.Animation.IDLE, player.animation());
        player.setMovementInput(dx, dy);
        assertRavenFrames(textures.get(player.animation().textureId()), walk, walkFrames);
        player.setMovementInput(0, 0);
        assertRavenFrames(textures.get(player.animation().textureId()), idle, 4);
    }

    /**
     * Verifies a Raven sprite's selected file, authored timing, and frame changes.
     *
     * <p>Compares two rasters for multi-frame sprites after verifying each frame's display duration.
     *
     * <p>Time: O(f + n) average and worst case for f frames and n compared pixels, excluding decoding.<br>
     * Space: O(n) for the compared rasters, plus decoded frames.
     */
    private static void assertRavenFrames(Path path, String filename, int frameCount) throws IOException {
        assertEquals(filename, path.getFileName().toString());
        var frames = AsepriteDecoder.decode(Files.readAllBytes(path), true).playback();
        assertEquals(frameCount, frames.size());
        for (var frame : frames) {
            assertEquals(100, frame.durationMillis());
        }
        if (frameCount > 1) {
            assertFalse(Arrays.equals(pixels(frames.getFirst().image()), pixels(frames.get(1).image())));
        }
    }

    /** Checks that ping-pong water playback reuses the decoded frames and visits each endpoint once per turn. */
    @Test
    void waterLoopReversesWithoutRepeatingTheEndFrames() throws IOException {
        var path = Path.of(System.getProperty("dnd.assets"), "textures", "terrain", "Water Block.ase");
        var sprite = AsepriteDecoder.decode(Files.readAllBytes(path), true);
        var source = sprite.frames();
        var loop = sprite.playback();
        assertEquals(source.size() * 2 - 2, loop.size());
        assertEquals(source, loop.subList(0, source.size()));
        assertSame(source.get(source.size() - 2), loop.get(source.size()));
        assertSame(source.get(1), loop.getLast());
    }

    /** Verifies that missing source bytes are reported as a decoding error. */
    @Test
    void rejectsTruncatedTexture() throws IOException {
        try (var source = fixture("Grass-Block.ase")) {
            byte[] bytes = source.readAllBytes();
            byte[] truncated = Arrays.copyOf(bytes, bytes.length - 1);
            assertThrows(IOException.class, () -> AsepriteDecoder.decode(truncated));
        }
    }

    /** Opens a classpath fixture or reports the missing resource by name. */
    private static InputStream fixture(String name) throws IOException {
        var stream = AsepriteDecoderTest.class.getResourceAsStream("/aseprite/" + name);
        if (stream == null) {
            throw new IOException("Missing Aseprite test fixture: " + name);
        }
        return stream;
    }

    /**
     * Copies image pixels into a packed ARGB array for comparison.
     *
     * <p>Reads the full raster in row order so test assertions can compare integer arrays.
     *
     * <p>Time: O(n) average and worst case for n pixels.<br>
     * Space: O(n) for the returned array.
     */
    private static int[] pixels(BufferedImage image) {
        int width = image.getWidth();
        return image.getRGB(0, 0, width, image.getHeight(), null, 0, width);
    }
}
