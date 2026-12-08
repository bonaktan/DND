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
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;

public final class TextureAssets implements Disposable {
    public record Frame(Texture texture, int durationMillis) {}

    private final Texture first;
    private final List<Frame> frames;
    private final List<Texture> owned;
    private final long loopDuration;
    private final long started = TimeUtils.nanoTime();

    private TextureAssets(Texture first, List<Frame> frames, List<Texture> owned) {
        this.first = first;
        this.frames = frames;
        this.owned = owned;
        loopDuration = frames.stream().mapToLong(Frame::durationMillis).sum();
    }

    public static TextureAssets load(FileHandle file, boolean mipMaps) {
        if (!isAseprite(file)) {
            var texture = new Texture(file, mipMaps);
            return new TextureAssets(texture, List.of(new Frame(texture, 1)), List.of(texture));
        }
        var sprite = decode(file, true);
        var textures = new HashMap<AsepriteDecoder.Frame, Texture>();
        try {
            for (var frame : sprite.frames()) {
                textures.put(frame, upload(frame.image(), mipMaps));
            }
            var frames =
                    sprite.playback().stream()
                            .map(frame -> new Frame(textures.get(frame), frame.durationMillis()))
                            .toList();
            return new TextureAssets(
                    textures.get(sprite.frames().getFirst()),
                    frames,
                    List.copyOf(textures.values()));
        } catch (RuntimeException exception) {
            textures.values().forEach(Texture::dispose);
            throw exception;
        }
    }

    public static TextureAssets load(List<TextureFrame> animation) {
        var textures = new HashMap<Path, Texture>();
        try {
            var frames =
                    animation.stream()
                            .map(frame ->
                                    new Frame(
                                            textures.computeIfAbsent(
                                                    frame.image(), TextureAssets::loadStill),
                                            frame.durationMillis()))
                            .toList();
            return new TextureAssets(
                    frames.getFirst().texture(), frames, List.copyOf(textures.values()));
        } catch (RuntimeException exception) {
            textures.values().forEach(Texture::dispose);
            throw exception;
        }
    }

    public Texture first() {
        return first;
    }

    public List<Frame> frames() {
        return frames;
    }

    public Texture current() {
        return at(TimeUtils.timeSinceNanos(started) / 1_000_000);
    }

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

    public void setFilter(TextureFilter min, TextureFilter mag) {
        owned.forEach(texture -> texture.setFilter(min, mag));
    }

    @Override
    public void dispose() {
        owned.forEach(Texture::dispose);
    }

    private static boolean isAseprite(FileHandle file) {
        String extension = file.extension();
        return extension.equalsIgnoreCase("ase") || extension.equalsIgnoreCase("aseprite");
    }

    private static Texture loadStill(Path path) {
        var file = Gdx.files.absolute(path.toString());
        if (isAseprite(file)) {
            return upload(decode(file, false).frames().getFirst().image(), false);
        }
        return new Texture(file);
    }

    private static AsepriteDecoder.Sprite decode(FileHandle file, boolean animate) {
        try {
            return AsepriteDecoder.decode(file.readBytes(), animate);
        } catch (IOException exception) {
            throw new GdxRuntimeException(
                    "Cannot decode " + file + ": " + exception.getMessage(), exception);
        }
    }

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
