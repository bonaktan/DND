package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.AngelosAura.app.game.GameSession;
import org.AngelosAura.app.game.GameSession.SwordSwing;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.PacmanRun;
import org.AngelosAura.app.game.content.TreeMaze;
import org.AngelosAura.app.game.content.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.content.TreeMazeRun;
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
    private final Rectangle seamClip = new Rectangle();
    private final OrthographicCamera adjoiningView = new OrthographicCamera();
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
     * Couples adjoining terrain with the room state and boundary used to draw it.
     *
     * <p>Time: O(1) average and worst case for construction and access.<br>
     * Space: O(1) for references to the room and its renderer.
     */
    public record AdjoiningRoom(MazeSeam seam, WorldRenderer renderer, GameSession session, Section section) {}

    /**
     * Draws the active world and fills visible maze crossings with clipped views of their neighbors.
     *
     * <p>Reuses the active projection and translates its center for each room. Scissors isolate the adjoining halves, including when two rooms reuse
     * the same renderer. Each pass draws its room's ground XP and sorts the translated player and sword against local scenery.
     *
     * <p>Time: O(n + v log v) average upper bound and worst case for n visited scene entries and v visible actors, plus drawing.<br>
     * Space: O(v) reusable scene scratch plus fixed camera and clip state.
     */
    public void render(WorldCamera camera, GameSession session, List<AdjoiningRoom> rooms, TreeMazeRun maze, Section section) {
        var view = camera.apply(tileSize());
        ScreenUtils.clear(Color.BLACK);
        renderScene(view, session, session, 0, 0, maze == null ? 0 : maze.pendingXp(section));
        int terrainCalls = terrainDrawCalls;
        int itemCalls = droppedItemDrawCalls;
        int actorCalls = mobDrawCalls;
        for (var room : rooms) {
            var seam = room.seam();
            if (!seam.clip(view, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight(), seamClip)) {
                continue;
            }
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            try {
                Gdx.gl.glScissor((int) seamClip.x, (int) seamClip.y, (int) seamClip.width, (int) seamClip.height);
                ScreenUtils.clear(Color.BLACK);
                seam.translateView(view, adjoiningView);
                room.renderer().renderScene(adjoiningView, room.session(), session, seam.dx(), seam.dy(), maze.pendingXp(room.section()));
                terrainCalls += room.renderer().terrainDrawCalls;
                itemCalls += room.renderer().droppedItemDrawCalls;
                actorCalls += room.renderer().mobDrawCalls;
            } finally {
                Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
            }
        }
        terrainDrawCalls = terrainCalls;
        droppedItemDrawCalls = itemCalls;
        mobDrawCalls = actorCalls;
    }

    /**
     * Draws one room without clearing the framebuffer.
     *
     * <p>Culls and sorts visible actors by Y, then merges them with the ordered scenery. The active player is drawn in the room's coordinates so
     * foreground trees and actors occlude the sprite and sword on both sides of a crossing.
     *
     * <p>Time: O(n + v log v) average upper bound and worst case for n scene entries and v visible actors, plus drawing.<br>
     * Space: O(v) for the reusable actor list and sorting scratch.
     */
    private void renderScene(OrthographicCamera view, GameSession session, GameSession activeSession, int dx, int dy, int mazeXp) {
        int tileSize = mapRenderer.tileSize();
        var mobs = session.mobs();
        var droppedItems = session.droppedItems();
        var roomPlayer = session.player();
        var player = activeSession.player();
        var swordSwing = activeSession.swordSwing();
        float playerX = player.x() + dx;
        float playerY = player.y() + dy;
        float halfWidth = view.viewportWidth * view.zoom / 2f;
        float halfHeight = view.viewportHeight * view.zoom / 2f;
        viewBounds.set(view.position.x - halfWidth, view.position.y - halfHeight, 2f * halfWidth, 2f * halfHeight);
        mapRenderer.render(view);

        var batch = mapRenderer.batch();
        terrainDrawCalls = batch.renderCalls;
        if (session.pacman() != null) {
            drawPacmanPickups(batch, session.pacman());
            terrainDrawCalls += batch.renderCalls;
        }
        if (mazeXp > 0) {
            drawTreeMazePickup(batch, mazeXp);
        }
        droppedItemDrawCalls = 0;
        if (!droppedItems.isEmpty()) {
            batch.begin();
            try {
                for (var drop : droppedItems) {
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
        if (swordSwing != null || visible(playerX, playerY, width, width * artworkFor(player).maxAspectRatio())) {
            orderedMobs.add(player);
        }
        for (Mob mob : mobs) {
            if (mob == roomPlayer) {
                continue;
            }
            float height = width * (mob instanceof Skeleton ? SKELETON_HEIGHT_SCALE : artworkFor(mob).maxAspectRatio());
            if (visible(mob.x(), mob.y(), width, height)) {
                orderedMobs.add(mob);
            }
        }
        orderedMobs.sort(dy == 0 ? BACK_TO_FRONT : Comparator.comparingDouble((Mob mob) -> mob == player ? playerY : mob.y()).reversed());
        var depthLayers = mapRenderer.visibleDepthLayers();
        int nextLayer = 0;
        mobDrawCalls = 0;
        batch.begin();
        for (Mob mob : orderedMobs) {
            float depth = mob == player ? playerY : mob.y();
            // Draw scenery first at equal depths so the mob appears in front.
            if (nextLayer < depthLayers.size() && depthLayers.get(nextLayer).y() >= depth) {
                batch.end();
                mobDrawCalls += batch.renderCalls;
                int firstLayer = nextLayer++;
                while (nextLayer < depthLayers.size() && depthLayers.get(nextLayer).y() >= depth) {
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
                batch.draw(texture, mob.x() + (width - spriteWidth) / 2f, mob.y(), spriteWidth, height, 46, 276, 31, 92, playerX > mob.x(), false);
            } else if (mob == player) {
                drawActorSprite(batch, texture, playerX, playerY, width);
                if (swordSwing != null) {
                    drawSwordSwing(batch, swordSwing, playerX, playerY, width);
                }
            } else {
                drawActorSprite(batch, texture, mob.x(), mob.y(), width);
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
            if ((session.isHostile(mob) || (mob != roomPlayer && mob.health() < mob.maxHealth())) && visible(mob.x(), barY, width, barHeight)) {
                HealthBar.draw(shapes, mob, mob.x(), barY, width, barHeight);
            }
        }
        shapes.end();
    }

    /**
     * Draws one ground orb per point of pending maze XP.
     *
     * <p>Centers a compact cluster over the pickup area on the approach.
     *
     * <p>Time: O(n) average and worst case for n visible orbs.<br>
     * Space: O(1) average and worst case beyond the sprite batch.
     */
    private void drawTreeMazePickup(SpriteBatch batch, int xp) {
        var tile = TreeMaze.XP_PICKUP;
        if (!visible(tile.x() - 0.6f, tile.y() - 1.4f, 2.2f, 2.8f)) {
            return;
        }
        var orb = itemTextures.experienceOrb();
        batch.begin();
        try {
            int rows = (xp + 1) / 2;
            for (int index = 0; index < xp; index++) {
                int row = index / 2;
                int column = index % 2;
                int countInRow = Math.min(2, xp - row * 2);
                float x = tile.x() + 0.5f + (column - (countInRow - 1) / 2f) * 0.6f;
                float y = tile.y() + (row - (rows - 1) / 2f) * 0.48f;
                batch.draw(orb, x - 0.19f, y - 0.19f, 0.38f, 0.38f);
            }
        } finally {
            batch.end();
        }
        terrainDrawCalls += batch.renderCalls;
    }

    /**
     * Draws visible pickups and the solid center block while the exit is locked.
     *
     * <p>Clamps grid traversal to the viewport and draws the wall in place of the orb on the locked exit tile.
     *
     * <p>Time: O(n) average and worst case for n visible cells, plus the fixed checkpoint list.<br>
     * Space: O(1) average and worst case beyond the sprite batch.
     */
    private void drawPacmanPickups(Batch batch, PacmanRun run) {
        int left = Math.max(0, (int) Math.floor(viewBounds.x));
        int bottom = Math.max(0, (int) Math.floor(viewBounds.y));
        int right = Math.min(columns() - 1, (int) Math.floor(viewBounds.x + viewBounds.width));
        int top = Math.min(rows() - 1, (int) Math.floor(viewBounds.y + viewBounds.height));
        Texture orb = itemTextures.experienceOrb();
        Texture key = itemTextures.pacmanKey();
        var exit = run.gate();
        Texture block = !run.exitUnlocked() && visible(exit.x(), exit.y(), 1f, 1f) ? itemTextures.pacmanExitBlock() : null;
        batch.begin();
        try {
            for (int y = bottom; y <= top; y++) {
                for (int x = left; x <= right; x++) {
                    if (run.hasOrb(x, y) && (block == null || x != exit.x() || y != exit.y())) {
                        batch.draw(orb, x + 0.31f, y + 0.31f, 0.38f, 0.38f);
                    }
                }
            }
            for (var point : run.checkpoints()) {
                if (run.hasKey(point) && visible(point.x(), point.y(), 1f, 1f)) {
                    batch.draw(key, point.x() + 0.1f, point.y() + 0.1f, 0.8f, 0.8f);
                }
            }
            if (block != null) {
                batch.draw(block, exit.x(), exit.y(), 1f, 1f);
            }
        } finally {
            batch.end();
        }
    }

    /**
     * Draws an actor at the supplied room-local coordinates while preserving its artwork's aspect ratio.
     *
     * <p>Time: O(1) average and worst case, plus batch submission.<br>
     * Space: O(1) for the scaled height.
     */
    private static void drawActorSprite(Batch batch, Texture texture, float x, float y, float width) {
        float height = width * texture.getHeight() / texture.getWidth();
        batch.draw(texture, x, y, width, height);
    }

    /**
     * Exposes the terrain for sampling and drawing an adjoining room on the minimap.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) for the returned reference.
     */
    MapRenderer terrain() {
        return mapRenderer;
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
    public int renderMinimap(WorldCamera camera, GameSession session, List<AdjoiningRoom> rooms) {
        return minimap.render(mapRenderer, shapes, camera, session.mobs(), session.player(), rooms, session.pacman());
    }

    /**
     * Draws the sword rotating around its grip during a swing.
     *
     * <p>Combines the initial facing angle with normalized swing progress and uses the item's grip as the sprite pivot.
     *
     * <p>Time: O(1) average and worst-case position and angle calculations, plus texture selection. <br>
     * Space: O(1) local draw state.
     */
    private void drawSwordSwing(Batch batch, SwordSwing swing, float playerX, float playerY, float playerWidth) {
        Texture texture = itemTextures.inventory(swing.sword());
        float size = playerWidth * 1.4f;
        // The Guard Sword icon points down-left, with its grip near the upper-right corner.
        float grip = size * 0.82f;
        float angle = (float) Math.toDegrees(Math.atan2(swing.directionY(), swing.directionX()));
        float rotation = angle + 135f + swing.progress() * 360f;
        float handX = playerX + playerWidth * 0.5f;
        float handY = playerY + playerWidth * 0.5f;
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
