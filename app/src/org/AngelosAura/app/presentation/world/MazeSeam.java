package org.AngelosAura.app.presentation.world;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Rectangle;
import org.AngelosAura.app.game.MapTeleport;
import org.AngelosAura.app.game.content.TreeMaze;

/**
 * Locates the visible boundary between two maze sections in the active room's coordinates.
 *
 * <p>Uses the same integer translation as the teleport. The eastward and westward triggers are on opposite sides of a shared tile edge.
 *
 * <p>Time: O(1) average and worst case per projection.<br>
 * Space: O(1) for the boundary and translation.
 */
public record MazeSeam(MapTeleport crossing, int dx, int dy, int edgeX, float bottom, float top) {
    /**
     * Builds a seam from any lane of a maze crossing.
     *
     * <p>Eastbound links share a column and divide its far side between branches when both children are present. The westbound link uses the entire
     * far side of its own boundary.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public static MazeSeam from(MapTeleport crossing, boolean splitEast) {
        int dx = crossing.arrival().x() - crossing.tile().x();
        int dy = crossing.arrival().y() - crossing.tile().y();
        int edgeX = crossing.tile().x() + (dx > 0 ? 1 : 0);
        float bottom = Float.NEGATIVE_INFINITY;
        float top = Float.POSITIVE_INFINITY;
        if (dx < 0 && splitEast) {
            int split = TreeMaze.ENTRY.y();
            if (crossing.tile().y() > split) {
                bottom = split;
            } else {
                top = split;
            }
        }
        return new MazeSeam(crossing, dx, dy, edgeX, bottom, top);
    }

    /** Returns whether a point belongs to the neighboring side of the boundary. */
    public boolean contains(float x, float y) {
        return (dx < 0 ? x >= edgeX : x < edgeX) && y >= bottom && y < top;
    }

    /**
     * Projects the adjoining region onto the current viewport's pixel grid.
     *
     * <p>Rounds shared edges identically for both sides and clips them to the viewport, leaving no overlap or gap between adjacent regions.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case, with a caller-owned rectangle.
     */
    boolean clip(OrthographicCamera view, int width, int height, Rectangle pixels) {
        float spanX = view.viewportWidth * view.zoom;
        float spanY = view.viewportHeight * view.zoom;
        float left = view.position.x - spanX / 2f;
        float base = view.position.y - spanY / 2f;
        int edge = pixel(edgeX, left, spanX, width);
        int low = pixel(bottom, base, spanY, height);
        int high = pixel(top, base, spanY, height);
        int start = dx < 0 ? edge : 0;
        int end = dx < 0 ? width : edge;
        pixels.set(start, low, end - start, high - low);
        return end > start && high > low;
    }

    /** Copies the active view into the adjoining section's coordinate system for drawing. */
    void translateView(OrthographicCamera view, OrthographicCamera adjoining) {
        adjoining.viewportWidth = view.viewportWidth;
        adjoining.viewportHeight = view.viewportHeight;
        adjoining.zoom = view.zoom;
        adjoining.position.set(view.position.x + dx, view.position.y + dy, view.position.z);
        adjoining.update(false);
    }

    /** Projects a world coordinate and rounds it to a visible viewport edge. */
    private static int pixel(float coordinate, float start, float span, int pixels) {
        return Math.clamp(Math.round((coordinate - start) * pixels / span), 0, pixels);
    }
}
