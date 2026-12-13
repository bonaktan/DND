package org.AngelosAura.app.game;

import java.util.List;
import org.AngelosAura.app.game.MapTeleport.Tile;

/**
 * Describes a map's dimensions, terrain collision, and interactive door cells independently of graphics resources.
 *
 * <p>Time: O(n) average and worst case to snapshot n doors, with constant-time field access.<br>
 * Space: O(n) for the doors, plus the collision index.
 */
public record MapGeometry(int columns, int rows, TileCollisions collisions, List<Tile> memoizationDoors) {
    /** Creates ordinary map geometry in O(1) time and space. */
    public MapGeometry(int columns, int rows, TileCollisions collisions) {
        this(columns, rows, collisions, List.of());
    }

    /** Snapshots n interactive door cells in O(n) average and worst-case time and space. */
    public MapGeometry {
        memoizationDoors = List.copyOf(memoizationDoors);
    }
}
