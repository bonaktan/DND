package org.AngelosAura.app.game;

import org.AngelosAura.app.game.map.TileCollisions;

/** Represents a recoverable inventory stack or a pickup whose effect belongs to the map. */
public sealed interface GroundItem permits Item, GroundItem.Pickup {
    double STACK_REACH = 0.5;

    /** Identifies map-owned pickups that share artwork across locations. */
    enum Pickup implements GroundItem {
        XP,
        KEY
    }

    /**
     * Checks contact along a collision-resolved movement segment.
     *
     * <p>Project the item onto the segment and check visibility from the nearest point to avoid collecting through walls.
     *
     * <p>Time: O(1) average and worst case plus one terrain sweep.<br>
     * Space: O(1) average and worst case beyond collision scratch.
     */
    static boolean touches(float x, float y, double reach, float startX, float startY, float endX, float endY, TileCollisions terrain) {
        double dx = (double) endX - startX;
        double dy = (double) endY - startY;
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared == 0 ? 0 : Math.clamp(((x - startX) * dx + (y - startY) * dy) / lengthSquared, 0, 1);
        double nearX = startX + t * dx;
        double nearY = startY + t * dy;
        return Math.hypot(x - nearX, y - nearY) <= reach && terrain.clearPath((float) (nearX + 0.5), (float) (nearY + 0.5), x + 0.5f, y + 0.5f);
    }
}
