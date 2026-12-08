package org.AngelosAura.app.presentation.assets;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.content.GameAssets.ItemArtwork;

public final class ItemTextures implements Disposable {
    private final Map<String, ItemArtwork> artwork;
    private final Map<Path, TextureAssets> textures = new HashMap<>();

    public ItemTextures(Map<String, ItemArtwork> artwork) {
        this.artwork = Map.copyOf(artwork);
    }

    public Texture inventory(Item item) {
        return load(artworkFor(item).inventory()).current();
    }

    public Texture dropped(Item item) {
        return load(artworkFor(item).dropped()).current();
    }

    private ItemArtwork artworkFor(Item item) {
        ItemArtwork definition = artwork.get(item.id());
        if (definition == null) {
            throw new IllegalArgumentException("Unknown item ID '" + item.id() + "'");
        }
        return definition;
    }

    private TextureAssets load(Path path) {
        return textures.computeIfAbsent(
                path, file -> TextureAssets.load(Gdx.files.absolute(file.toString()), false));
    }

    @Override
    public void dispose() {
        textures.values().forEach(TextureAssets::dispose);
        textures.clear();
    }
}
