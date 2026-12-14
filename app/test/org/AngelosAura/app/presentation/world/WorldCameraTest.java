package org.AngelosAura.app.presentation.world;

import static org.AngelosAura.app.GameTuning.Setting.CAMERA_DEADZONE_PERCENT;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_FOLLOW_MILLIS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_PADDING_PERCENT;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_PIXEL_SNAP;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_COLUMNS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_ROWS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_ZOOM_PERCENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.AngelosAura.app.GameTuning;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Verifies viewport sizing, edge clamping, follow behavior, and live camera tuning. */
class WorldCameraTest {
    /**
     * Checks that a respawn keeps the viewport's pixel scale equal on both axes and cancels an in-flight camera pan.
     *
     * <p>Time: O(1) average and worst case per window size.<br>
     * Space: O(1) average and worst case.
     */
    @ParameterizedTest
    @CsvSource({"1920, 1080", "3440, 1440", "720, 1280"})
    void recentersAtRespawnWithoutDistortingTheView(int width, int height) {
        int padding = 10;
        var tuning =
                new GameTuning(
                        Map.of(
                                CAMERA_VIEW_COLUMNS,
                                15,
                                CAMERA_VIEW_ROWS,
                                5,
                                CAMERA_ZOOM_PERCENT,
                                125,
                                CAMERA_PADDING_PERCENT,
                                padding,
                                CAMERA_FOLLOW_MILLIS,
                                500));
        var camera = new WorldCamera(50f, 50f, 100, 100, tuning);
        camera.resize(width, height);
        camera.follow(80f, 80f, 0.1f);
        float viewWidth = camera.viewColumns();
        float viewHeight = camera.viewRows();

        camera.snapTo(99f, 0f);
        float expectedX = WorldCamera.boundedCenter(99f, viewWidth, 100, padding);
        float expectedY = WorldCamera.boundedCenter(0f, viewHeight, 100, padding);
        assertEquals(expectedX, camera.centerX());
        assertEquals(expectedY, camera.centerY());
        assertEquals(viewWidth, camera.viewColumns());
        assertEquals(viewHeight, camera.viewRows());
        assertEquals(width / camera.viewColumns(), height / camera.viewRows(), 0.0001f);

        camera.follow(99f, 0f, 0.25f);
        assertEquals(expectedX, camera.centerX());
        assertEquals(expectedY, camera.centerY());
    }

    /** Checks that a damage shake decays without changing the camera's follow center. */
    @Test
    void damageShakeOffsetsOnlyTheRenderedCenter() {
        var tuning = new GameTuning(Map.of(CAMERA_PIXEL_SNAP, 0));
        var camera = new WorldCamera(50f, 50f, 100, 100, tuning);
        float centerX = camera.centerX();
        float centerY = camera.centerY();

        camera.setDamageShakeAge(0f);
        camera.positionForRender(32);
        float initialOffset = Math.abs(camera.x() - centerX);
        assertTrue(initialOffset > 0f && initialOffset < 0.25f);

        camera.setDamageShakeAge(0.08f);
        camera.positionForRender(32);
        assertTrue(Math.abs(camera.x() - centerX) < initialOffset);
        assertEquals(centerX, camera.centerX());
        assertEquals(centerY, camera.centerY());

        camera.setDamageShakeAge(0.2f);
        camera.positionForRender(32);
        assertEquals(centerX, camera.x());
        assertEquals(centerY, camera.y());
    }

    /** Checks that the camera eases toward a far-edge landing and respects viewport padding in constant time and space. */
    @Test
    void easesAcrossTheMapWhenTheFollowTargetWarps() {
        var tuning = new GameTuning(Map.of(CAMERA_PADDING_PERCENT, 20, CAMERA_FOLLOW_MILLIS, 500));
        var camera = new WorldCamera(38f, 40f, 51, 29, tuning);
        camera.resize(800, 600);
        float startY = camera.centerY();

        float expectedX = WorldCamera.boundedCenter(0f, camera.viewColumns(), 51, tuning.get(CAMERA_PADDING_PERCENT));
        float expectedY = WorldCamera.boundedCenter(0f, camera.viewRows(), 29, tuning.get(CAMERA_PADDING_PERCENT));
        camera.follow(0f, 0f, 0.1f);
        assertTrue(camera.centerY() < startY);
        assertTrue(camera.centerY() > expectedY);
        camera.follow(0f, 0f, 0.5f);
        assertEquals(expectedX, camera.centerX());
        assertEquals(expectedY, camera.centerY());
    }

