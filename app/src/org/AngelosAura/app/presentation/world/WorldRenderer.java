package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.game.GameSession.DroppedItem;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.mob.Cat;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;

public final class WorldRenderer implements Disposable {
    private static final float MOB_WIDTH_PIXELS = 32f;

    private final MapRenderer mapRenderer;
    private final Map<Class<? extends Mob>, Texture> mobTextures;
    private final ItemTextures itemTextures;
    private int terrainDrawCalls;
    private int droppedItemDrawCalls;
    private int mobDrawCalls;

    public WorldRenderer(
            Path mapPath, Path playerTexturePath, Path catTexturePath, ItemTextures itemTextures) {
        this.itemTextures = itemTextures;
        mapRenderer = new MapRenderer(mapPath);
        Texture playerTexture = null;
        try {
            playerTexture =
                    TextureAssets.load(Gdx.files.absolute(playerTexturePath.toString()), false);
            var catTexture =
                    playerTexturePath.equals(catTexturePath)
                            ? playerTexture
                            : TextureAssets.load(
                                    Gdx.files.absolute(catTexturePath.toString()), false);
            mobTextures = Map.of(Player.class, playerTexture, Cat.class, catTexture);
        } catch (RuntimeException exception) {
            if (playerTexture != null) {
                playerTexture.dispose();
            }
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

    public void render(
            WorldCamera camera,
            List<Mob> mobs,
            List<DroppedItem> droppedItems,
            float interpolationFraction) {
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
            Texture texture = mobTextures.get(mob.getClass());
            float height = width * texture.getHeight() / texture.getWidth();
            batch.draw(
                    texture,
                    mob.interpolatedX(interpolationFraction),
                    mob.interpolatedY(interpolationFraction),
                    width,
                    height);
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
