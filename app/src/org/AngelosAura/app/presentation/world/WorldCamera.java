package org.AngelosAura.app.presentation.world;

import static org.AngelosAura.app.GameTuning.Setting.CAMERA_DEADZONE_PERCENT;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_EASING_POWER;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_FOLLOW_MILLIS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_PADDING_PERCENT;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_PIXEL_SNAP;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_COLUMNS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_VIEW_ROWS;
import static org.AngelosAura.app.GameTuning.Setting.CAMERA_ZOOM_PERCENT;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import org.AngelosAura.app.GameTuning;

/**
 * Maintains a smooth orthographic view of the player and map.
 *
 * <p>Tracks the follow center, target, and interpolation progress separately. The viewport preserves aspect ratio as the authored or live zoom scales
 * both dimensions. Optional pixel snapping changes only the submitted render position.
 */
public final class WorldCamera {
    private static final float TILE_CENTER_OFFSET = 0f;
    private static final float MILLIS_PER_SECOND = 1000f;
    private static final float PERCENT_PER_WHOLE = 100f;
    private static final float DAMAGE_SHAKE_SECONDS = 0.16f;
    private static final float DAMAGE_SHAKE_TILES = 0.12f;

    private final OrthographicCamera camera;
    private final int mapColumns;
    private final int mapRows;
    private final GameTuning tuning;
    private final Vector2 followPosition;
    private final Vector2 followTarget;
    private double screenAspectRatio;
    private float followProgress = 1f;
    private float damageShakeAge = Float.POSITIVE_INFINITY;

    /** Creates a bounded camera with the built-in follow settings. */
    public WorldCamera(float targetX, float targetY, int mapColumns, int mapRows) {
        this(targetX, targetY, mapColumns, mapRows, new GameTuning());
    }

    /** Initializes the viewport and places the camera at the nearest allowed center in O(1) average and worst-case time and space. */
    public WorldCamera(float targetX, float targetY, int mapColumns, int mapRows, GameTuning tuning) {
        camera = new OrthographicCamera();
        this.mapColumns = mapColumns;
        this.mapRows = mapRows;
        this.tuning = tuning;
        followPosition = new Vector2();
        followTarget = new Vector2();
        snapTo(targetX, targetY);
    }

    /**
     * Recenters the camera immediately while preserving the window aspect ratio.
     *
     * <p>Clamps the new center using the current viewport and clears the previous follow interpolation.<br>
     * Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    public void snapTo(float targetX, float targetY) {
        updateViewSize();
        int padding = tuning.get(CAMERA_PADDING_PERCENT);
        followPosition.set(
                boundedCenter(targetX + TILE_CENTER_OFFSET, viewColumns(), mapColumns, padding),
                boundedCenter(targetY + TILE_CENTER_OFFSET, viewRows(), mapRows, padding));
        followTarget.set(followPosition);
        followProgress = 1f;
    }

    /** Updates the world viewport when the window has a usable size. */
    public void resize(int width, int height) {
        if (width > 0 && height > 0) {
            screenAspectRatio = (double) width / height;
            updateViewSize();
        }
    }

    /** Shifts the follow center and target into the adjoining section's coordinate system. */
    public void shiftOrigin(int dx, int dy) {
        followPosition.add(dx, dy);
        followTarget.add(dx, dy);
    }

    /** Returns the horizontal center used for rendering, after any pixel snapping. */
    public float x() {
        return camera.position.x;
    }

    /** Returns the vertical center used for rendering, after any pixel snapping. */
    public float y() {
        return camera.position.y;
    }

    /** Returns the unsnapped horizontal follow center. */
    float centerX() {
        return followPosition.x;
    }

    /** Returns the unsnapped vertical follow center. */
    float centerY() {
        return followPosition.y;
    }

    /** Returns the viewport width in world tiles. */
    public float viewColumns() {
        return camera.viewportWidth;
    }

    /** Returns the viewport height in world tiles. */
    public float viewRows() {
        return camera.viewportHeight;
    }

