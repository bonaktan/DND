package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.game.GameSession.DroppedItem;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.HealthBar;

public final class WorldRenderer implements Disposable {
    private static final float MOB_WIDTH_PIXELS = 32f;
    private static final float HEALTH_BAR_HEIGHT_PIXELS = 4f;
    private static final float HEALTH_BAR_GAP_PIXELS = 2f;

    private final MapRenderer mapRenderer;
    private final Map<String, Texture> mobTextures;
    private final ItemTextures itemTextures;
    private final ShapeRenderer healthBars;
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
            healthBars = new ShapeRenderer();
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

    public int tileSize() {
        return mapRenderer.tileSize();
    }

    public TileCollisions collisions() {
        return mapRenderer.collisions();
    }

    public void render(
            WorldCamera camera,
            List<Mob> mobs,
            List<DroppedItem> droppedItems,
            Mob controlledPlayer) {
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

        float barHeight = HEALTH_BAR_HEIGHT_PIXELS / tileSize;
        float barOffset = (HEALTH_BAR_HEIGHT_PIXELS + HEALTH_BAR_GAP_PIXELS) / tileSize;
        healthBars.setProjectionMatrix(view.combined);
        healthBars.begin(ShapeRenderer.ShapeType.Filled);
        for (Mob mob : mobs) {
            if (mob != controlledPlayer && mob.health() < Mob.Stats.DEFAULT.health()) {
                HealthBar.draw(healthBars, mob, mob.x(), mob.y() - barOffset, width, barHeight);
            }
        }
        healthBars.end();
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
        healthBars.dispose();
        mapRenderer.dispose();
        Set.copyOf(mobTextures.values()).forEach(Texture::dispose);
    }
}
