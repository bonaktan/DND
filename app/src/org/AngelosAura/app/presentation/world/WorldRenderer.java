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
import org.AngelosAura.app.game.GameSession.DamageImpact;
import org.AngelosAura.app.game.GameSession.SwordSwing;
import org.AngelosAura.app.game.GroundItem;
import org.AngelosAura.app.game.GroundItem.Pickup;
import org.AngelosAura.app.game.Item;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.map.MapTeleport.Tile;
import org.AngelosAura.app.game.map.pacman.PacmanRun;
import org.AngelosAura.app.game.map.tree.TreeMaze;
import org.AngelosAura.app.game.map.tree.TreeMazePuzzle.Section;
import org.AngelosAura.app.game.map.tree.TreeMazeRun;
import org.AngelosAura.app.game.mob.Chicken;
import org.AngelosAura.app.game.mob.Dove;
import org.AngelosAura.app.game.mob.DoveBoss;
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
    // At equal canvas sizes, Dove covers about 87% of front-facing Raven’s visible area.
    private static final float DOVE_SPRITE_SCALE = 1.07f;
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

    /** Takes ownership of the map renderer and borrows shared actor and item artwork. */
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

    /** Couples adjoining terrain with the room state and boundary used to draw it. */
    public record AdjoiningRoom(MazeSeam seam, WorldRenderer renderer, GameSession session, Section section) {}

    /**
     * Draws the active world and fills visible maze crossings with clipped views of their neighbors.
     *
     * <p>Reuses the active projection and translates its center for each room. Scissors isolate the adjoining halves, including when two rooms reuse
     * the same renderer. Each pass draws its room's ground XP and sorts the translated player and sword against local scenery.
     *
     * <p>Time: O(n + h + v log v) average and O(n + h + v h + v log v) worst case for n visited scene entries, h impacts, and v visible actors, plus
     * drawing.<br>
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
     * Traces the guide's tile centers in the current world projection.
     *
     * <p>Time: O(n) average and worst case for n guide waypoints.<br>
     * Space: O(1) average and worst case beyond the drawing buffer.
     */
    public void renderGuide(WorldCamera camera, List<Tile> route) {
        if (route.isEmpty()) return;
        shapes.setProjectionMatrix(camera.apply(tileSize()).combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0.2f, 0.92f, 1f, 1f);
        Tile previous = route.getFirst();
        for (int index = 1; index < route.size(); index++) {
            Tile tile = route.get(index);
            shapes.rectLine(previous.x() + 0.5f, previous.y() + 0.5f, tile.x() + 0.5f, tile.y() + 0.5f, 0.09f);
            previous = tile;
        }
        shapes.circle(previous.x() + 0.5f, previous.y() + 0.5f, 0.16f, 12);
        shapes.end();
    }

    /**
     * Draws one room without clearing the framebuffer.
     *
     * <p>Culls and sorts visible actors by Y, then merges them with the ordered scenery. Draws a red flash on each struck actor and sparks at the hit
     * origin. The translated player, their sparks, and their potion motes can appear on either side of a crossing.
     *
     * <p>Time: O(n + h + v log v) average and O(n + h + v h + v log v) worst case for n scene entries, h impacts, and v visible actors, plus drawing.
     * <br>
     * Space: O(v) for the reusable actor list and sorting scratch.
     */
    private void renderScene(OrthographicCamera view, GameSession session, GameSession activeSession, int dx, int dy, int mazeXp) {
        int tileSize = mapRenderer.tileSize();
        var mobs = session.mobs();
        var droppedItems = session.droppedItems();
        var roomPlayer = session.player();
        var player = activeSession.player();
        var swordSwing = activeSession.swordSwing();
        Map<Mob, DamageImpact> impacts = session == activeSession ? session.damageImpacts() : Map.of();
        var playerImpact = activeSession.damageImpacts().get(player);
        float playerImpactAge = activeSession.damageImpactAge(playerImpact);
        float playerX = player.x() + dx;
        float playerY = player.y() + dy;
        float halfWidth = view.viewportWidth * view.zoom / 2f;
        float halfHeight = view.viewportHeight * view.zoom / 2f;
        viewBounds.set(view.position.x - halfWidth, view.position.y - halfHeight, 2f * halfWidth, 2f * halfHeight);
        mapRenderer.render(view);

        var batch = mapRenderer.batch();
        terrainDrawCalls = batch.renderCalls;
        var run = session.pacman();
        droppedItemDrawCalls = 0;
        if (run != null || mazeXp > 0 || !droppedItems.isEmpty()) {
            batch.begin();
            try {
                if (run != null) drawPacmanPickups(batch, run);
                if (mazeXp > 0) drawTreeMazePickup(batch, mazeXp);
                for (var drop : droppedItems) {
                    drawGroundItem(batch, drop.item(), drop.x(), drop.y(), itemTextures.dropped(drop.item()));
                }
            } finally {
                batch.end();
            }
            droppedItemDrawCalls = batch.renderCalls;
        }
        float width = Mob.SPRITE_WIDTH_PIXELS / tileSize;
        orderedMobs.clear();
        boolean playerVisible = visible(playerX, playerY, width, width * artworkFor(player).maxAspectRatio());
        if (swordSwing != null || playerVisible) {
            orderedMobs.add(player);
        }
        for (Mob mob : mobs) {
            if (mob == roomPlayer || (mob.health() == 0 && damageFlash(session, impacts.get(mob)))) {
                continue;
            }
            if (actorVisible(mob, width)) {
                orderedMobs.add(mob);
            }
        }
        for (var hit : impacts.entrySet()) {
            var mob = hit.getKey();
            // A defeated actor can flash even after it has been removed from the simulation.
            if (mob != player && mob.health() == 0 && damageFlash(session, hit.getValue()) && actorVisible(mob, width)) {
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
            boolean tint = mob == player ? playerImpactAge < WorldEffects.DAMAGE_FLASH_SECONDS : damageFlash(session, impacts.get(mob));
            if (tint) batch.setColor(1f, 0.22f, 0.22f, 1f);
            if (mob instanceof Skeleton) {
                // Use the first left-facing frame in the authored idle sheet.
                float height = width * SKELETON_HEIGHT_SCALE;
                float spriteWidth = height * 31f / 92f;
                batch.draw(texture, mob.x() + (width - spriteWidth) / 2f, mob.y(), spriteWidth, height, 46, 276, 31, 92, playerX > mob.x(), false);
            } else if (mob == player) {
                drawActorSprite(batch, texture, playerX, playerY, width);
            } else {
                float spriteWidth = actorWidth(mob, width);
                drawActorSprite(batch, texture, mob.x() + (width - spriteWidth) / 2f, mob.y(), spriteWidth);
            }
            if (tint) batch.setColor(Color.WHITE);
            if (mob == player && swordSwing != null) drawSwordSwing(batch, swordSwing, playerX, playerY, width);
        }
        batch.end();
        mobDrawCalls += batch.renderCalls;
        if (nextLayer < depthLayers.size()) {
            terrainDrawCalls += mapRenderer.renderDepthLayers(nextLayer, depthLayers.size());
        }
        var boss = session.boss();
        if (boss != null && (!boss.projectiles().isEmpty() || boss.impact() != null)) {
            batch.begin();
            drawBossAttacks(batch, boss);
            batch.end();
            mobDrawCalls += batch.renderCalls;
        }

        float barHeight = HEALTH_BAR_HEIGHT_PIXELS / tileSize;
        float barOffset = (HEALTH_BAR_HEIGHT_PIXELS + HEALTH_BAR_GAP_PIXELS) / tileSize;
        shapes.setProjectionMatrix(view.combined);
        boolean potionMotes = playerVisible && (player.strengthPotionSeconds() > 0f || player.speedPotionSeconds() > 0f);
        boolean translucent = potionMotes || playerImpact != null || !impacts.isEmpty();
        if (translucent) WorldEffects.enableBlend();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        if (potionMotes) WorldEffects.drawPotionMotes(shapes, player, playerX, playerY, width);
        if (playerImpact != null) drawVisibleDamageBurst(playerImpact.x() + dx, playerImpact.y() + dy, width, playerImpactAge);
        for (var hit : impacts.entrySet()) {
            if (hit.getKey() == player) continue;
            var impact = hit.getValue();
            drawVisibleDamageBurst(impact.x(), impact.y(), width, session.damageImpactAge(impact));
        }
        for (Mob mob : mobs) {
            float barY = mob.y() - barOffset;
            if ((mob instanceof Skeleton || mob instanceof DoveBoss || (mob != roomPlayer && mob.health() < mob.maxHealth()))
                    && visible(mob.x(), barY, width, barHeight)) {
                HealthBar.draw(shapes, mob, mob.x(), barY, width, barHeight);
            }
        }
        shapes.end();
        if (translucent) Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    /**
     * Draws the fan and ring animations and the latest damaging impact in world coordinates.
     *
     * <p>Time: O(p + f) average and worst case for p shots and f frames in the three artwork timelines.<br>
     * Space: O(1) average and worst case beyond the sprite batch.
     */
    private void drawBossAttacks(SpriteBatch batch, DoveBoss boss) {
        if (!boss.projectiles().isEmpty()) {
            float size = 0.8f;
            var volley = mobTextures.get("boss-projectile").current();
            var ring = mobTextures.get("boss-ring").current();
            for (var shot : boss.projectiles()) {
                float x = shot.x() - size / 2f;
                float y = shot.y() - size / 2f;
                if (visible(x, y, size, size)) batch.draw(shot.ring() ? ring : volley, x, y, size, size);
            }
        }
        var impact = boss.impact();
        var artwork = mobTextures.get("boss-impact");
        if (impact != null && artwork != null) {
            float size = 1.05f;
            batch.draw(artwork.onceAt((long) (impact.age() * 1000f)), impact.x() - size / 2f, impact.y() - size / 2f, size, size);
        }
    }

    /** Returns whether the impact is still tinting the actor's sprite. */
    private static boolean damageFlash(GameSession session, DamageImpact impact) {
        return session.damageImpactAge(impact) < WorldEffects.DAMAGE_FLASH_SECONDS;
    }

    /**
     * Checks whether a mob’s centered sprite canvas intersects the view.
     *
     * <p>Time: O(1) average and O(n) worst case for n texture keys.<br>
     * Space: O(1) average and worst case.
     */
    private boolean actorVisible(Mob mob, float width) {
        float spriteWidth = actorWidth(mob, width);
        float height = spriteWidth * (mob instanceof Skeleton ? SKELETON_HEIGHT_SCALE : artworkFor(mob).maxAspectRatio());
        return visible(mob.x() + (width - spriteWidth) / 2f, mob.y(), spriteWidth, height);
    }

    /** Applies the actor’s sprite scale in O(1) average and worst-case time and space. */
    private static float actorWidth(Mob mob, float width) {
        return mob instanceof Dove || mob instanceof DoveBoss ? width * DOVE_SPRITE_SCALE : width;
    }

    /** Draws sparks when their world-space footprint intersects the view. */
    private void drawVisibleDamageBurst(float x, float y, float width, float age) {
        if (visible(x - width, y - width, 3f * width, 3f * width)) {
            WorldEffects.drawDamageBurst(shapes, x, y, width, age / GameSession.DAMAGE_EFFECT_SECONDS);
        }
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
        int rows = (xp + 1) / 2;
        for (int index = 0; index < xp; index++) {
            int row = index / 2;
            int column = index % 2;
            int countInRow = Math.min(2, xp - row * 2);
            float x = tile.x() + (column - (countInRow - 1) / 2f) * 0.6f;
            float y = tile.y() - 0.5f + (row - (rows - 1) / 2f) * 0.48f;
            drawGroundItem(batch, Pickup.XP, x, y, orb);
        }
    }

    /**
     * Draws the visible portion of the pickup grid, including the locked gate.
     *
     * <p>Time: O(n) average and worst case for n visible cells plus the fixed key list.<br>
     * Space: O(1) average and worst case beyond the sprite batch.
     */
    private void drawPacmanPickups(Batch batch, PacmanRun run) {
        int left = Math.max(0, (int) Math.floor(viewBounds.x));
        int bottom = Math.max(0, (int) Math.floor(viewBounds.y));
        int right = Math.min(columns() - 1, (int) Math.floor(viewBounds.x + viewBounds.width));
        int top = Math.min(rows() - 1, (int) Math.floor(viewBounds.y + viewBounds.height));
        Texture orb = itemTextures.experienceOrb();
        var gate = run.gate();
        boolean locked = !run.exitUnlocked();
        for (int y = bottom; y <= top; y++) {
            for (int x = left; x <= right; x++) {
                if (run.pickupAt(x, y) == Pickup.XP && (!locked || x != gate.x() || y != gate.y())) {
                    drawGroundItem(batch, Pickup.XP, x, y, orb);
                }
            }
        }
        // Group keys after orbs to avoid texture switches on every checkpoint.
        Texture key = itemTextures.pacmanKey();
        for (var point : run.checkpoints()) {
            if (run.hasKey(point) && visible(point.x(), point.y(), 1f, 1f)) {
                drawGroundItem(batch, Pickup.KEY, point.x(), point.y(), key);
            }
        }
        if (locked && visible(gate.x(), gate.y(), 1f, 1f)) batch.draw(itemTextures.pacmanExitBlock(), gate.x(), gate.y(), 1f, 1f);
    }

    /** Centers a ground item on its anchor, preserving authored stack sizes and fixed pickup sizes. */
    private void drawGroundItem(Batch batch, GroundItem item, float x, float y, Texture texture) {
        float width, height;
        if (item instanceof Item) {
            width = (float) texture.getWidth() / tileSize();
            height = (float) texture.getHeight() / tileSize();
        } else {
            width = height = item == Pickup.KEY ? 0.8f : 0.38f;
        }
        batch.draw(texture, x + (1f - width) / 2f, y + (1f - height) / 2f, width, height);
    }

    /** Draws an actor at the supplied room-local coordinates while preserving its artwork's aspect ratio. */
    private static void drawActorSprite(Batch batch, Texture texture, float x, float y, float width) {
        float height = width * texture.getHeight() / texture.getWidth();
        batch.draw(texture, x, y, width, height);
    }

    /** Exposes the terrain for sampling and drawing an adjoining room on the minimap. */
    MapRenderer terrain() {
        return mapRenderer;
    }

    /**
     * Returns directional artwork or the actor's base texture.
     *
     * <p>Time: O(1) average and worst case for the fixed set of actor texture keys.<br>
     * Space: O(1) average and worst case.
     */
    private TextureAssets artworkFor(Mob mob) {
        var artwork = mobTextures.get(mob.textureId());
        if (mob instanceof Player player) return mobTextures.getOrDefault(player.animation().textureId(), artwork);
        if (mob instanceof Chicken chicken && chicken.facingLeft()) return mobTextures.getOrDefault("chicken-left", artwork);
        return artwork;
    }

    /** Checks whether an axis-aligned draw rectangle intersects the camera's visible area. */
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
