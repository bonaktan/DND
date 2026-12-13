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
import org.AngelosAura.app.game.PacmanRun;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;

/**
 * Shares actor, item, and maze terrain textures across the application.
 *
 * <p>Hash maps cache paths and explicit frame timelines on first use and retain the assets until disposal. Maze terrain uses a separate cache to keep
 * its sampling settings independent of actor and item artwork.
 *
 * <p>Time: O(1) average and O(n) worst-case cache lookup or resize for n artwork paths, plus loading on a miss.<br>
 * Space: O(n) cache entries, plus the loaded textures.
 */
public final class GameTextures implements Disposable {
    private final Map<String, ItemArtwork> artwork;
    private final Path experienceOrb;
    private final Path pacmanExitBlock;
    private final Path memoizationScroll;
    private final Map<Path, TextureAssets> textures = new HashMap<>();
    private final Map<List<TextureFrame>, TextureAssets> animations = new HashMap<>();
    private final Map<MazeTexture, TextureAssets> mazeTextures = new HashMap<>();

    /**
     * Identifies maze artwork by its normalized file path and GPU sampling settings.
     *
     * <p>Time: O(1) average and worst case to construct the key, plus path hashing and comparison during lookup.<br>
     * Space: O(1) for the key, plus the path.
     */
    private record MazeTexture(Path path, boolean mipMaps, TextureFilter min, TextureFilter mag) {}

    /**
     * Snapshots the item artwork registry.
     *
     * <p>Stores an immutable map by item ID so callers resolve both artwork variants from the same definition.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n items.<br>
     * Space: O(n) for the snapshot.
     */
    public GameTextures(Map<String, ItemArtwork> artwork, Path assetsRoot) {
        this.artwork = Map.copyOf(artwork);
        pacmanExitBlock = assetsRoot.resolve("textures/terrain/Wooden Wall.ase");
        experienceOrb = assetsRoot.resolve("drive-download-20261207T033226Z-1-001/exp orb.ase");
        memoizationScroll = assetsRoot.resolve("drive-download-20261207T033226Z-1-001/Scroll.ase");
    }

    /** Returns the shared orb sprite in O(1) average cache lookup time and O(1) space, plus loading on a miss. */
    public Texture experienceOrb() {
        return load(experienceOrb).current();
    }

    /**
     * Resolves the ground key sprite from the same item definition as its inventory icon.
     *
     * <p>Time: O(1) average and O(n) worst case for n item definitions and cache entries, plus loading on a miss.<br>
     * Space: O(1) lookup state, plus newly cached artwork.
     */
    public Texture pacmanKey() {
        return load(artworkFor(PacmanRun.KEY_ITEM_ID).dropped()).first();
    }

    /** Returns the existing wall tile for the center exit in O(1) average lookup time and space, plus loading on a miss. */
    public Texture pacmanExitBlock() {
        return load(pacmanExitBlock).first();
    }

    /** Returns the authored scroll in O(1) average cache lookup time and O(1) space, plus loading on a miss. */
    public Texture memoizationScroll() {
        return load(memoizationScroll).first();
    }

    /** Resolves the inventory artwork for the item and returns its current frame. */
    public Texture inventory(Item item) {
        return load(artworkFor(item.id()).inventory()).current();
    }

    /** Resolves the dropped artwork for the item and returns its current frame. */
    public Texture dropped(Item item) {
        return load(artworkFor(item.id()).dropped()).current();
    }

    /**
     * Binds the selected map's actor IDs to shared still or animated artwork.
     *
     * <p>Time: O(i + f) average and O(i² + f²) worst-case lookup for i IDs and f frame entries, plus decoding and uploads on misses.<br>
     * Space: O(i) for the returned bindings, plus newly cached assets.
     */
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
     *
     * <p>Time: O(1) average and O(n) worst case for n cached assets, plus path normalization and texture loading on a miss.<br>
     * Space: O(1) scratch, plus the normalized path and any newly cached artwork.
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
     *
     * <p>Time: O(1) average and O(n) worst case for n items with bounded ID lengths.<br>
     * Space: O(1) lookup state.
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
     *
     * <p>Time: O(1) average and O(n) worst-case hash lookup or resize for n cached paths, plus path hashing and loading on a miss.<br>
     * Space: O(n) entries for the cache, plus the owned textures.
     */
    private TextureAssets load(Path path) {
        return textures.computeIfAbsent(path, file -> TextureAssets.load(Gdx.files.absolute(file.toString()), false));
    }

    /**
     * Releases all cached actor, item, and maze terrain textures.
     *
     * <p>Iterates the hash map values, disposes each asset and its textures, then clears the cache.
     *
     * <p>Time: O(n) average and worst-case cache traversal for n table slots and entries, plus texture disposal.<br>
     * Space: O(1) extra traversal space.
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
