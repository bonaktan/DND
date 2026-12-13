package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.ScreenUtils;
import java.util.List;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.game.mob.Player;
import org.AngelosAura.app.presentation.map.MapRenderer;
import org.AngelosAura.app.presentation.world.WorldRenderer.AdjoiningRoom;

/**
 * Draws a circular view of the active map in the top-right corner.
 *
 * <p>Composites all visible layers and averages 2-by-2 texel blocks into a low-resolution grid. A stencil circle clips the terrain and the
 * full-resolution actor markers. A strip below the map reserves space for objectives.
 *
 * <p>Time: O(n + p) average and worst case for n mobs and visited terrain layers and cells and p pixels drawn.<br>
 * Space: O(g²) for the two GPU buffers with grid width g, plus map renderer scratch space.
 */
final class Minimap implements Disposable {
    private static final int MARGIN = 12;
    private static final int FRAME = 2;
    private static final int MAX_DIAMETER = 220;
    private static final int PIXEL_GRID_SIZE = 64;
    private static final int CIRCLE_SEGMENTS = 96;
    private static final int OBJECTIVES_HEIGHT = 40;
    private static final int OBJECTIVES_GAP = 8;
    private static final int PLAYER_RADIUS = 5;
    private static final float ZOOM = 2f;
    private static final Color FRAME_COLOR = new Color(0.37f, 0.42f, 0.46f, 1f);
    private static final Color BACKGROUND = new Color(0.07f, 0.09f, 0.11f, 1f);
    private static final Color GROUND_COLOR = new Color(0.33f, 0.39f, 0.30f, 1f);
    private static final Color PLAYER_COLOR = new Color(0.37f, 0.86f, 1f, 1f);
    private static final Color MOB_COLOR = new Color(1f, 0.48f, 0.32f, 1f);

    private final OrthographicCamera camera = new OrthographicCamera();
    private final OrthographicCamera adjoiningView = new OrthographicCamera();
    private final Rectangle seamClip = new Rectangle();
    private final Matrix4 screenProjection = new Matrix4();
    private final Vector2 playerMarker = new Vector2();
    private FrameBuffer sceneBuffer;
    private FrameBuffer pixelBuffer;

    /**
     * Draws the frame, terrain, and markers and returns the occupied height from the top of the window.
     *
     * <p>Draws the pixelated terrain through a circular stencil mask in screen coordinates, then draws markers in world coordinates. Restores the
     * full-screen viewport and disables stencil testing before other HUD passes run.
     *
     * <p>Time: O(n + p) average and worst case for n mobs and visited terrain layers and cells and p pixels drawn.<br>
     * Space: O(1) local state, plus the minimap buffers and map renderer scratch space.
     */
    int render(MapRenderer map, ShapeRenderer shapes, WorldCamera worldCamera, List<Mob> mobs, Mob player, List<AdjoiningRoom> rooms) {
        int screenWidth = Gdx.graphics.getWidth();
        int screenHeight = Gdx.graphics.getHeight();
        int diameter = Math.min(MAX_DIAMETER, Math.min(screenWidth / 3, screenHeight / 3));
        int left = screenWidth - MARGIN - FRAME - diameter;
        int bottom = screenHeight - MARGIN - FRAME - diameter;
        int objectivesBottom = bottom - FRAME - OBJECTIVES_GAP - OBJECTIVES_HEIGHT;
        if (diameter <= 2 * FRAME || left < FRAME || objectivesBottom < 0) {
            return 0;
        }

        var view = updateView(worldCamera, player.x(), player.y(), map.columns(), map.rows());
        simplifyTerrain(map, view, rooms);
        float radius = diameter / 2f;
        float centerX = left + radius;
        float centerY = bottom + radius;
        shapes.setProjectionMatrix(screenProjection.setToOrtho2D(0, 0, screenWidth, screenHeight));
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(FRAME_COLOR);
        shapes.circle(centerX, centerY, radius + FRAME, CIRCLE_SEGMENTS);
        shapes.end();

        var gl = Gdx.gl;
        gl.glEnable(GL20.GL_STENCIL_TEST);
        try {
            gl.glStencilMask(0xff);
            gl.glClearStencil(0);
            gl.glClear(GL20.GL_STENCIL_BUFFER_BIT);
            gl.glStencilFunc(GL20.GL_ALWAYS, 1, 0xff);
            gl.glStencilOp(GL20.GL_KEEP, GL20.GL_KEEP, GL20.GL_REPLACE);
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            shapes.setColor(GROUND_COLOR);
            shapes.circle(centerX, centerY, radius, CIRCLE_SEGMENTS);
            shapes.end();

            gl.glStencilFunc(GL20.GL_EQUAL, 1, 0xff);
            gl.glStencilOp(GL20.GL_KEEP, GL20.GL_KEEP, GL20.GL_KEEP);
            drawBuffer(map.batch(), pixelBuffer, left, bottom, diameter);
            HdpiUtils.glViewport(left, bottom, diameter, diameter);
            drawMarkers(shapes, mobs, player, view.viewportHeight / diameter, rooms);
        } finally {
            gl.glDisable(GL20.GL_STENCIL_TEST);
            HdpiUtils.glViewport(0, 0, screenWidth, screenHeight);
        }
        return screenHeight - objectivesBottom;
    }

