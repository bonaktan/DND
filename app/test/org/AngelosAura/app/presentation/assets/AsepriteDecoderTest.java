package org.AngelosAura.app.presentation.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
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
}
