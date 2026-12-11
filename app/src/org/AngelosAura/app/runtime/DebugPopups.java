package org.AngelosAura.app.runtime;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Disposable;
import java.util.List;
import org.AngelosAura.app.GameTuning;
import org.AngelosAura.app.game.Mob;
import org.AngelosAura.app.presentation.world.WorldCamera;

/**
 * Draws runtime diagnostics, mob routes, and live-tuning controls.
 *
 * <p>Reuses the text, glyph layouts, and renderers across panels.
 *
 * <p>Time: Follows the cost of each enabled panel.<br>
 * Space: Follows the size of the displayed text and the fixed renderer buffers.
 */
final class DebugPopups implements Disposable {
    private static final int SCREEN_MARGIN = 12;
    private static final int PANEL_GAP = 8;
    private static final int PANEL_PADDING = 10;
    private static final int MIN_PANEL_WIDTH = 204;
    private static final int PERFORMANCE_PANEL_HEIGHT = 100;
    private static final long PERFORMANCE_REFRESH_NANOS = 250_000_000L;
    private static final int ENVIRONMENT_PANEL_HEIGHT = 82;
    private static final Color PANEL_COLOR = new Color(0.07f, 0.08f, 0.11f, 1f);
    private static final int PATH_PANEL_WIDTH = 240;
    private static final int PATH_PANEL_HEIGHT = 220;
    private static final Color PATH_MAP_COLOR = new Color(0.16f, 0.18f, 0.23f, 1f);
    private static final Color PATH_LINE_COLOR = new Color(0.65f, 0.82f, 1f, 1f);
    private static final Color PATH_START_COLOR = new Color(0.42f, 0.94f, 0.63f, 1f);
    private static final Color PATH_GOAL_COLOR = new Color(1f, 0.68f, 0.32f, 1f);
    private static final int HUNDREDTHS_PER_MILLISECOND = 100;
    private static final int NANOS_PER_HUNDREDTH_OF_MILLISECOND = 10_000;

    private final ShapeRenderer background = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final StringBuilder text = new StringBuilder();
    private final GlyphLayout layout = new GlyphLayout();
    private final GlyphLayout performanceLayout = new GlyphLayout();
    private long lastPerformanceRefresh;

    /**
     * Displays frame, simulation, and rendering diagnostics.
     *
     * <p>Refreshes three timing snapshots and the performance glyph layout at most four times per second after first drawing. Other frames reuse the
     * existing layout.
     *
     * <p>Time: O(n^2) average and worst-case bound on refresh for n timing samples, dominated by percentile sorting. Between refreshes, drawing
     * visits only the existing glyphs.<br>
     * Space: O(n) for timing snapshot scratch and O(1) for the bounded display text.
     */
    void renderPerformance(
            long now,
            TimingWindow frameIntervals,
            TimingWindow renderTimes,
            TimingWindow simulationTimes,
            int terrainDrawCalls,
            int droppedItemDrawCalls,
            int mobDrawCalls) {
        if (performanceLayout.runs.isEmpty() || now - lastPerformanceRefresh >= PERFORMANCE_REFRESH_NANOS) {
            text.setLength(0);
            text.append("FPS: ").append(Gdx.graphics.getFramesPerSecond()).append(" | Timings over 1s");
            appendTiming("Frame interval", frameIntervals.statistics());
            appendTiming("Render time", renderTimes.statistics());
            appendTiming("Simulation time", simulationTimes.statistics());
            text.append("\nWorld draw calls: ")
                    .append(terrainDrawCalls + droppedItemDrawCalls + mobDrawCalls)
                    .append(" (terrain ")
                    .append(terrainDrawCalls)
                    .append(", items ")
                    .append(droppedItemDrawCalls)
                    .append(", mobs ")
                    .append(mobDrawCalls)
                    .append(')');
            performanceLayout.setText(font, text);
            lastPerformanceRefresh = now;
        }
        renderPanel(performanceLayout, 0, PERFORMANCE_PANEL_HEIGHT);
    }