    /**
     * Composites the visible terrain and simplifies it with a 2-by-2 box filter.
     *
     * <p>The scene buffer is twice the grid width and height. Each grid pixel samples halfway between four scene texels, so hardware bilinear
     * filtering gives their equally weighted average. Nearest-neighbor display keeps each grid pixel flat.
     *
     * <p>Time: O(n + g²) average and worst case for n visited layers and cells and grid width g, excluding terrain overdraw.<br>
     * Space: O(g²) GPU buffer space, plus map renderer scratch space.
     */
    private void simplifyTerrain(MapRenderer map, OrthographicCamera view, List<AdjoiningRoom> rooms) {
        if (sceneBuffer == null) {
            var scene = new FrameBuffer(Pixmap.Format.RGB888, 2 * PIXEL_GRID_SIZE, 2 * PIXEL_GRID_SIZE, false);
            try {
                pixelBuffer = new FrameBuffer(Pixmap.Format.RGB888, PIXEL_GRID_SIZE, PIXEL_GRID_SIZE, false);
            } catch (RuntimeException exception) {
                scene.dispose();
                throw exception;
            }
            sceneBuffer = scene;
            sceneBuffer.getColorBufferTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            pixelBuffer.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        }

        sceneBuffer.begin();
        try {
            ScreenUtils.clear(GROUND_COLOR);
            map.renderTerrain(view);
            int size = sceneBuffer.getWidth();
            for (var room : rooms) {
                var seam = room.seam();
                if (!seam.clip(view, size, size, seamClip)) {
                    continue;
                }
                Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
                try {
                    Gdx.gl.glScissor((int) seamClip.x, (int) seamClip.y, (int) seamClip.width, (int) seamClip.height);
                    ScreenUtils.clear(GROUND_COLOR);
                    seam.translateView(view, adjoiningView);
                    room.renderer().renderTerrain(adjoiningView);
                } finally {
                    Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
                }
            }
        } finally {
            sceneBuffer.end();
        }

        pixelBuffer.begin();
        try {
            screenProjection.setToOrtho2D(0, 0, PIXEL_GRID_SIZE, PIXEL_GRID_SIZE);
            drawBuffer(map.batch(), sceneBuffer, 0, 0, PIXEL_GRID_SIZE);
        } finally {
            pixelBuffer.end();
        }
    }

    /**
     * Draws a framebuffer texture upright into the square defined by the current projection.
     *
     * <p>Time: O(p) average and worst case for p destination pixels.<br>
     * Space: O(1) local state beyond the reused batch.
     */
    private void drawBuffer(SpriteBatch batch, FrameBuffer buffer, int left, int bottom, int size) {
        batch.setProjectionMatrix(screenProjection);
        batch.begin();
        try {
            // Framebuffer UVs start at the lower-left corner.
            batch.draw(buffer.getColorBufferTexture(), left, bottom, size, size, 0f, 0f, 1f, 1f);
        } finally {
            batch.end();
        }
    }

