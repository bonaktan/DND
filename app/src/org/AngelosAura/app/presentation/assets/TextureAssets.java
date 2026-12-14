package org.AngelosAura.app.presentation.assets;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.badlogic.gdx.utils.TimeUtils;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;

/** Owns the GPU textures and playback order for a still image or a timed animation. */
public final class TextureAssets implements Disposable {
    /** Associates one uploaded texture with a display duration. */
    public record Frame(Texture texture, int durationMillis) {}

    private final Texture first;
    private final List<Frame> frames;
    private final List<Texture> owned;
    private final long loopDuration;
    private final float maxAspectRatio;
    private final long started = TimeUtils.nanoTime();

    /**
     * Initializes texture ownership and animation timing.
     *
     * <p>Keeps separate frame and ownership lists so frames can reuse uploaded textures. Computes the loop period and conservative sprite height
     * across all frames.
     *
     * <p>Time: O(n) average and worst case for n playback entries.<br>
     * Space: O(1) extra state beyond the supplied lists.
     */
    private TextureAssets(Texture first, List<Frame> frames, List<Texture> owned) {
        this.first = first;
        this.frames = frames;
        this.owned = owned;
        long duration = 0;
        float ratio = 0f;
        for (var frame : frames) {
            duration += frame.durationMillis();
            var texture = frame.texture();
            ratio = Math.max(ratio, (float) texture.getHeight() / texture.getWidth());
        }
        loopDuration = duration;
        maxAspectRatio = ratio;
    }

    /**
     * Loads a still image or full embedded animation into GPU textures.
     *
     * <p>Loads ordinary files as one texture. For Aseprite, decodes the frames, maps each to one upload, and builds playback order using those
     * textures.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n frames, plus decoding and uploads.<br>
     * Space: O(n) for frame and ownership data, plus source and texture storage.
     */
    public static TextureAssets load(FileHandle file, boolean mipMaps) {
        return load(file, mipMaps, null, Map.of());
    }

    /**
     * Loads an image or a timed sequence from an optional Aseprite tag with optional per-layer transparent RGB colors.
     *
     * <p>Time: O(n) average and O(n²) worst case for n frames, plus decoding and uploads.<br>
     * Space: O(n) for frame and ownership data, plus source and texture storage.
     */
    public static TextureAssets load(FileHandle file, boolean mipMaps, String tagName, Map<String, Integer> transparentColors) {
        if (tagName == null && transparentColors.isEmpty() && !isAseprite(file)) {
            var texture = new Texture(file, mipMaps);
            return new TextureAssets(texture, List.of(new Frame(texture, 1)), List.of(texture));
        }
        var sprite = decode(file, true, tagName, transparentColors);
        var textures = new HashMap<AsepriteDecoder.Frame, Texture>();
        try {
            for (var frame : sprite.frames()) {
                textures.put(frame, upload(frame.image(), mipMaps));
            }
            var frames = sprite.playback().stream().map(frame -> new Frame(textures.get(frame), frame.durationMillis())).toList();
            return new TextureAssets(textures.get(sprite.frames().getFirst()), frames, List.copyOf(textures.values()));
        } catch (RuntimeException exception) {
            textures.values().forEach(Texture::dispose);
            throw exception;
        }
    }

    /**
     * Loads the textures for an authored animation.
     *
     * <p>Walks the ordered frame list and uses a path-keyed hash map so repeated frame images share a GPU texture.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n entries, plus each distinct image load.<br>
     * Space: O(n) for lookup, ownership, and playback entries, plus texture storage.
     */
    public static TextureAssets load(List<TextureFrame> animation) {
        var textures = new HashMap<Path, Texture>();
        try {
            var frames =
                    animation.stream()
                            .map(frame -> new Frame(textures.computeIfAbsent(frame.image(), TextureAssets::loadStill), frame.durationMillis()))
                            .toList();
            return new TextureAssets(frames.getFirst().texture(), frames, List.copyOf(textures.values()));
        } catch (RuntimeException exception) {
            textures.values().forEach(Texture::dispose);
            throw exception;
        }
    }

    /** Returns the first authored texture, independent of playback direction. */
    public Texture first() {
        return first;
    }

    /** Returns the timed list in playback order. */
    public List<Frame> frames() {
        return frames;
    }

