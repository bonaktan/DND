package org.AngelosAura.app.game;

/** Describes a source tile, target map ID, and arrival tile for a map transition. */
public record MapTeleport(Tile tile, String targetMap, Tile arrival) {
    /** Represents a tile in map coordinates with an upward Y axis. */
    public record Tile(int x, int y) {
        /**
         * Tests membership in the half-open unit square so a boundary point belongs to only one
         * tile.
         */
        private boolean contains(double px, double py) {
            return px >= x && px < x + 1d && py >= y && py < y + 1d;
        }
    }

    /**
     * Finds the first entry into this teleport along a resolved movement segment.
     *
     * <p>Uses a slab test to intersect the X and Y intervals where the center of the player's
     * anchor tile is inside the trigger. Returns a normalized time or positive infinity when there
     * is no new entry.
     *
     * <p>Time: O(1) average and worst case for two axes.<br>
     * Space: O(1) for interval endpoints and segment coordinates.
     */
    public double entryTime(float startX, float startY, float endX, float endY) {
        // Track the center of the player's anchor tile along the resolved movement path.
        double x = startX + 0.5d;
        double y = startY + 0.5d;
        double dx = (double) endX - startX;
        double dy = (double) endY - startY;
        if (tile.contains(x, y)
                || (dx == 0 && (x < tile.x || x >= tile.x + 1d))
                || (dy == 0 && (y < tile.y || y >= tile.y + 1d))) {
            return Double.POSITIVE_INFINITY;
        }
        double enterX =
                dx == 0 ? Double.NEGATIVE_INFINITY : ((dx > 0 ? tile.x : tile.x + 1d) - x) / dx;
        double enterY =
                dy == 0 ? Double.NEGATIVE_INFINITY : ((dy > 0 ? tile.y : tile.y + 1d) - y) / dy;
        double exitX =
                dx == 0 ? Double.POSITIVE_INFINITY : ((dx > 0 ? tile.x + 1d : tile.x) - x) / dx;
        double exitY =
                dy == 0 ? Double.POSITIVE_INFINITY : ((dy > 0 ? tile.y + 1d : tile.y) - y) / dy;
        double entry = Math.max(enterX, enterY);
        if (entry >= 0
                && entry < Math.min(exitX, exitY)
                && (entry < 1 || tile.contains(endX + 0.5d, endY + 0.5d))) {
            return entry;
        }
        return Double.POSITIVE_INFINITY;
    }
}
