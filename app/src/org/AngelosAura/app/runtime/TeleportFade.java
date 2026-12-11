package org.AngelosAura.app.runtime;

import org.AngelosAura.app.game.MapTeleport;

/**
 * Coordinates the visual transition between maps.
 *
 * <p>Uses a pending destination, phase start time, and opacity to fade to black, allow a map switch, and fade the new scene in.
 *
 * <p>Time: O(1) average and worst case per update.<br>
 * Space: O(1) transition state.
 */
final class TeleportFade {
    static final long FADE_DURATION_NANOS = 250_000_000L;

    private MapTeleport destination;
    private long phaseStartedAt;
    private float opacity;

    /** Reports whether the transition still owns the frame and blocks gameplay input. */
    boolean isActive() {
        return destination != null || opacity > 0f;
    }

    /** Returns the current opacity of the black overlay. */
    float opacity() {
        return opacity;
    }

    /** Queues a destination and starts fading out from a clear screen. */
    void start(MapTeleport teleport, long now) {
        destination = teleport;
        phaseStartedAt = now;
        opacity = 0f;
    }

    /**
     * Updates the fade and signals when the destination should open.
     *
     * <p>Uses a clamped linear time fraction. Returns the destination on the callback after the first fully black frame, and after arrival lowers
     * opacity back to zero.
     *
     * <p>Time: O(1) average and worst case for the phase update.<br>
     * Space: O(1) transition state.
     */
    MapTeleport advance(long now) {
        float progress = Math.clamp((now - phaseStartedAt) / (float) FADE_DURATION_NANOS, 0f, 1f);
        if (destination == null) {
            if (opacity > 0f) {
                opacity = 1f - progress;
            }
        } else {
            // Present a fully black frame before synchronous map loading begins.
            if (opacity == 1f) {
                return destination;
            }
            opacity = progress;
        }
        return null;
    }

    /** Excludes a paused interval from the active fade's clock. */
    void delay(long nanos) {
        if (isActive()) phaseStartedAt += nanos;
    }

    /** Marks the destination as loaded and starts timing the fade back in. */
    void arrived(long now) {
        destination = null;
        phaseStartedAt = now;
    }
}
