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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class AsepriteDecoderTest {
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Dry-Grass-Path",
                "Dry-Path",
                "Grass-Block",
                "Oak-Door",
                "Water-Block",
                "Water-Grass-Block"
            })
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

    @Test
    void decodesInventorySpritesAtTheSameSize() throws IOException {
        var textures = Path.of(System.getProperty("dnd.assets"), "textures");
        var normal =
                AsepriteDecoder.decode(Files.readAllBytes(textures.resolve("ui/Inventory.ase")));
        var selected =
                AsepriteDecoder.decode(
                        Files.readAllBytes(textures.resolve("ui/Inventory-Selected.ase")));
        var necklace =
                AsepriteDecoder.decode(Files.readAllBytes(textures.resolve("items/Necklace.ase")));

        assertEquals(normal.getWidth(), selected.getWidth());
        assertEquals(normal.getHeight(), selected.getHeight());
        assertEquals(normal.getWidth(), necklace.getWidth());
        assertEquals(normal.getHeight(), necklace.getHeight());
    }

    @Test
    void decodesTheDroppedNecklaceSprite() throws IOException {
        var sprite =
                Path.of(
                        System.getProperty("dnd.assets"),
                        "textures",
                        "items",
                        "Necklace-Dropped.ase");
        AsepriteDecoder.decode(Files.readAllBytes(sprite));
    }

    @Test
    void decodesRavensIdleFramesWithTheirTiming() throws IOException {
        var path = Path.of(System.getProperty("dnd.assets"), "mobs", "Raven Idle.ase");
        var frames = AsepriteDecoder.decode(Files.readAllBytes(path), true).playback();
        assertEquals(4, frames.size());
        for (var frame : frames) {
            assertEquals(100, frame.durationMillis());
        }
        assertFalse(
                Arrays.equals(pixels(frames.getFirst().image()), pixels(frames.get(1).image())));
    }

    @Test
    void waterLoopReversesWithoutRepeatingTheEndFrames() throws IOException {
        var path =
                Path.of(System.getProperty("dnd.assets"), "textures", "terrain", "Water Block.ase");
        var sprite = AsepriteDecoder.decode(Files.readAllBytes(path), true);
        var source = sprite.frames();
        var loop = sprite.playback();
        assertEquals(source.size() * 2 - 2, loop.size());
        assertEquals(source, loop.subList(0, source.size()));
        assertSame(source.get(source.size() - 2), loop.get(source.size()));
        assertSame(source.get(1), loop.getLast());
    }

    @Test
    void rejectsTruncatedTexture() throws IOException {
        try (var source = fixture("Grass-Block.ase")) {
            byte[] bytes = source.readAllBytes();
            byte[] truncated = Arrays.copyOf(bytes, bytes.length - 1);
            assertThrows(IOException.class, () -> AsepriteDecoder.decode(truncated));
        }
    }

    private static InputStream fixture(String name) throws IOException {
        var stream = AsepriteDecoderTest.class.getResourceAsStream("/aseprite/" + name);
        if (stream == null) {
            throw new IOException("Missing Aseprite test fixture: " + name);
        }
        return stream;
    }

    private static int[] pixels(BufferedImage image) {
        int width = image.getWidth();
        return image.getRGB(0, 0, width, image.getHeight(), null, 0, width);
    }
}
