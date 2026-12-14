package org.AngelosAura.app.presentation.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies still-image decoding, playback order, and malformed input using test fixtures. */
final class AsepriteDecoderTest {
    /**
     * Checks the decoder's output against a known PNG export.
     *
     * <p>Scans both rasters by row to compare alpha and fully opaque colors at each coordinate.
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

    /**
     * Checks that ping-pong playback reuses frames and visits each endpoint once per turn.
     *
     * <p>Uses four distinct frame objects with a shared image and compares the playback sequence by identity.
     */
    @Test
    void pingPongPlaybackReversesWithoutRepeatingTheEndpoints() throws IOException {
        try (var input = fixture("Grass-Block.png")) {
            var image = ImageIO.read(input);
            var first = new AsepriteDecoder.Frame(image, 10);
            var second = new AsepriteDecoder.Frame(image, 20);
            var third = new AsepriteDecoder.Frame(image, 30);
            var last = new AsepriteDecoder.Frame(image, 40);
            // Aseprite animation direction 2 denotes forward ping-pong.
            var sprite = new AsepriteDecoder.Sprite(List.of(first, second, third, last), 2);
            var expected = List.of(first, second, third, last, third, second);
            var playback = sprite.playback();

            assertEquals(expected.size(), playback.size());
            for (int i = 0; i < expected.size(); i++) {
                assertSame(expected.get(i), playback.get(i));
            }
        }
    }

    /**
     * Checks that a transparent color applies only to the named layer and preserves its other colors.
     *
     * <p>Compares every pixel in the existing single-layer fixture across the original and keyed decodes. Time: O(n) average and worst case for n
     * pixels, plus decoding.<br>
     * Space: O(n) for the decoded images and pixel arrays.
     */
    @Test
    void clearsMatchingPixelsOnlyOnTheNamedLayer() throws IOException {
        try (var input = fixture("Grass-Block.ase")) {
            byte[] bytes = input.readAllBytes();
            var source = AsepriteDecoder.decode(bytes);
            int width = source.getWidth();
            int height = source.getHeight();
            int[] original = source.getRGB(0, 0, width, height, null, 0, width);
            int color = Arrays.stream(original).filter(pixel -> (pixel >>> 24) == 255).findFirst().orElseThrow() & 0xffffff;
            var keyed = AsepriteDecoder.decode(bytes, false, null, Map.of("Layer 1", color)).frames().getFirst().image();
            var unmatched = AsepriteDecoder.decode(bytes, false, null, Map.of("Other layer", color)).frames().getFirst().image();
            int[] actual = keyed.getRGB(0, 0, width, height, null, 0, width);
            int[] untouched = unmatched.getRGB(0, 0, width, height, null, 0, width);
            int cleared = 0;
            for (int i = 0; i < original.length; i++) {
                boolean matches = (original[i] & 0xffffff) == color;
                assertEquals(matches ? 0 : original[i], actual[i]);
                assertEquals(original[i], untouched[i]);
                if (matches && original[i] != 0) cleared++;
            }
            assertTrue(cleared > 0 && Arrays.stream(actual).anyMatch(pixel -> pixel != 0));
        }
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
}
