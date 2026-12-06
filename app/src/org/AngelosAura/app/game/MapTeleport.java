package org.AngelosAura.app.game;

public record MapTeleport(Tile tile, String targetMap, Tile arrival) {
    public record Tile(int x, int y) {
        private boolean contains(double px, double py) {
            return px >= x && px < x + 1d && py >= y && py < y + 1d;
        }
    }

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
