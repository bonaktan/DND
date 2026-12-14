package org.AngelosAura.app.presentation.assets;

import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.InflaterInputStream;

/**
 * Decodes still images and animations from supported Aseprite files.
 *
 * <p>Little-endian buffer slices bound reads to declared blocks. Growable lists preserve frame and layer order for compositing flat image layers.
 *
 * <p>Time: O(n) average and worst-case bound for scanning n chunk and tag entries, plus sorting, decoding, and compositing.<br>
 * Space: O(n) metadata for n parsed entries, plus the source buffer and pixel storage.
 */
final class AsepriteDecoder {
    private static final int HEADER_SIZE = 128;
    private static final int FRAME_HEADER_SIZE = 16;
    private static final int CHUNK_HEADER_SIZE = 6;
    private static final int MAX_PIXELS = 4096 * 4096;
    private static final long MAX_ANIMATION_PIXELS = 4L * MAX_PIXELS;

    /** Stores the metadata and optional transparent RGB color used to composite a layer. */
    private record Layer(boolean visible, boolean background, int type, int level, int blendMode, int opacity, int transparentRgb) {}

    /** Identifies the inclusive frame range and playback direction of an animation tag. */
    private record Tag(int from, int to, int direction) {}

    /** Pairs a cel's layer index with a slice of its authored data. */
    private record Cel(int layer, ByteBuffer data) {}

    /** Keeps a raw or compressed source buffer that linked cels can reuse. */
    private record CelImage(int type, ByteBuffer data) {}

    /** Pairs a composited canvas image with its display duration. */
    record Frame(BufferedImage image, int durationMillis) {}

    /** Holds decoded frames in file order and the direction of the full animation timeline. */
    record Sprite(List<Frame> frames, int direction) {
        /**
         * Produces frames in the timeline's playback order.
         *
         * <p>Forward uses the original list and reverse uses its reversed view. Ping-pong appends the reversed interior frames to a growable array so
         * each endpoint is shown once per turn.
         */
        List<Frame> playback() {
            if (direction == 0 || frames.size() == 1) {
                return frames;
            }
            var ordered = (direction & 1) == 0 ? frames : frames.reversed();
            if (direction == 1) {
                return ordered;
            }
            var loop = new ArrayList<>(ordered);
            loop.addAll(ordered.subList(1, ordered.size() - 1).reversed());
            return loop;
        }
    }

    /** Keeps the decoder as a collection of stateless operations. */
    private AsepriteDecoder() {}

    /** Decodes and returns the first composited frame for a still texture. */
    static BufferedImage decode(byte[] bytes) throws IOException {
        return decode(bytes, false).frames().getFirst().image();
    }

    /** Decodes the first frame or the full timeline from little-endian Aseprite data. */
    static Sprite decode(byte[] bytes, boolean animate) throws IOException {
        return decode(bytes, animate, null, Map.of());
    }

