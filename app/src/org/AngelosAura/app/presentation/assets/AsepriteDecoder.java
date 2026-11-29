package org.AngelosAura.app.presentation.assets;

import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.InflaterInputStream;

final class AsepriteDecoder {
    private static final int HEADER_SIZE = 128;
    private static final int FRAME_HEADER_SIZE = 16;
    private static final int CHUNK_HEADER_SIZE = 6;
    private static final int MAX_PIXELS = 4096 * 4096;

    private record Layer(boolean visible, int type, int level, int blendMode, int opacity) {}

    private record Cel(int layer, ByteBuffer data) {}

    private AsepriteDecoder() {}

    static BufferedImage decode(byte[] bytes) throws IOException {
        try {
            return decode(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
        } catch (BufferUnderflowException exception) {
            throw new IOException("Truncated Aseprite data", exception);
        }
    }

    private static BufferedImage decode(ByteBuffer file) throws IOException {
        require(file.remaining() >= HEADER_SIZE, "Truncated Aseprite header");
        require(file.getInt() == file.limit() && word(file) == 0xA5E0, "Invalid Aseprite header");
        require(word(file) > 0, "Aseprite image has no frames");
        int width = word(file);
        int height = word(file);
        int depth = word(file);
        boolean layerOpacityValid = (file.getInt() & 1) != 0;
        require(depth == 32 || depth == 16, "Aseprite texture must use RGB or grayscale");
        pixelCount(width, height);

        // shortcut: a Texture uses the first frame, add frame decoding when animations need it.
        file.position(HEADER_SIZE);
        ByteBuffer frame = block(file, FRAME_HEADER_SIZE);
        require(word(frame) == 0xF1FA, "Invalid Aseprite frame header");
        int chunkCount = word(frame);
        frame.position(12);
        int newChunkCount = frame.getInt();
        if (chunkCount == 0xFFFF && newChunkCount != 0) {
            chunkCount = newChunkCount;
        }
        require(
                chunkCount >= 0 && chunkCount <= frame.remaining() / CHUNK_HEADER_SIZE,
                "Invalid Aseprite chunk count");

        List<Layer> layers = new ArrayList<>();
        List<Cel> cels = new ArrayList<>();
        for (int i = 0; i < chunkCount; i++) {
            ByteBuffer chunk = block(frame, CHUNK_HEADER_SIZE);
            switch (word(chunk)) {
                case 0x2004 -> layers.add(readLayer(chunk, layerOpacityValid));
                case 0x2005 -> cels.add(new Cel(word(chunk), chunk));
                default -> {}
            }
        }

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try {
            cels.sort(Comparator.comparingInt(Cel::layer));
            for (Cel cel : cels) {
                require(cel.layer() < layers.size(), "Aseprite cel references a missing layer");
                Layer layer = layers.get(cel.layer());
                // shortcut: support flat normal layers, add group and blend rendering as needed.
                require(layer.level() == 0, "Aseprite layer groups are unsupported");
                if (!layer.visible()) {
                    continue;
                }
                require(
                        layer.type() == 0 && layer.blendMode() == 0,
                        "Aseprite textures require normal image layers");
                ByteBuffer data = cel.data();
                int x = data.getShort();
                int y = data.getShort();
                float opacity = (data.get() & 0xff) * layer.opacity() / (255f * 255f);
                int type = word(data);
                require(data.getShort() == 0, "Aseprite cel z-index is unsupported");
                require(data.remaining() >= 5, "Truncated Aseprite cel");
                data.position(data.position() + 5);
                graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
                graphics.drawImage(readCel(data, type, depth / 8), x, y, null);
            }
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static Layer readLayer(ByteBuffer data, boolean opacityValid) {
        int flags = word(data);
        int type = word(data);
        int level = word(data);
        data.getInt(); // Default layer dimensions are unused.
        int blendMode = word(data);
        int opacity = data.get() & 0xff;
        return new Layer((flags & 1) != 0, type, level, blendMode, opacityValid ? opacity : 255);
    }

    private static BufferedImage readCel(ByteBuffer data, int type, int bytesPerPixel)
            throws IOException {
        require(type == 0 || type == 2, "Unsupported Aseprite cel type " + type);
        int width = word(data);
        int height = word(data);
        int count = pixelCount(width, height);
        int expectedBytes = count * bytesPerPixel;
        byte[] pixels;
        if (type == 2) {
            try (var stream =
                    new InflaterInputStream(
                            new ByteArrayInputStream(
                                    data.array(),
                                    data.arrayOffset() + data.position(),
                                    data.remaining()))) {
                pixels = stream.readNBytes(expectedBytes + 1);
            }
        } else {
            require(data.remaining() == expectedBytes, "Invalid Aseprite cel pixel data length");
            pixels = new byte[expectedBytes];
            data.get(pixels);
        }
        require(pixels.length == expectedBytes, "Invalid Aseprite cel pixel data length");

        int[] argb = new int[count];
        for (int i = 0, offset = 0; i < count; i++) {
            int red = pixels[offset++] & 0xff;
            int green = bytesPerPixel == 4 ? pixels[offset++] & 0xff : red;
            int blue = bytesPerPixel == 4 ? pixels[offset++] & 0xff : red;
            int alpha = pixels[offset++] & 0xff;
            argb[i] = (alpha << 24) | (red << 16) | (green << 8) | blue;
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        return image;
    }

    private static ByteBuffer block(ByteBuffer input, int headerSize) throws IOException {
        int start = input.position();
        int size = input.getInt();
        require(size >= headerSize && size <= input.limit() - start, "Invalid Aseprite block size");
        ByteBuffer result = input.slice(start, size).order(ByteOrder.LITTLE_ENDIAN);
        result.position(Integer.BYTES);
        input.position(start + size);
        return result;
    }

    private static int pixelCount(int width, int height) throws IOException {
        require(
                width > 0 && height > 0 && (long) width * height <= MAX_PIXELS,
                "Invalid Aseprite image dimensions");
        return width * height;
    }

    private static int word(ByteBuffer input) {
        return Short.toUnsignedInt(input.getShort());
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }
}
