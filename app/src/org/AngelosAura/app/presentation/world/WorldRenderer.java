package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.game.GameSession.DroppedItem;
import org.AngelosAura.app.game.GameSession.SwordSwing;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.game.mob.Skeleton;
import org.AngelosAura.app.presentation.assets.GameTextures;
import org.AngelosAura.app.presentation.assets.TextureAssets;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.ui.HealthBar;

/** Renders the map, drops, depth-ordered scenery and mobs, and world health indicators using the simulation's current snapshot. */
public final class WorldRenderer implements Disposable {
    private static final float HEALTH_BAR_HEIGHT_PIXELS = 4f;
    private static final float HEALTH_BAR_GAP_PIXELS = 2f;
    private static final float SKELETON_HEIGHT_SCALE = 1.4f;
    private static final Comparator<Mob> BACK_TO_FRONT = Comparator.comparingDouble(Mob::y).reversed();

    private final MapRenderer mapRenderer;
    private final Map<String, TextureAssets> mobTextures;
    private final GameTextures itemTextures;
    private final ShapeRenderer shapes;
    private final Minimap minimap = new Minimap();
    private final List<Mob> orderedMobs = new ArrayList<>();
    private final Rectangle viewBounds = new Rectangle();
    private int terrainDrawCalls;
    private int droppedItemDrawCalls;
    private int mobDrawCalls;

    /**
     * Takes ownership of the map renderer and borrows shared actor and item artwork.
     *
     * <p>Time: O(1) average and worst case, plus graphics setup.<br>
     * Space: O(1) for references and initial render scratch.
     */
    public WorldRenderer(MapRenderer mapRenderer, Map<String, TextureAssets> mobTextures, GameTextures itemTextures) {
        this.itemTextures = itemTextures;
        this.mapRenderer = mapRenderer;
        this.mobTextures = mobTextures;
        try {
            shapes = new ShapeRenderer();
        } catch (RuntimeException exception) {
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

    /**
     * Renders the current world state in visual depth order.
     *
     * <p>Culls actors using conservative bounds, stable-sorts visible actors by Y, and merges them with preordered visible scenery.
     *
     * <p>Time: O(n + v log v) average upper bound and worst-case order work for n mobs, drops, and layers and v visible actors. Texture playback and
     * drawing cost extra.<br>
     * Space: O(v) for the sort and reusable list at peak visibility.
     */
    public void render(WorldCamera camera, List<Mob> mobs, List<DroppedItem> droppedItems, Mob controlledPlayer, SwordSwing swordSwing) {
        int tileSize = mapRenderer.tileSize();
        var view = camera.apply(tileSize);
        float halfWidth = view.viewportWidth * view.zoom / 2f;
        float halfHeight = view.viewportHeight * view.zoom / 2f;
        viewBounds.set(view.position.x - halfWidth, view.position.y - halfHeight, 2f * halfWidth, 2f * halfHeight);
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
            float height = width * (mob instanceof Skeleton ? SKELETON_HEIGHT_SCALE : artworkFor(mob).maxAspectRatio());
            if ((mob == controlledPlayer && swordSwing != null) || visible(mob.x(), mob.y(), width, height)) {
                orderedMobs.add(mob);
            }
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
            Texture texture = artworkFor(mob).current();
            if (mob instanceof Skeleton) {
                // Use the first left-facing frame in the authored idle sheet.
                float height = width * SKELETON_HEIGHT_SCALE;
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
            float barY = mob.y() - barOffset;
            if ((mob instanceof Skeleton || (mob != controlledPlayer && mob.health() < mob.maxHealth()))
                    && visible(mob.x(), barY, width, barHeight)) {
                HealthBar.draw(shapes, mob, mob.x(), barY, width, barHeight);
            }
        }
        shapes.end();
    }

    /**
     * Returns the artwork selected by the actor's current visual state.
     *
     * <p>Time: O(1) average and worst case for the bounded number of artwork IDs.<br>
     * Space: O(1) for the lookup state.
     */
    private TextureAssets artworkFor(Mob mob) {
        var artwork = mobTextures.get(mob.textureId());
        return mob instanceof Player player ? mobTextures.getOrDefault(player.animation().textureId(), artwork) : artwork;
    }

    /**
     * Checks whether an axis-aligned draw rectangle intersects the camera's visible area.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) for the axis comparisons.
     */
    private boolean visible(float x, float y, float width, float height) {
        return x + width >= viewBounds.x
                && x <= viewBounds.x + viewBounds.width
                && y + height >= viewBounds.y
                && y <= viewBounds.y + viewBounds.height;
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
     * Disposes the viewport's batches, shapes, and map resources.
     *
     * <p>Time: O(n) average and worst case for n owned resources.<br>
     * Space: O(1) extra disposal state.
     */
    @Override
    public void dispose() {
        minimap.dispose();
        shapes.dispose();
        mapRenderer.dispose();
    }
}
