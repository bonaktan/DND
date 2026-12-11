package org.AngelosAura.app.presentation.world;

import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_COLUMNS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_ROWS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.junit.jupiter.api.Test;

/** Verifies the minimap's zoom, map bounds, and player marker placement. */
class MinimapTest {
    /** Checks that the circular view follows the shorter span of the main view through resizing and tuning. */
    @Test
    void doublesTheShorterSpanAndCentersOnThePlayerInTheInterior() {
        var tuning = new GameTuning(Map.of(CAMERA_VIEW_COLUMNS, 40, CAMERA_VIEW_ROWS, 25));
        int mapSize = 500;
        float playerX = 220f;
        float playerY = 225f;
        var mainView = new WorldCamera(playerX, playerY, mapSize, mapSize, tuning);
        var minimap = new Minimap();

        mainView.resize(900, 600);
        var view = minimap.updateView(mainView, playerX, playerY, mapSize, mapSize);
        assertEquals(2f * mainView.viewRows(), view.viewportWidth);
        assertEquals(view.viewportWidth, view.viewportHeight);
        assertEquals(playerX + 0.5f, view.position.x);
        assertEquals(playerY + 0.5f, view.position.y);

        mainView.resize(600, 900);
        tuning.adjust(CAMERA_VIEW_ROWS, 1);
        mainView.follow(playerX, playerY, 0f);
        minimap.updateView(mainView, playerX, playerY, mapSize, mapSize);
        assertEquals(2f * mainView.viewColumns(), view.viewportWidth);
        assertEquals(view.viewportWidth, view.viewportHeight);
    }

    /** Checks that the circle stays inside a small map and the controlled player's marker remains visible at the corners. */
    @Test
    void fitsSmallMapAndKeepsCornerMarkerVisible() {
        int columns = 10;
        int rows = 20;
        var tuning = new GameTuning(Map.of(CAMERA_VIEW_COLUMNS, 40, CAMERA_VIEW_ROWS, 25));
        var mainView = new WorldCamera(0f, 0f, columns, rows, tuning);
        var minimap = new Minimap();
        var view = minimap.updateView(mainView, columns - 1, 0f, columns, rows);
        float radius = view.viewportWidth / 2f;
        assertEquals((float) columns, view.viewportWidth);
        assertEquals(view.viewportWidth, view.viewportHeight);
        assertEquals(columns, view.position.x + radius);
        assertEquals(0f, view.position.y - radius);

        float playerX = columns - 1;
        float playerY = 0f;
        var marker = minimap.positionPlayerMarker(playerX, playerY, view.viewportWidth / 100f);
        assertTrue(Math.hypot(marker.x - view.position.x, marker.y - view.position.y) < radius);
        assertTrue(marker.x > view.position.x && marker.x < playerX + 0.5f);
        assertTrue(marker.y < view.position.y && marker.y > playerY + 0.5f);

        minimap.updateView(mainView, 0f, rows - 1, columns, rows);
        assertEquals(0f, view.position.x - radius);
        assertEquals(rows, view.position.y + radius);
    }
}
