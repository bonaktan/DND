package org.AngelosAura.app.runtime;

import org.AngelosAura.app.game.MapTeleport;

final class TeleportFade {
    static final long FADE_DURATION_NANOS = 250_000_000L;

    private MapTeleport destination;
    private long phaseStartedAt;
    private float opacity;

    boolean isActive() {
        return destination != null || opacity > 0f;
    }

    float opacity() {
        return opacity;
    }

    void start(MapTeleport teleport, long now) {
        destination = teleport;
        phaseStartedAt = now;
        opacity = 0f;
    }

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

    void arrived(long now) {
        destination = null;
        phaseStartedAt = now;
    }
}
