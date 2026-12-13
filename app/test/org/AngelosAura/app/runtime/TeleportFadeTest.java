package org.AngelosAura.app.runtime;

import static org.AngelosAura.app.runtime.TeleportFade.FADE_DURATION_NANOS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.AngelosAura.app.game.map.MapTeleport;
import org.junit.jupiter.api.Test;

/** Verifies the timing and input lock across a map transition. */
class TeleportFadeTest {
    /** Checks that the destination is delivered only after an opaque frame and that input stays locked until the fade clears. */
    @Test
    void switchesOnlyAfterBlackAndLocksInputThroughFadeIn() {
        var fade = new TeleportFade();
        var teleport = new MapTeleport(new MapTeleport.Tile(1, 2), "village", new MapTeleport.Tile(3, 4));
        long start = 1L;
        assertFalse(fade.isActive());

        fade.start(teleport, start);
        assertTrue(fade.isActive());
        assertEquals(0f, fade.opacity());
        assertNull(fade.advance(start + FADE_DURATION_NANOS / 2));
        assertEquals(0.5f, fade.opacity());

        long coveredAt = start + FADE_DURATION_NANOS;
        assertNull(fade.advance(coveredAt));
        assertEquals(1f, fade.opacity());
        assertSame(teleport, fade.advance(coveredAt + 1));
        assertTrue(fade.isActive());

        long arrivedAt = coveredAt + 4 * FADE_DURATION_NANOS;
        fade.arrived(arrivedAt);
        assertEquals(1f, fade.opacity());
        assertNull(fade.advance(arrivedAt + FADE_DURATION_NANOS / 2));
        assertEquals(0.5f, fade.opacity());
        assertTrue(fade.isActive());

        assertNull(fade.advance(arrivedAt + FADE_DURATION_NANOS));
        assertEquals(0f, fade.opacity());
        assertFalse(fade.isActive());
    }

    /** Checks that a paused interval does not advance a transition. */
    @Test
    void excludesPausedTime() {
        var fade = new TeleportFade();
        var teleport = new MapTeleport(new MapTeleport.Tile(1, 2), "map", new MapTeleport.Tile(3, 4));
        fade.start(teleport, 1L);
        long pause = 10 * FADE_DURATION_NANOS;
        fade.delay(pause);
        assertNull(fade.advance(1L + pause + FADE_DURATION_NANOS / 2));
        assertEquals(0.5f, fade.opacity());
    }
}
