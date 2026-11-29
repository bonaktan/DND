package org.AngelosAura.app.presentation.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class AsepriteDecoderTest {
    private static final Path TEXTURES = Path.of(System.getProperty("dnd.assets"), "textures");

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
        var decoded = AsepriteDecoder.decode(Files.readAllBytes(TEXTURES.resolve(name + ".ase")));
        var exported = ImageIO.read(TEXTURES.resolve(name + ".png").toFile());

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

    @Test
    void rejectsTruncatedTexture() throws IOException {
        byte[] bytes = Files.readAllBytes(TEXTURES.resolve("Grass-Block.ase"));
        byte[] truncated = Arrays.copyOf(bytes, bytes.length - 1);
        assertThrows(IOException.class, () -> AsepriteDecoder.decode(truncated));
    }
}
