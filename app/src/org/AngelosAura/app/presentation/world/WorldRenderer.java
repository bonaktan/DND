package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.AngelosAura.app.game.GameSession.DroppedItem;
import org.AngelosAura.app.game.GameSession.SwordSwing;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.TileCollisions;
import org.AngelosAura.app.game.content.GameAssets.TextureFrame;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;
import org.AngelosAura.app.presentation.assets.ItemTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.HealthBar;

/** Renders the map, drops, depth-ordered scenery and mobs, and world health indicators using the simulation's current snapshot. */
public final class WorldRenderer implements Disposable {
    private static final float HEALTH_BAR_HEIGHT_PIXELS = 4f;
    private static final float HEALTH_BAR_GAP_PIXELS = 2f;
    private static final Comparator<Mob> BACK_TO_FRONT = Comparator.comparingDouble(Mob::y).reversed();

    private final MapRenderer mapRenderer;
    private final Map<String, TextureAssets> mobTextures;
    private final ItemTextures itemTextures;
    private final ShapeRenderer shapes;
    private final Minimap minimap = new Minimap();
    private final List<Mob> orderedMobs = new ArrayList<>();
    private int terrainDrawCalls;
    private int droppedItemDrawCalls;
    private int mobDrawCalls;

    /** Loads an authored map and prepares its world renderer. */
    public WorldRenderer(Path mapPath, Map<String, Path> texturePaths, Map<String, List<TextureFrame>> mobAnimations, ItemTextures itemTextures) {
        this(new MapRenderer(mapPath), texturePaths, mobAnimations, itemTextures);
    }

    /**
     * Takes ownership of the prepared map renderer and loads mob artwork.
     *
     * <p>Two hash maps deduplicate still textures by path and index the final assets by mob ID. Authored animations use their explicit frame lists.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n mob definitions, plus map and texture loading.<br>
     * Space: O(n) for the lookup maps, plus loaded resources.
     */
    public WorldRenderer(
            MapRenderer mapRenderer, Map<String, Path> texturePaths, Map<String, List<TextureFrame>> mobAnimations, ItemTextures itemTextures) {
        this.itemTextures = itemTextures;
        this.mapRenderer = mapRenderer;
        var loaded = new HashMap<Path, TextureAssets>();
        var byId = new HashMap<String, TextureAssets>();
        try {
            texturePaths.forEach((id, path) -> {
                var frames = mobAnimations.getOrDefault(id, List.of());
                var texture =
                        frames.isEmpty()
                                ? loaded.computeIfAbsent(path, file -> TextureAssets.load(Gdx.files.absolute(file.toString()), false))
                                : TextureAssets.load(frames);
                byId.put(id, texture);
            });
            mobTextures = Map.copyOf(byId);
            shapes = new ShapeRenderer();
        } catch (RuntimeException exception) {
            Set.copyOf(byId.values()).forEach(TextureAssets::dispose);
            mapRenderer.dispose();
            throw exception;
        }
    }

    /** Returns the map width in tiles for simulation and camera setup. */
    public int columns() {
        return mapRenderer.columns();
    }

    /** Returns the map height in tiles for simulation and camera setup. */
    public int rows() {
        return mapRenderer.rows();
    }

    /** Returns the pixel-to-world scale denominator of the map. */
    public int tileSize() {
        return mapRenderer.tileSize();
    }

    /** Builds the collision geometry for this renderer's map. */
    public TileCollisions collisions() {
        return mapRenderer.collisions();
    }

