package org.AngelosAura.app.presentation.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Rectangle;
import org.AngelosAura.app.game.content.TreeMaze;
import org.junit.jupiter.api.Test;

/** Checks that translated maze views share pixel boundaries in both travel directions. */
class MazeSeamTest {
    /**
     * Compares the adjoining strips before and after the active room changes.
     *
     * <p>Time: O(n) average and worst case for n crossing lanes, with a fixed number of links.<br>
     * Space: O(1) for the views and pixel rectangles, plus the crossing lists.
     */
    @Test
    void joinsParentAndChildAtTheSamePixelFromBothRooms() {
        var parent = new TreeMaze(false, true, true);
        var child = new TreeMaze(true, false, false);
        int width = 1661;
        int height = 933;
        for (var crossing : parent.teleports("maze")) {
            var east = MazeSeam.from(crossing, true);
            var west =
                    child.teleports(crossing.targetMap()).stream()
                            .map(link -> MazeSeam.from(link, false))
                            .filter(seam -> seam.dx() == -east.dx() && seam.dy() == -east.dy())
                            .findFirst()
                            .orElseThrow();
            var parentView = new OrthographicCamera();
            parentView.viewportWidth = 15f;
            parentView.viewportHeight = 8.5f;
            parentView.position.set(east.edgeX() - 1.25f, crossing.tile().y() + 0.5f, 0f);

            var childView = new OrthographicCamera();
            east.translateView(parentView, childView);
            var right = new Rectangle();
            var left = new Rectangle();
            assertTrue(east.clip(parentView, width, height, right));
            assertTrue(west.clip(childView, width, height, left));
            assertEquals(right.x, left.width);
            assertEquals(width, left.width + right.width);
            assertEquals(height, right.height);
            assertEquals(height, left.height);
            assertEquals(east.edgeX() + east.dx(), west.edgeX());

            var restored = new OrthographicCamera();
            west.translateView(childView, restored);
            assertEquals(parentView.position, restored.position);
        }
    }

    /**
     * Checks that a wide view can show both east branches without drawing either over the other.
     *
     * <p>Time: O(n) average and worst case for n crossing lanes.<br>
     * Space: O(1) for the view and rectangles, plus the crossing list.
     */
    @Test
    void dividesTheEastSideWhenBothBranchesAreVisible() {
        var parent = new TreeMaze(false, true, true);
        var view = new OrthographicCamera();
        view.viewportWidth = 15f;
        view.viewportHeight = TreeMaze.ROWS;
        var seams = parent.teleports("maze").stream().map(link -> MazeSeam.from(link, true)).toList();
        var north = seams.stream().filter(seam -> seam.crossing().targetMap().equals("maze/L")).findFirst().orElseThrow();
        var south = seams.stream().filter(seam -> seam.crossing().targetMap().equals("maze/R")).findFirst().orElseThrow();
        view.position.set(north.edgeX(), TreeMaze.ENTRY.y(), 0f);
        var upper = new Rectangle();
        var lower = new Rectangle();
        assertTrue(north.clip(view, 801, 601, upper));
        assertTrue(south.clip(view, 801, 601, lower));
        assertEquals(upper.x, lower.x);
        assertEquals(upper.width, lower.width);
        assertEquals(upper.y, lower.height);
        assertEquals(601f, upper.height + lower.height);
    }
}