    /** Checks that translating an in-flight follow preserves its screen-relative motion. */
    @Test
    void shiftsAnInFlightFollowWithoutRestartingIt() {
        var tuning = new GameTuning(Map.of(CAMERA_VIEW_COLUMNS, 15, CAMERA_VIEW_ROWS, 6, CAMERA_FOLLOW_MILLIS, 500));
        var original = new WorldCamera(80, 80, 200, 200, tuning);
        var crossing = new WorldCamera(80, 80, 200, 200, tuning);
        original.follow(90, 95, 0.12f);
        crossing.follow(90, 95, 0.12f);
        crossing.shiftOrigin(9, -18);
        original.follow(90, 95, 0.08f);
        crossing.follow(99, 77, 0.08f);
        assertEquals(original.centerX() + 9, crossing.centerX(), 0.0001f);
        assertEquals(original.centerY() - 18, crossing.centerY(), 0.0001f);
    }

    /** Checks that live pixel snapping changes the render center while preserving the smoothed follow center. */
    @Test
    void canTogglePixelSnappingOnARunningCamera() {
        var tuning = new GameTuning(Map.of(CAMERA_PIXEL_SNAP, 0));
        var camera = new WorldCamera(100.01f, 100.02f, 200, 200, tuning);
        int tileSize = 32;

        camera.positionForRender(tileSize);
        assertEquals(camera.centerX(), camera.x());
        assertEquals(camera.centerY(), camera.y());

        tuning.adjust(CAMERA_PIXEL_SNAP, 1);
        camera.positionForRender(tileSize);
        assertEquals(100f, camera.x());
        assertEquals(100f + 1f / tileSize, camera.y());

        tuning.reset(CAMERA_PIXEL_SNAP);
        camera.positionForRender(tileSize);
        assertEquals(camera.centerX(), camera.x());
        assertEquals(camera.centerY(), camera.y());
    }

    /** Verifies that wide and tall screens expand the appropriate viewport axis. */
    @Test
    void expandsTheViewToMatchWideAndTallScreens() {
        int minColumns = CAMERA_VIEW_COLUMNS.defaultValue();
        int minRows = CAMERA_VIEW_ROWS.defaultValue();
        WorldCamera camera = new WorldCamera(0f, 0f, 2, 2);

        camera.resize(2 * minColumns + 1, 2 * minRows);
        assertEquals(minColumns + 0.5f, camera.viewColumns());
        assertEquals(minRows, camera.viewRows());

        camera.resize(2 * minColumns, 2 * minRows + 1);
        assertEquals(minColumns, camera.viewColumns());
        assertEquals(minRows + 0.5f, camera.viewRows());

        camera.resize(minColumns, minRows);
        assertEquals(minColumns, camera.viewColumns());
        assertEquals(minRows, camera.viewRows());
    }

    /** Checks that live minimum-view settings take effect without a resize event. */
    @Test
    void appliesNewMinimumsWithoutResizingTheScreen() {
        var tuning = new GameTuning(Map.of(CAMERA_VIEW_COLUMNS, 40, CAMERA_VIEW_ROWS, 25));
        int minColumns = tuning.get(CAMERA_VIEW_COLUMNS);
        int minRows = tuning.get(CAMERA_VIEW_ROWS);
        WorldCamera camera = new WorldCamera(0f, 0f, 100, 100, tuning);
        camera.resize(2 * minColumns, minRows);

        tuning.adjust(CAMERA_VIEW_ROWS, 1);
        camera.follow(0f, 0f, 0f);

        assertTrue(camera.viewRows() > minRows);
        assertTrue(camera.viewColumns() > 2 * minColumns);
        assertEquals(tuning.get(CAMERA_VIEW_ROWS), camera.viewRows());
    }

    /** Checks that map zoom changes scale both axes without requiring a window resize. */
    @Test
    void scalesTheWholeViewportWhenTheMapZoomChanges() {
        var tuning = new GameTuning(Map.of(CAMERA_VIEW_COLUMNS, 24, CAMERA_VIEW_ROWS, 12, CAMERA_ZOOM_PERCENT, 100));
        var camera = new WorldCamera(50f, 50f, 100, 100, tuning);
        camera.resize(900, 600);
        assertEquals(24f, camera.viewColumns());
        assertEquals(16f, camera.viewRows());

        tuning.setAuthoredValues(Map.of(CAMERA_VIEW_COLUMNS, 24, CAMERA_VIEW_ROWS, 12, CAMERA_ZOOM_PERCENT, 200));
        camera.follow(50f, 50f, 0f);
        assertEquals(12f, camera.viewColumns());
        assertEquals(8f, camera.viewRows());

        tuning.setAuthoredValues(Map.of(CAMERA_VIEW_COLUMNS, 24, CAMERA_VIEW_ROWS, 12, CAMERA_ZOOM_PERCENT, 50));
        camera.follow(50f, 50f, 0f);
        assertEquals(48f, camera.viewColumns());
        assertEquals(32f, camera.viewRows());
    }