    /**
     * Renders the current world state in visual depth order.
     *
     * <p>Draws the background and drops, stable-sorts a reusable mob array by descending Y, then merges it with the preordered visible scenery list.
     * This allows scenery and actors to occlude each other. For the player, uses the directional walk or idle artwork when available.
     *
     * <p>Time: O(n) average and worst-case merge and traversal for n mobs, drops, and scenery layers. The mob sort is typically linearithmic on
     * unordered input, with O(n^2) a bound for average and worst-case sorting. Drawing and texture selection cost extra.<br>
     * Space: O(n) for the reused lists and sorting scratch.
     */
    public void render(WorldCamera camera, List<Mob> mobs, List<DroppedItem> droppedItems, Mob controlledPlayer, SwordSwing swordSwing) {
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
                    batch.draw(texture, drop.x() + (1f - itemWidth) / 2f, drop.y() + (1f - itemHeight) / 2f, itemWidth, itemHeight);
                }
            } finally {
                batch.end();
            }
            droppedItemDrawCalls = batch.renderCalls;
        }
        float width = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        orderedMobs.clear();
        for (Mob mob : mobs) {
            orderedMobs.add(mob);
        }
        orderedMobs.sort(BACK_TO_FRONT);
        var depthLayers = mapRenderer.visibleDepthLayers();
        int nextLayer = 0;
        mobDrawCalls = 0;
        batch.begin();
        for (Mob mob : orderedMobs) {
            // Draw scenery first at equal depths so the mob appears in front.
            if (nextLayer < depthLayers.size() && depthLayers.get(nextLayer).y() >= mob.y()) {
                batch.end();
                mobDrawCalls += batch.renderCalls;
                int firstLayer = nextLayer++;
                while (nextLayer < depthLayers.size() && depthLayers.get(nextLayer).y() >= mob.y()) {
                    nextLayer++;
                }
                terrainDrawCalls += mapRenderer.renderDepthLayers(firstLayer, nextLayer);
                batch.begin();
            }
            var artwork = mobTextures.get(mob.textureId());
            if (mob instanceof Player player) {
                artwork = mobTextures.getOrDefault(player.animation().textureId(), artwork);
            }
            Texture texture = artwork.current();
            if (mob instanceof Skeleton) {
                // Use the first left-facing frame in the authored idle sheet.
                float height = width * 1.4f;
                float spriteWidth = height * 31f / 92f;
                batch.draw(
                        texture,
                        mob.x() + (width - spriteWidth) / 2f,
                        mob.y(),
                        spriteWidth,
                        height,
                        46,
                        276,
                        31,
                        92,
                        controlledPlayer.x() > mob.x(),
                        false);
            } else {
                float height = width * texture.getHeight() / texture.getWidth();
                batch.draw(texture, mob.x(), mob.y(), width, height);
            }
            if (mob == controlledPlayer && swordSwing != null) {
                drawSwordSwing(batch, controlledPlayer, swordSwing, width);
            }
        }
        batch.end();
        mobDrawCalls += batch.renderCalls;
        if (nextLayer < depthLayers.size()) {
            terrainDrawCalls += mapRenderer.renderDepthLayers(nextLayer, depthLayers.size());
        }

        float barHeight = HEALTH_BAR_HEIGHT_PIXELS / tileSize;
        float barOffset = (HEALTH_BAR_HEIGHT_PIXELS + HEALTH_BAR_GAP_PIXELS) / tileSize;
        shapes.setProjectionMatrix(view.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (Mob mob : mobs) {
            if (mob instanceof Skeleton || (mob != controlledPlayer && mob.health() < mob.maxHealth())) {
                HealthBar.draw(shapes, mob, mob.x(), mob.y() - barOffset, width, barHeight);
            }
        }
        shapes.end();
    }

    /**
     * Draws the minimap over the world and returns its occupied height from the top of the screen.
     *
     * <p>Time: O(n) average and worst case for n mobs and visited map layers and cells, plus drawing.<br>
     * Space: O(1) local state, plus map renderer scratch space.
     */
    public int renderMinimap(WorldCamera camera, List<Mob> mobs, Mob player) {
        return minimap.render(mapRenderer, shapes, camera, mobs, player);
    }

    /**
     * Draws the sword rotating around its grip during a swing.
     *
     * <p>Combines the initial facing angle with normalized swing progress and uses the item's grip as the sprite pivot.
     *
     * <p>Time: O(1) average and worst-case position and angle calculations, plus texture selection. <br>
     * Space: O(1) local draw state.
     */
    private void drawSwordSwing(Batch batch, Mob player, SwordSwing swing, float playerWidth) {
        Texture texture = itemTextures.inventory(swing.sword());
        float size = playerWidth * 1.4f;
        // The Guard Sword icon points down-left, with its grip near the upper-right corner.
        float grip = size * 0.82f;
        float angle = (float) Math.toDegrees(Math.atan2(swing.directionY(), swing.directionX()));
        float rotation = angle + 135f + swing.progress() * 360f;
        float handX = player.x() + playerWidth * 0.5f;
        float handY = player.y() + playerWidth * 0.5f;
        batch.draw(
                texture,
                handX - grip,
                handY - grip,
                grip,
                grip,
                size,
                size,
                1f,
                1f,
                rotation,
                0,
                0,
                texture.getWidth(),
                texture.getHeight(),
                false,
                false);
    }

    /** Returns the most recent terrain batch submission count. */
    public int terrainDrawCalls() {
        return terrainDrawCalls;
    }

    /** Returns the most recent drop batch submission count. */
    public int droppedItemDrawCalls() {
        return droppedItemDrawCalls;
    }

    /** Returns the most recent mob batch submission count. */
    public int mobDrawCalls() {
        return mobDrawCalls;
    }

    /**
     * Disposes the world's owned rendering resources.
     *
     * <p>Deduplicates mob texture assets with a set before disposal so definitions sharing a path release the texture once.
     *
     * <p>Time: O(n) average and O(n^2) worst-case hash bound for n mob definitions, plus resource disposal.<br>
     * Space: O(n) for the deduplicated set.
     */
    @Override
    public void dispose() {
        minimap.dispose();
        shapes.dispose();
        mapRenderer.dispose();
        Set.copyOf(mobTextures.values()).forEach(TextureAssets::dispose);
    }
}