    /** Displays player and camera coordinates, map dimensions, and viewport dimensions below any performance panel. */
    void renderEnvironment(float playerX, float playerY, WorldCamera camera, int columns, int rows, boolean belowPerformance) {
        text.setLength(0);
        text.append("Player: ").append(playerX).append(", ").append(playerY).append(" tiles");
        text.append("\nCamera: ").append(camera.x()).append(", ").append(camera.y()).append(" tiles");
        text.append("\nMap: ").append(columns).append(" x ").append(rows).append(" tiles");
        text.append("\nViewport: ").append(camera.viewColumns()).append(" x ").append(camera.viewRows()).append(" tiles");
        renderPanel(belowPerformance ? PERFORMANCE_PANEL_HEIGHT + PANEL_GAP : 0, ENVIRONMENT_PANEL_HEIGHT);
    }

    /**
     * Displays the visible live settings and their current values.
     *
     * <p>Computes a range of array-backed list indices around the selected setting and appends the rows to a reusable text buffer.
     *
     * <p>Time: O(n) average and worst-case row visits for n visible settings, plus lookups and layout.<br>
     * Space: O(n) for panel text and glyphs of bounded-length rows.
     */
    void renderTuning(GameTuning tuning, int selectedIndex, boolean belowPerformance, boolean belowEnvironment) {
        int topOffset = (belowPerformance ? PERFORMANCE_PANEL_HEIGHT + PANEL_GAP : 0) + (belowEnvironment ? ENVIRONMENT_PANEL_HEIGHT + PANEL_GAP : 0);
        var settings = GameTuning.SETTINGS;
        int availableHeight = Gdx.graphics.getHeight() - topOffset - 2 * SCREEN_MARGIN;
        float firstLineHeight = font.getCapHeight() + 2 * PANEL_PADDING;
        int visibleRows = Math.clamp((int) ((availableHeight - firstLineHeight) / font.getLineHeight()) - 1, 1, settings.size());
        int firstRow = Math.max(0, selectedIndex + 1 - visibleRows);

        text.setLength(0);
        text.append("Magic values (")
                .append(selectedIndex + 1)
                .append('/')
                .append(settings.size())
                .append(")\nPgUp/PgDn select | -/= adjust | Backspace reset");
        for (int row = firstRow; row < firstRow + visibleRows; row++) {
            var setting = settings.get(row);
            text.append(row == selectedIndex ? "\n> " : "\n  ").append(setting.label()).append(": ").append(tuning.get(setting));
        }
        int panelHeight = (int) Math.ceil(firstLineHeight + (visibleRows + 1) * font.getLineHeight());
        renderPanel(topOffset, panelHeight);
    }

    /**
     * Draws each mob's remaining route on a map inset below the minimap.
     *
     * <p>Scales the map uniformly into the panel and draws from each mob's live position through its remaining waypoints.
     *
     * <p>Time: O(m + w) average and worst-case draw work for m mobs and w remaining waypoints.<br>
     * Space: O(1) average and worst-case local state, plus route views and renderer buffers.
     */
    void renderMobPaths(List<Mob> mobs, int columns, int rows, int topOffset) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int panelWidth = Math.min(PATH_PANEL_WIDTH, width - 2 * SCREEN_MARGIN);
        int panelHeight = Math.min(PATH_PANEL_HEIGHT, height - 2 * SCREEN_MARGIN - topOffset);
        float labelBand = font.getLineHeight() + PANEL_PADDING;
        float mapAreaWidth = panelWidth - 2 * PANEL_PADDING;
        float mapAreaHeight = panelHeight - 2 * labelBand;
        if (mapAreaWidth <= 0 || mapAreaHeight <= 0) {
            return;
        }
        float panelLeft = width - SCREEN_MARGIN - panelWidth;
        float panelBottom = height - SCREEN_MARGIN - topOffset - panelHeight;
        float scale = Math.min(mapAreaWidth / columns, mapAreaHeight / rows);
        float mapWidth = columns * scale;
        float mapHeight = rows * scale;
        float mapLeft = panelLeft + (panelWidth - mapWidth) / 2f;
        float mapBottom = panelBottom + (panelHeight - mapHeight) / 2f;
        // Center each waypoint marker in its tile while keeping world Y upward.
        float originX = mapLeft + scale / 2f;
        float originY = mapBottom + scale / 2f;