    /**
     * Advances the camera toward its bounded follow target.
     *
     * <p>Clamps each axis to the player's deadzone and the map bounds, then eases toward the result using the fraction of remaining distance. A
     * stable goal and tuning produce a polynomial ease-out.
     */
    public void follow(float targetX, float targetY, float seconds) {
        updateViewSize();
        int padding = tuning.get(CAMERA_PADDING_PERCENT);
        float halfDeadzone = tuning.get(CAMERA_DEADZONE_PERCENT) / (2f * PERCENT_PER_WHOLE);
        float centerX = boundedCenter(deadzoneCenter(centerX(), targetX, viewColumns() * halfDeadzone), viewColumns(), mapColumns, padding);
        float centerY = boundedCenter(deadzoneCenter(centerY(), targetY, viewRows() * halfDeadzone), viewRows(), mapRows, padding);
        if (centerX != followTarget.x || centerY != followTarget.y) {
            followTarget.set(centerX, centerY);
            followProgress = 0f;
        }
        if (followProgress == 1f) {
            return;
        }

        float durationSeconds = tuning.get(CAMERA_FOLLOW_MILLIS) / MILLIS_PER_SECOND;
        float nextProgress = Math.min(followProgress + seconds / durationSeconds, 1f);
        float remainingRatio = (1f - nextProgress) / (1f - followProgress);
        // Apply the ease-out to the remaining distance so live changes never rewind the camera.
        float fraction = 1f - (float) Math.pow(remainingRatio, tuning.get(CAMERA_EASING_POWER));
        followPosition.lerp(followTarget, fraction);
        followProgress = nextProgress;
    }

    /** Prepares the viewport and projection matrix for the world draw pass. */
    OrthographicCamera apply(int tileSize) {
        positionForRender(tileSize);
        HdpiUtils.glViewport(0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.update();
        return camera;
    }

    /** Sets the age of the last player hit for the render-only camera shake. */
    public void setDamageShakeAge(float seconds) {
        damageShakeAge = seconds;
    }

    /**
     * Copies the follow center into the render camera, adding a brief damage offset before pixel snapping.
     *
     * <p>Two oscillations decay linearly over the shake duration. The follow position stays independent of the oscillation.
     *
     * <p>Time: O(1) average and worst case.<br>
     * Space: O(1) average and worst case.
     */
    void positionForRender(int tileSize) {
        float x = centerX();
        float y = centerY();
        if (damageShakeAge < DAMAGE_SHAKE_SECONDS) {
            float progress = damageShakeAge / DAMAGE_SHAKE_SECONDS;
            float phase = progress * 2f * MathUtils.PI2;
            float amplitude = DAMAGE_SHAKE_TILES * (1f - progress);
            x += amplitude * MathUtils.cos(phase);
            y += 0.6f * amplitude * MathUtils.sin(phase);
        }
        if (tuning.get(CAMERA_PIXEL_SNAP) != 0) {
            x = snap(x, tileSize);
            y = snap(y, tileSize);
        }
        camera.position.set(x, y, 0f);
    }

    /**
     * Fits the base view to the screen aspect ratio and applies the active map's zoom.
     *
     * <p>Scales both axes by the same reciprocal zoom factor so the projection, edge bounds, and minimap all use the resulting world span.
     */
    private void updateViewSize() {
        int minColumns = tuning.get(CAMERA_VIEW_COLUMNS);
        int minRows = tuning.get(CAMERA_VIEW_ROWS);
        double aspectRatio = screenAspectRatio > 0 ? screenAspectRatio : (double) minColumns / minRows;
        double scale = PERCENT_PER_WHOLE / (double) tuning.get(CAMERA_ZOOM_PERCENT);
        camera.viewportWidth = (float) (Math.max(minColumns, minRows * aspectRatio) * scale);
        camera.viewportHeight = (float) (Math.max(minRows, minColumns / aspectRatio) * scale);
    }

    /** Chooses the nearest center that puts the target inside the current axis's deadzone. */
    private static float deadzoneCenter(float currentCenter, float target, float halfSize) {
        float anchor = target + TILE_CENTER_OFFSET;
        return Math.clamp(currentCenter, anchor - halfSize, anchor + halfSize);
    }

    /** Clamps the center against one map axis using the configured edge padding, centering maps too small for distinct limits. */
    static float boundedCenter(float center, float viewSize, int mapSize, int paddingPercent) {
        float inset = Math.min(mapSize / 2f, viewSize * (0.5f - paddingPercent / PERCENT_PER_WHOLE));
        return Math.clamp(center, inset, mapSize - inset);
    }

    /** Rounds a coordinate to the nearest source pixel expressed in world tile units. */
    private static float snap(float coordinate, int tileSize) {
        return Math.round(coordinate * tileSize) / (float) tileSize;
    }
}
