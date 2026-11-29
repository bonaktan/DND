package org.AngelosAura.app.presentation.assets;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.GdxRuntimeException;
import java.awt.image.BufferedImage;
import java.io.IOException;

public final class TextureAssets {
    private TextureAssets() {}

    public static Texture load(FileHandle file, boolean mipMaps) {
        String extension = file.extension();
        if (!extension.equalsIgnoreCase("ase") && !extension.equalsIgnoreCase("aseprite")) {
            return new Texture(file, mipMaps);
        }

        BufferedImage image;
        try {
            image = AsepriteDecoder.decode(file.readBytes());
        } catch (IOException exception) {
            throw new GdxRuntimeException(
                    "Cannot decode " + file + ": " + exception.getMessage(), exception);
        }

        Pixmap pixmap = new Pixmap(image.getWidth(), image.getHeight(), Pixmap.Format.RGBA8888);
        try {
            var pixels = pixmap.getPixels();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getRGB(x, y);
                    pixels.put((byte) (argb >>> 16));
                    pixels.put((byte) (argb >>> 8));
                    pixels.put((byte) argb);
                    pixels.put((byte) (argb >>> 24));
                }
            }
            pixels.rewind();
            return new Texture(pixmap, mipMaps);
        } finally {
            pixmap.dispose();
        }
    }
}