        setScreenProjection(width, height);
        background.begin(ShapeRenderer.ShapeType.Filled);
        background.setColor(PANEL_COLOR);
        background.rect(panelLeft, panelBottom, panelWidth, panelHeight);
        background.setColor(PATH_MAP_COLOR);
        background.rect(mapLeft, mapBottom, mapWidth, mapHeight);
        boolean hasRoutes = false;
        for (var mob : mobs) {
            var route = mob.plannedRoute();
            if (route.isEmpty()) {
                continue;
            }
            hasRoutes = true;
            float startX = originX + mob.x() * scale;
            float startY = originY + mob.y() * scale;
            float x = startX;
            float y = startY;
            background.setColor(PATH_LINE_COLOR);
            for (var waypoint : route) {
                float nextX = originX + waypoint.x() * scale;
                float nextY = originY + waypoint.y() * scale;
                background.rectLine(x, y, nextX, nextY, 1.5f);
                x = nextX;
                y = nextY;
            }
            background.setColor(PATH_GOAL_COLOR);
            background.circle(x, y, 3f, 12);
            background.setColor(PATH_START_COLOR);
            background.circle(startX, startY, 3f, 12);
        }
        background.end();

        batch.begin();
        font.draw(batch, "Mob paths", panelLeft + PANEL_PADDING, panelBottom + panelHeight - PANEL_PADDING);
        font.draw(batch, hasRoutes ? "Green: mob   Orange: goal" : "No active routes", panelLeft + PANEL_PADDING, panelBottom + font.getLineHeight());
        batch.end();
    }

    /**
     * Converts the panel text into a drawable glyph layout.
     *
     * <p>Reuses the layout and text builder for the current panel before drawing it.
     *
     * <p>Time: O(n) average and worst-case layout work for n characters in this panel's text.<br>
     * Space: O(n) for the glyph layout.
     */
    private void renderPanel(int topOffset, int panelHeight) {
        layout.setText(font, text);
        renderPanel(layout, topOffset, panelHeight);
    }

    /**
     * Draws the supplied glyph layout over a screen-space panel.
     *
     * <p>Computes panel dimensions from the layout and submits its background and glyphs.
     *
     * <p>Time: O(n) average and worst-case glyph visits for n visible glyphs.<br>
     * Space: O(1) geometry state beyond the layout and rendering buffers.
     */
    private void renderPanel(GlyphLayout panelLayout, int topOffset, int panelHeight) {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int panelTop = height - SCREEN_MARGIN - topOffset;
        float panelWidth = Math.max(MIN_PANEL_WIDTH, (float) Math.ceil(panelLayout.width) + 2 * PANEL_PADDING);
        setScreenProjection(width, height);

        background.begin(ShapeRenderer.ShapeType.Filled);
        background.setColor(PANEL_COLOR);
        background.rect(SCREEN_MARGIN, panelTop - panelHeight, panelWidth, panelHeight);
        background.end();

        batch.begin();
        font.draw(batch, panelLayout, SCREEN_MARGIN + PANEL_PADDING, panelTop - PANEL_PADDING);
        batch.end();
    }

    /**
     * Sets both panel renderers to the same screen-space projection.
     *
     * <p>Time: O(1) average and worst case for the fixed-size matrix.<br>
     * Space: O(1) average and worst case.
     */
    private void setScreenProjection(int width, int height) {
        HdpiUtils.glViewport(0, 0, width, height);
        batch.getProjectionMatrix().setToOrtho2D(0, 0, width, height);
        background.setProjectionMatrix(batch.getProjectionMatrix());
    }

    /** Appends the average and tail percentiles for one timing category. */
    private void appendTiming(String label, TimingWindow.Statistics timing) {
        text.append('\n').append(label).append(": avg ");
        appendMilliseconds(timing.averageNanos());
        text.append(" | p95 ");
        appendMilliseconds(timing.p95Nanos());
        text.append(" | p99 ");
        appendMilliseconds(timing.p99Nanos());
    }

    /** Formats nonnegative nanoseconds as milliseconds truncated to two decimal places. */
    private void appendMilliseconds(long nanos) {
        long hundredths = nanos / NANOS_PER_HUNDREDTH_OF_MILLISECOND;
        long fraction = hundredths % HUNDREDTHS_PER_MILLISECOND;
        text.append(hundredths / HUNDREDTHS_PER_MILLISECOND).append('.');
        if (fraction < 10) {
            text.append('0');
        }
        text.append(fraction).append(" ms");
    }

    /** Releases the debug font, sprite batch, and shape renderer. */
    @Override
    public void dispose() {
        font.dispose();
        batch.dispose();
        background.dispose();
    }
}