    /**
     * Centers the minimap on the player when possible and keeps its view within the map.
     *
     * <p>A circular view uses twice the main view's shorter span as its diameter, capped by the shortest map axis. The main camera's bound
     * calculation clamps the center with zero edge padding.
     *
     * <p>Time: O(1) average and worst case for fixed-size camera math.<br>
     * Space: O(1) for the reused camera.
     */
    OrthographicCamera updateView(WorldCamera worldCamera, float playerX, float playerY, int columns, int rows) {
        float diameter = Math.min(ZOOM * Math.min(worldCamera.viewColumns(), worldCamera.viewRows()), Math.min(columns, rows));
        camera.viewportWidth = diameter;
        camera.viewportHeight = diameter;
        float centerX = WorldCamera.boundedCenter(playerX + 0.5f, diameter, columns, 0);
        float centerY = WorldCamera.boundedCenter(playerY + 0.5f, diameter, rows, 0);
        camera.position.set(centerX, centerY, 0f);
        // Terrain culling uses the view rectangle, so only the projection needs updating.
        camera.update(false);
        return camera;
    }

    /**
     * Draws screen-sized markers at actor tile centers, with the controlled player drawn last.
     *
     * <p>Time: O(n) average and worst case for n mobs.<br>
     * Space: O(1) traversal state, plus renderer buffers.
     */
    private void drawMarkers(ShapeRenderer shapes, List<Mob> mobs, Mob player, float unitsPerPixel, List<AdjoiningRoom> rooms) {
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (Mob mob : mobs) {
            float x = mob.x() + 0.5f;
            float y = mob.y() + 0.5f;
            if (mob != player && rooms.stream().noneMatch(room -> room.seam().contains(x, y))) {
                drawMarker(shapes, x, y, mob instanceof Player ? PLAYER_COLOR : MOB_COLOR, 3f * unitsPerPixel, unitsPerPixel);
            }
        }
        for (var room : rooms) {
            var seam = room.seam();
            for (var mob : room.session().mobs()) {
                float x = mob.x() + 0.5f - seam.dx();
                float y = mob.y() + 0.5f - seam.dy();
                if (mob != room.session().player() && seam.contains(x, y)) {
                    drawMarker(shapes, x, y, MOB_COLOR, 3f * unitsPerPixel, unitsPerPixel);
                }
            }
        }
        var marker = positionPlayerMarker(player.x(), player.y(), unitsPerPixel);
        drawMarker(shapes, marker.x, marker.y, PLAYER_COLOR, PLAYER_RADIUS * unitsPerPixel, unitsPerPixel);
        shapes.end();
    }

    /**
     * Keeps the controlled player's marker visible at corners where the circle crops the player's world position.
     *
     * <p>Time: O(1) average and worst case for fixed-size vector math.<br>
     * Space: O(1) for the reused marker vector.
     */
    Vector2 positionPlayerMarker(float playerX, float playerY, float unitsPerPixel) {
        float safeRadius = Math.max(0f, camera.viewportWidth / 2f - (PLAYER_RADIUS + 2) * unitsPerPixel);
        float centerX = camera.position.x;
        float centerY = camera.position.y;
        return playerMarker.set(playerX + 0.5f - centerX, playerY + 0.5f - centerY).limit(safeRadius).add(centerX, centerY);
    }

    /**
     * Draws a marker with an outline for contrast against the terrain.
     *
     * <p>Time: O(1) average and worst case for a fixed number of circle segments.<br>
     * Space: O(1) local state.
     */
    private static void drawMarker(ShapeRenderer shapes, float x, float y, Color color, float radius, float outline) {
        shapes.setColor(BACKGROUND);
        shapes.circle(x, y, radius + outline, 16);
        shapes.setColor(color);
        shapes.circle(x, y, radius, 16);
    }

    /** Releases the minimap's two framebuffer resources if they have been allocated. */
    @Override
    public void dispose() {
        if (sceneBuffer != null) {
            sceneBuffer.dispose();
            pixelBuffer.dispose();
        }
    }
}
