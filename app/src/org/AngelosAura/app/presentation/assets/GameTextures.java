package org.AngelosAura.app.presentation.assets;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;
import org.AngelosAura.app.game.map.pacman.PacmanRun;

/**
 * Shares actor, item, and maze terrain textures across the application.
 *
 * <p>Hash maps cache paths and explicit frame timelines on first use and retain the assets until disposal. Maze terrain uses a separate cache to keep
 * its sampling settings independent of actor and item artwork.
 */
public final class GameTextures implements Disposable {
    private final Map<String, ItemArtwork> artwork;
    private final Path experienceOrb;
    private final Path pacmanExitBlock;
    private final Path memoizationScroll;
    private final Path memoizationPaper;
    private final Path memoizationCalculator;
    private final Map<Path, TextureAssets> textures = new HashMap<>();
    private final Map<List<TextureFrame>, TextureAssets> animations = new HashMap<>();
    private final Map<MazeTexture, TextureAssets> mazeTextures = new HashMap<>();

    /** Identifies maze artwork by its normalized file path and GPU sampling settings. */
    private record MazeTexture(Path path, boolean mipMaps, TextureFilter min, TextureFilter mag) {}

    /**
     * Snapshots the item artwork registry.
     *
     * <p>Stores an immutable map by item ID so callers resolve both artwork variants from the same definition. Time: O(n) average and O(n²) worst
     * case for n item definitions.<br>
     * Space: O(n) average and worst case.
     */
    public GameTextures(Map<String, ItemArtwork> artwork, Path assetsRoot) {
        this.artwork = Map.copyOf(artwork);
        pacmanExitBlock = assetsRoot.resolve("textures/scenery/dungeon/wooden-wall.ase");
        experienceOrb = assetsRoot.resolve("textures/items/experience-orb.ase");
        memoizationScroll = assetsRoot.resolve("textures/ui/memoization/scroll.ase");
        memoizationPaper = assetsRoot.resolve("textures/ui/memoization/paper.ase");
        memoizationCalculator = assetsRoot.resolve("textures/ui/memoization/calculator.ase");
    }

    /** Returns the shared orb sprite. */
    public Texture experienceOrb() {
        return load(experienceOrb).current();
    }

    /** Resolves the ground key sprite from the same item definition as its inventory icon. */
    public Texture pacmanKey() {
        return load(artworkFor(PacmanRun.KEY_ITEM_ID).dropped()).first();
    }

    /** Returns the existing wall tile for the center exit. */
    public Texture pacmanExitBlock() {
        return load(pacmanExitBlock).first();
    }

    /** Returns the authored scroll. */
    public Texture memoizationScroll() {
        return load(memoizationScroll).first();
    }

    /**
     * Returns the authored paper, loading it once on demand.
     *
     * <p>Time: O(1) average and O(n) worst case for n cached paths, plus first-use decoding.<br>
     * Space: O(p) average and worst case for p pixels on first use.
     */
    public Texture memoizationPaper() {
        return load(memoizationPaper).first();
    }

    /**
     * Returns the authored calculator, loading it once on demand.
     *
     * <p>Time: O(1) average and O(n) worst case for n cached paths, plus first-use decoding.<br>
     * Space: O(p) average and worst case for p pixels on first use.
     */
    public Texture memoizationCalculator() {
        return load(memoizationCalculator).first();
    }

    /** Resolves the inventory artwork for the item and returns its current frame. */
    public Texture inventory(Item item) {
        return load(artworkFor(item.id()).inventory()).current();
    }

    /** Resolves the dropped artwork for the item and returns its current frame. */
    public Texture dropped(Item item) {
        return load(artworkFor(item.id()).dropped()).current();
    }

    /** Binds the selected map's actor IDs to shared still or animated artwork. */
    public Map<String, TextureAssets> mobs(Map<String, Path> paths, Map<String, List<TextureFrame>> timelines) {
        var mobs = new HashMap<String, TextureAssets>();
        paths.forEach((id, path) -> {
            var frames = timelines.getOrDefault(id, List.of());
            mobs.put(id, frames.isEmpty() ? load(path) : animations.computeIfAbsent(frames, TextureAssets::load));
        });
        return Map.copyOf(mobs);
    }

    /**
     * Returns maze terrain artwork borrowed by every layout that uses the same file and sampling settings.
     *
     * <p>Normalizes relative path segments before looking up the asset and caches only fully loaded and filtered textures.
     */
    public TextureAssets mazeTerrain(FileHandle file, boolean mipMaps, TextureFilter min, TextureFilter mag) {
        var key = new MazeTexture(file.file().toPath().toAbsolutePath().normalize(), mipMaps, min, mag);
        return mazeTextures.computeIfAbsent(
                key,
                settings -> {
                    var asset = TextureAssets.load(file, settings.mipMaps());
                    try {
                        asset.setFilter(settings.min(), settings.mag());
                        return asset;
                    } catch (RuntimeException exception) {
                        asset.dispose();
                        throw exception;
                    }
                });
    }

    /**
     * Finds the artwork definition for an item ID.
     *
     * <p>Looks up the ID in the immutable hash map and reports missing definitions.
     */
    private ItemArtwork artworkFor(String id) {
        ItemArtwork definition = artwork.get(id);
        if (definition == null) {
            throw new IllegalArgumentException("Unknown item ID '" + id + "'");
        }
        return definition;
    }

    /**
     * Loads a texture asset on first use and reuses it by path.
     *
     * <p>Uses a hash map to share assets when several item definitions or renderers reference the same artwork path.
     */
    private TextureAssets load(Path path) {
        return textures.computeIfAbsent(path, file -> TextureAssets.load(Gdx.files.absolute(file.toString()), false));
    }

    /**
     * Releases all cached actor, item, and maze terrain textures.
     *
     * <p>Iterates the hash map values, disposes each asset and its textures, then clears the cache.
     */
    @Override
    public void dispose() {
        textures.values().forEach(TextureAssets::dispose);
        animations.values().forEach(TextureAssets::dispose);
        mazeTextures.values().forEach(TextureAssets::dispose);
        textures.clear();
        animations.clear();
        mazeTextures.clear();
    }
}