    /**
     * Decodes an Aseprite timeline with optional transparency overrides keyed by layer name.
     *
     * <p>Wraps the input without copying it and reports truncated reads as decoding errors. Time and space follow the frame decoder’s bounds.
     */
    static Sprite decode(byte[] bytes, boolean animate, String tagName, Map<String, Integer> transparentColors) throws IOException {
        try {
            return decode(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), animate, tagName, transparentColors);
        } catch (BufferUnderflowException exception) {
            throw new IOException("Truncated Aseprite data", exception);
        }
    }

    /**
     * Decodes the requested Aseprite frames from the source buffer.
     *
     * <p>Validates headers, visits bounded chunk slices, and uses growable lists for layers and frames. Each frame composites its cel list using
     * source data retained for linked cels.
     *
     * <p>Time: O(n) average and worst-case chunk dispatch and canvas allocation for n chunk and tag entries plus canvas pixels. Cel sorting and pixel
     * processing cost extra.<br>
     * Space: O(n) for retained images and metadata, excluding the existing input buffer.
     */
    private static Sprite decode(ByteBuffer file, boolean animate, String tagName, Map<String, Integer> transparentColors) throws IOException {
        require(file.remaining() >= HEADER_SIZE, "Truncated Aseprite header");
        require(file.getInt() == file.limit() && word(file) == 0xA5E0, "Invalid Aseprite header");
        int frameCount = word(file);
        require(frameCount > 0, "Aseprite image has no frames");
        int width = word(file);
        int height = word(file);
        int depth = word(file);
        boolean layerOpacityValid = (file.getInt() & 1) != 0;
        int defaultDuration = Math.max(1, word(file));
        require(depth == 32 || depth == 16 || depth == 8, "Unsupported Aseprite color depth");
        int transparentIndex = Byte.toUnsignedInt(file.get(28));
        int[] palette = depth == 8 ? new int[256] : null;
        boolean hasModernPalette = false;
        int framePixels = pixelCount(width, height);
        int framesToRead = animate ? frameCount : 1;
        require((long) framePixels * framesToRead <= MAX_ANIMATION_PIXELS, "Aseprite animation has too many pixels");

        file.position(HEADER_SIZE);
        List<Layer> layers = new ArrayList<>();
        List<Map<Integer, CelImage>> frameCels = new ArrayList<>();
        var frames = new ArrayList<Frame>();
        Tag tag = null;
        for (int i = 0; i < framesToRead; i++) {
            ByteBuffer frame = block(file, FRAME_HEADER_SIZE);
            require(word(frame) == 0xF1FA, "Invalid Aseprite frame header");
            int chunkCount = word(frame);
            int duration = word(frame);
            frame.position(12);
            int newChunkCount = frame.getInt();
            if (chunkCount == 0xFFFF && newChunkCount != 0) {
                chunkCount = newChunkCount;
            }
            require(chunkCount >= 0 && chunkCount <= frame.remaining() / CHUNK_HEADER_SIZE, "Invalid Aseprite chunk count");

            List<Cel> cels = new ArrayList<>();
            for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                ByteBuffer chunk = block(frame, CHUNK_HEADER_SIZE);
                switch (word(chunk)) {
                    case 0x2004 -> layers.add(readLayer(chunk, layerOpacityValid, transparentColors));
                    case 0x2005 -> cels.add(new Cel(word(chunk), chunk));
                    case 0x0004 -> {
                        if (palette != null && !hasModernPalette) readLegacyPalette(chunk, palette);
                    }
                    case 0x2018 -> {
                        if (animate && tag == null) tag = findTag(chunk, frameCount, tagName);
                    }
                    case 0x2019 -> {
                        if (palette != null) {
                            readPalette(chunk, palette);
                            hasModernPalette = true;
                        }
                    }
                    default -> {}
                }
            }
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            composite(image, layers, cels, frameCels, depth / 8, palette, transparentIndex);
            frames.add(new Frame(image, duration > 0 ? duration : defaultDuration));
        }
        if (tag == null) {
            require(tagName == null, "Missing Aseprite animation tag " + tagName);
            return new Sprite(List.copyOf(frames), 0);
        }
        return new Sprite(List.copyOf(frames.subList(tag.from(), tag.to() + 1)), tag.direction());
    }

    /**
     * Finds a named animation tag or the tag spanning the full timeline.
     *
     * <p>Time: O(n) average and worst case for n bytes of tag metadata.<br>
     * Space: O(n) average and worst case for the largest decoded tag name.
     */
    private static Tag findTag(ByteBuffer tags, int frameCount, String tagName) throws IOException {
        int count = word(tags);
        skip(tags, 8);
        for (int i = 0; i < count; i++) {
            int from = word(tags);
            int to = word(tags);
            int direction = tags.get() & 0xff;
            skip(tags, 12);
            int length = word(tags);
            boolean match = from == 0 && to == frameCount - 1;
            if (tagName == null) {
                skip(tags, length);
            } else {
                var name = new byte[length];
                tags.get(name);
                match = tagName.equals(new String(name, StandardCharsets.UTF_8));
            }
            if (match) {
                require(from <= to && to < frameCount && direction <= 3, "Invalid Aseprite animation tag");
                return new Tag(from, to, direction);
            }
        }
        return null;
    }

    /**
     * Applies the legacy RGB palette packets to the indexed color table.
     *
     * <p>Time: O(n) average and worst case for n packet and color records.<br>
     * Space: O(1) beyond the supplied table.
     */
    private static void readLegacyPalette(ByteBuffer data, int[] palette) throws IOException {
        int packets = word(data);
        int index = 0;
        for (int i = 0; i < packets; i++) {
            index += Byte.toUnsignedInt(data.get());
            int count = Byte.toUnsignedInt(data.get());
            if (count == 0) count = 256;
            require(index + count <= palette.length, "Invalid Aseprite palette packet");
            int end = index + count;
            while (index < end) {
                palette[index++] =
                        0xff000000 | Byte.toUnsignedInt(data.get()) << 16 | Byte.toUnsignedInt(data.get()) << 8 | Byte.toUnsignedInt(data.get());
            }
        }
    }

    /**
     * Applies the modern RGBA palette entries to the indexed color table.
     *
     * <p>Time: O(n) average and worst case for n color records.<br>
     * Space: O(1) beyond the supplied table.
     */
    private static void readPalette(ByteBuffer data, int[] palette) throws IOException {
        int size = data.getInt();
        int first = data.getInt();
        int last = data.getInt();
        require(first >= 0 && first <= last && last < size && size <= palette.length, "Invalid Aseprite palette range");
        skip(data, 8);
        for (int index = first; index <= last; index++) {
            int flags = word(data);
            palette[index] = Integer.rotateRight(Integer.reverseBytes(data.getInt()), 8);
            if ((flags & 1) != 0) skip(data, word(data));
        }
    }

    /**
     * Composites the visible cels onto a frame's canvas.
     *
     * <p>Stable-sorts the growable cel list by layer and looks up linked image sources in a per-frame hash map before applying source-over alpha.
     *
     * <p>Time: Typically linearithmic for sorting n unordered cels and O(n) for already ordered cels. O(n^2) bounds average and worst-case metadata
     * work including hash collisions. Pixel work scales with the decoded and drawn area.<br>
     * Space: O(n) cel metadata and sort scratch, plus image buffers.
     */
    private static void composite(
            BufferedImage image,
            List<Layer> layers,
            List<Cel> cels,
            List<Map<Integer, CelImage>> frameCels,
            int bytesPerPixel,
            int[] palette,
            int transparentIndex)
            throws IOException {
        var imageCels = new HashMap<Integer, CelImage>();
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
                require(layer.type() == 0 && layer.blendMode() == 0, "Aseprite textures require normal image layers");
                ByteBuffer data = cel.data();
                int x = data.getShort();
                int y = data.getShort();
                float opacity = (data.get() & 0xff) * layer.opacity() / (255f * 255f);
                int type = word(data);
                require(data.getShort() == 0, "Aseprite cel z-index is unsupported");
                skip(data, 5);
                CelImage source;
                if (type == 1) {
                    int sourceFrame = word(data);
                    require(sourceFrame < frameCels.size(), "Invalid Aseprite linked cel frame");
                    source = frameCels.get(sourceFrame).get(cel.layer());
                    require(source != null, "Aseprite linked cel references a missing cel");
                } else {
                    // Retain the source bytes so linked cels can reuse them without retaining
                    // images.
                    source = new CelImage(type, data);
                }
                imageCels.put(cel.layer(), source);
                graphics.setComposite(AlphaComposite.SrcOver.derive(opacity));
                var pixels = source.data().duplicate().order(ByteOrder.LITTLE_ENDIAN);
                int layerTransparentIndex = layer.background() ? -1 : transparentIndex;
                var celImage = readCel(pixels, source.type(), bytesPerPixel, palette, layerTransparentIndex, layer.transparentRgb());
                graphics.drawImage(celImage, x, y, null);
            }
        } finally {
            graphics.dispose();
        }
        frameCels.add(imageCels);
    }

    /**
     * Reads the metadata needed to validate a layer and blend its visible cels.
     *
     * <p>Looks up an optional transparent color by the layer’s authored name.
     *
     * <p>Time: O(n) average and O(n + m) worst case for n name bytes and m overrides.<br>
     * Space: O(n) average and worst case for the decoded name.
     */
    private static Layer readLayer(ByteBuffer data, boolean opacityValid, Map<String, Integer> transparentColors) {
        int flags = word(data);
        int type = word(data);
        int level = word(data);
        data.getInt(); // Default layer dimensions are unused.
        int blendMode = word(data);
        int opacity = data.get() & 0xff;
        int transparentRgb = -1;
        if (!transparentColors.isEmpty()) {
            skip(data, 3);
            var name = new byte[word(data)];
            data.get(name);
            transparentRgb = transparentColors.getOrDefault(new String(name, StandardCharsets.UTF_8), -1);
        }
        return new Layer((flags & 1) != 0, (flags & 8) != 0, type, level, blendMode, opacityValid ? opacity : 255, transparentRgb);
    }

    /**
     * Converts raw or zlib-compressed cel pixels to an ARGB image.
     *
     * <p>Packs RGBA, grayscale-alpha, or palette samples into an integer array. Clears opacity on matching RGB pixels before compositing the cel.
     *
     * <p>Time: O(n) average and worst case for n input bytes and decoded pixels combined.<br>
     * Space: O(n) for the decoded bytes, packed array, and image.
     */
    private static BufferedImage readCel(ByteBuffer data, int type, int bytesPerPixel, int[] palette, int transparentIndex, int transparentRgb)
            throws IOException {
        require(type == 0 || type == 2, "Unsupported Aseprite cel type " + type);
        int width = word(data);
        int height = word(data);
        int count = pixelCount(width, height);
        int expectedBytes = count * bytesPerPixel;
        byte[] pixels;
        if (type == 2) {
            try (var stream =
                    new InflaterInputStream(new ByteArrayInputStream(data.array(), data.arrayOffset() + data.position(), data.remaining()))) {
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
            int sample = Byte.toUnsignedInt(pixels[offset++]);
            if (palette != null) {
                argb[i] = sample == transparentIndex ? 0 : palette[sample];
            } else {
                int green = bytesPerPixel == 4 ? Byte.toUnsignedInt(pixels[offset++]) : sample;
                int blue = bytesPerPixel == 4 ? Byte.toUnsignedInt(pixels[offset++]) : sample;
                int alpha = Byte.toUnsignedInt(pixels[offset++]);
                argb[i] = (alpha << 24) | (sample << 16) | (green << 8) | blue;
            }
        }
        if (transparentRgb >= 0) {
            for (int i = 0; i < count; i++) {
                if ((argb[i] & 0xffffff) == transparentRgb) argb[i] = 0;
            }
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        return image;
    }

    /**
     * Opens a bounded view of the next Aseprite binary block.
     *
     * <p>Checks its declared size, returns a little-endian ByteBuffer slice over the existing bytes, and advances the parent past the block.
     */
    private static ByteBuffer block(ByteBuffer input, int headerSize) throws IOException {
        int start = input.position();
        int size = input.getInt();
        require(size >= headerSize && size <= input.limit() - start, "Invalid Aseprite block size");
        ByteBuffer result = input.slice(start, size).order(ByteOrder.LITTLE_ENDIAN);
        result.position(Integer.BYTES);
        input.position(start + size);
        return result;
    }

    /** Checks image dimensions and the pixel limit before allocating a raster. */
    private static int pixelCount(int width, int height) throws IOException {
        require(width > 0 && height > 0 && (long) width * height <= MAX_PIXELS, "Invalid Aseprite image dimensions");
        return width * height;
    }

    /** Reads an unsigned 16-bit word from the current position. */
    private static int word(ByteBuffer input) {
        return Short.toUnsignedInt(input.getShort());
    }

    /** Advances over unused bytes while preserving truncation checks. */
    private static void skip(ByteBuffer input, int size) {
        if (input.remaining() < size) {
            throw new BufferUnderflowException();
        }
        input.position(input.position() + size);
    }

    /** Reports malformed or unsupported input as a decoding error. */
    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }
}
