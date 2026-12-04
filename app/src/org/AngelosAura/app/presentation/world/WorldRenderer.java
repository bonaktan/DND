package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.game.GameSession.DroppedItem;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;

public final class WorldRenderer implements Disposable {
    private static final float MOB_WIDTH_PIXELS = 32f;

    private final MapRenderer mapRenderer;
    private final Map<String, Texture> mobTextures;
    private final ItemTextures itemTextures;
    private int terrainDrawCalls;
    private int droppedItemDrawCalls;
    private int mobDrawCalls;

    public WorldRenderer(Path mapPath, Map<String, Path> texturePaths, ItemTextures itemTextures) {
        this.itemTextures = itemTextures;
        mapRenderer = new MapRenderer(mapPath);
        var loaded = new HashMap<Path, Texture>();
        var byId = new HashMap<String, Texture>();
        try {
            texturePaths.forEach((id, path) ->
                    byId.put(
                            id,
                            loaded.computeIfAbsent(
                                    path,
                                    file ->
                                            TextureAssets.load(
                                                    Gdx.files.absolute(file.toString()), false))));
            mobTextures = Map.copyOf(byId);
        } catch (RuntimeException exception) {
            loaded.values().forEach(Texture::dispose);
            mapRenderer.dispose();
            throw exception;
        }
    }

    public int columns() {
        return mapRenderer.columns();
    }

    public int rows() {
        return mapRenderer.rows();
    }

    public void render(WorldCamera camera, List<Mob> mobs, List<DroppedItem> droppedItems) {
        int tileSize = mapRenderer.tileSize();
        var view = camera.apply(tileSize);
        ScreenUtils.clear(Color.BLACK);
        mapRenderer.render(view);

        var batch = mapRenderer.batch();
        terrainDrawCalls = batch.renderCalls;
        droppedItemDrawCalls = 0;
        if (!droppedItems.isEmpty()) {
            batch.begin();
            try {
                for (DroppedItem drop : droppedItems) {
                    Texture texture = itemTextures.dropped(drop.item());
                    float itemWidth = (float) texture.getWidth() / tileSize;
                    float itemHeight = (float) texture.getHeight() / tileSize;
                    batch.draw(
                            texture,
                            drop.x() + (1f - itemWidth) / 2f,
                            drop.y() + (1f - itemHeight) / 2f,
                            itemWidth,
                            itemHeight);
                }
            } finally {
                batch.end();
            }
            droppedItemDrawCalls = batch.renderCalls;
        }
        float width = MOB_WIDTH_PIXELS / tileSize;
        batch.begin();
        for (Mob mob : mobs) {
            Texture texture = mobTextures.get(mob.textureId());
            float height = width * texture.getHeight() / texture.getWidth();
            batch.draw(texture, mob.x(), mob.y(), width, height);
        }
        batch.end();
        mobDrawCalls = batch.renderCalls;
    }

    public int terrainDrawCalls() {
        return terrainDrawCalls;
    }

    public int droppedItemDrawCalls() {
        return droppedItemDrawCalls;
    }

    public int mobDrawCalls() {
        return mobDrawCalls;
    }

    @Override
    public void dispose() {
        mapRenderer.dispose();
        Set.copyOf(mobTextures.values()).forEach(Texture::dispose);
    }
}