    /** Verifies that the camera stops at both horizontal map limits. */
    @Test
    void stopsPanningTowardEitherEdge() {
        int viewSize = 45;
        int mapSize = 100;
        float nearEdge = boundedCenter(0f, viewSize, mapSize);
        float farEdge = boundedCenter(mapSize - 1f, viewSize, mapSize);

        assertTrue(nearEdge > 0.5f);
        assertTrue(farEdge < mapSize - 0.5f);
        assertEquals(nearEdge, boundedCenter(-1f, viewSize, mapSize));
        assertEquals(farEdge, boundedCenter(mapSize, viewSize, mapSize));
    }

    /** Checks that following only shifts far enough to bring the target to the deadzone edge. */
    @Test
    void pansOnlyToTheDeadzoneEdgeAndHoldsWhenTheTargetReturns() {
        var tuning = new GameTuning(Map.of(CAMERA_DEADZONE_PERCENT, 10, CAMERA_FOLLOW_MILLIS, 750));
        var camera = new WorldCamera(100f, 100f, 200, 200, tuning);
        float startX = camera.centerX();
        float startY = camera.centerY();
        float halfDeadzone = tuning.get(CAMERA_DEADZONE_PERCENT) / 200f;
        float halfWidth = camera.viewColumns() * halfDeadzone;
        float halfHeight = camera.viewRows() * halfDeadzone;
        float followSeconds = tuning.get(CAMERA_FOLLOW_MILLIS) / 1000f;

        camera.follow(100f + halfWidth / 2f, 100f - halfHeight / 2f, followSeconds);
        assertEquals(startX, camera.centerX());
        assertEquals(startY, camera.centerY());

        camera.follow(100f + halfWidth * 1.5f, 100f - halfHeight * 1.5f, followSeconds);
        assertEquals(startX + halfWidth / 2f, camera.centerX(), 0.00001f);
        assertEquals(startY - halfHeight / 2f, camera.centerY(), 0.00001f);

        float pannedX = camera.centerX();
        float pannedY = camera.centerY();
        camera.follow(100f, 100f, followSeconds);
        assertEquals(pannedX, camera.centerX());
        assertEquals(pannedY, camera.centerY());
    }

    /** Verifies that a target returning to the deadzone halts an in-progress pan. */
    @Test
    void stopsAnInProgressPanWhenTheTargetReentersTheDeadzone() {
        var tuning = new GameTuning(Map.of(CAMERA_DEADZONE_PERCENT, 10, CAMERA_FOLLOW_MILLIS, 750));
        var camera = new WorldCamera(100f, 100f, 200, 200, tuning);
        float startX = camera.centerX();
        float deadzoneWidth = camera.viewColumns() * tuning.get(CAMERA_DEADZONE_PERCENT) / 100f;
        float followSeconds = tuning.get(CAMERA_FOLLOW_MILLIS) / 1000f;

        camera.follow(100f + deadzoneWidth, 100f, followSeconds / 4f);
        float pannedX = camera.centerX();
        assertTrue(pannedX > startX);

        camera.follow(100f, 100f, followSeconds);
        assertEquals(pannedX, camera.centerX());
    }

    /** Checks that the camera centers along an axis when the map is smaller than the view. */
    @Test
    void centersMapsTooSmallToMeetTheEdgeLimit() {
        int mapSize = 2;
        assertEquals(mapSize / 2f, boundedCenter(0f, 45, mapSize));
        assertEquals(mapSize / 2f, boundedCenter(1f, 45, mapSize));
    }

    /** Checks that edge padding lets the center approach a map boundary. */
    @Test
    void moreEdgePaddingLetsTheCameraGetCloserToTheEdge() {
        assertTrue(WorldCamera.boundedCenter(0f, 45, 100, 10) < WorldCamera.boundedCenter(0f, 45, 100, 0));
    }

    /** Calculates the reference center with the default configured edge padding. */
    private static float boundedCenter(float target, int viewSize, int mapSize) {
        return WorldCamera.boundedCenter(target, viewSize, mapSize, CAMERA_PADDING_PERCENT.defaultValue());
    }
}