    /** Returns the highest height-to-width ratio across the playback frames. */
    public float maxAspectRatio() {
        return maxAspectRatio;
    }

    /**
     * Selects the current texture using the time elapsed since the asset was loaded.
     *
     * <p>Time: O(f) average and worst-case upper bound for f animation frames.<br>
     * Space: O(1) for the sampled time and frame.
     */
    public Texture current() {
        return current(TimeUtils.nanoTime());
    }

    /**
     * Selects a texture at a monotonic timestamp so several animations can be sampled together.
     *
     * <p>Time: O(f) average and worst-case upper bound for f animation frames.<br>
     * Space: O(1) for the elapsed time and frame.
     */
    public Texture current(long nowNanos) {
        return at((nowNanos - started) / 1_000_000);
    }

    /**
     * Samples a single playback from an elapsed time, holding the last frame after it ends.
     *
     * <p>Time: O(f) average and worst-case upper bound for f frames.<br>
     * Space: O(1) average and worst case.
     */
    public Texture onceAt(long elapsedMillis) {
        return at(Math.clamp(elapsedMillis, 0L, loopDuration - 1L));
    }

    /**
     * Selects the texture for a given elapsed time.
     *
     * <p>Wraps elapsed milliseconds into the loop period and linearly scans the frame durations until the offset falls within a frame.
     *
     * <p>Time: O(n) average and worst-case bound for n frames. Still images take O(1).<br>
     * Space: O(1) for the remaining offset.
     */
    private Texture at(long elapsedMillis) {
        if (frames.size() == 1) {
            return first;
        }
        long remaining = elapsedMillis % loopDuration;
        for (var frame : frames) {
            if (remaining < frame.durationMillis()) {
                return frame.texture();
            }
            remaining -= frame.durationMillis();
        }
        throw new IllegalStateException("Invalid animation duration");
    }

    /**
     * Applies the same filter to all owned textures.
     *
     * <p>Visits the ownership list so repeated playback frames share a single update.
     *
     * <p>Time: O(n) average and worst case for n owned textures, excluding driver work.<br>
     * Space: O(1) iteration state.
     */
    public void setFilter(TextureFilter min, TextureFilter mag) {
        owned.forEach(texture -> texture.setFilter(min, mag));
    }

    /**
     * Releases this asset's GPU textures.
     *
     * <p>Visits the ownership list once, so repeated playback frames share a single disposal.
     *
     * <p>Time: O(n) average and worst case for n owned textures, excluding driver work.<br>
     * Space: O(1) iteration state.
     */
    @Override
    public void dispose() {
        owned.forEach(Texture::dispose);
    }

    /** Recognizes the Aseprite extensions so the loader can choose the correct decoder. */
    private static boolean isAseprite(FileHandle file) {
        String extension = file.extension();
        return extension.equalsIgnoreCase("ase") || extension.equalsIgnoreCase("aseprite");
    }

    /** Uploads a single frame from the file for use in an authored animation. */
    private static Texture loadStill(Path path) {
        var file = Gdx.files.absolute(path.toString());
        if (isAseprite(file)) {
            return upload(decode(file, false, null, Map.of()).frames().getFirst().image(), false);
        }
        return new Texture(file);
    }

    /**
     * Reads and decodes an Aseprite file with file-specific error reporting.
     *
     * <p>Loads the file into a byte array for the decoder's bounded buffer slices.
     *
     * <p>Time: O(n) average and worst case to read n bytes, plus decoder work.<br>
     * Space: O(n) for the byte array, plus decoder storage.
     */
    private static AsepriteDecoder.Sprite decode(FileHandle file, boolean animate, String tagName, Map<String, Integer> transparentColors) {
        try {
            return AsepriteDecoder.decode(file.readBytes(), animate, tagName, transparentColors);
        } catch (IOException exception) {
            throw new GdxRuntimeException("Cannot decode " + file + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Uploads a decoded image as an RGBA texture.
     *
     * <p>Visits each raster pixel, unpacks ARGB into RGBA bytes in a temporary direct buffer, and frees the pixmap after upload.
     *
     * <p>Time: O(n) average and worst-case CPU conversion for n pixels.<br>
     * Space: O(n) for the upload buffer and texture.
     */
    private static Texture upload(BufferedImage image, boolean mipMaps) {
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
